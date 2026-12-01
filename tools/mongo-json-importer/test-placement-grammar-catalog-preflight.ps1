[CmdletBinding()]
param([switch]$NoStartMongo)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$values = @{}
Get-Content (Join-Path $root '.env') | ForEach-Object { if ($_ -match '^([^#=]+)=(.*)$') { $values[$matches[1].Trim()] = $matches[2].Trim() } }
$user = [Uri]::EscapeDataString($values['MONGO_USER'])
$password = [Uri]::EscapeDataString($values['MONGO_PASS'])
$uri = 'mongodb://{0}:{1}@mongodb:27017/?authSource=admin' -f $user, $password
$tempDb = 'engolearn_preflight_test_' + (Get-Date -Format 'yyyyMMddHHmmss')

Push-Location $root
try {
  if (-not $NoStartMongo) {
    & docker compose up -d --wait mongodb | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'MongoDB startup failed.' }
  }
  $id = (docker compose ps -q mongodb).Trim()
  if (!$id) { throw 'MongoDB container not found.' }
  $network = ((docker inspect $id | ConvertFrom-Json)[0].NetworkSettings.Networks.PSObject.Properties | Select-Object -First 1).Name
  $mount = "type=bind,source=$root,target=/workspace,readonly"

  function Run-Mongosh([string]$ScriptFile, [hashtable]$EnvVars) {
    $envArgs = @()
    foreach ($k in $EnvVars.Keys) { $envArgs += @('-e', "$k=$($EnvVars[$k])") }
    $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try {
      $out = & docker run --rm --network $network --mount $mount --workdir /workspace @envArgs mongo:8.0.29-noble mongosh --nodb --norc --quiet --file $ScriptFile 2>&1
      return @{ ExitCode = $LASTEXITCODE; Output = (($out | ForEach-Object { $_.ToString() }) -join "`n") }
    } finally { $ErrorActionPreference = $prev }
  }

  function Eval-Mongosh([string]$Js) {
    $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try {
      $out = & docker run --rm --network $network --mount $mount --workdir /workspace mongo:8.0.29-noble mongosh $uri --quiet --eval $Js 2>&1
      if ($LASTEXITCODE -ne 0) { throw "mongosh eval failed: $($out -join "`n")" }
      return (($out | ForEach-Object { $_.ToString() }) -join "`n")
    } finally { $ErrorActionPreference = $prev }
  }

  function Drop-TempDb() {
    Eval-Mongosh "db.getSiblingDB('$tempDb').dropDatabase()" | Out-Null
  }

  try {
    Write-Host '[1/6] Checking default importer discovery excludes legacy Placement/Grammar...'
    $samples = Join-Path $PSScriptRoot 'samples'
    $prefixes = @(Get-ChildItem $samples -Filter '.importer-explicit-only' -File -Recurse -Force | ForEach-Object { $_.Directory.FullName + [IO.Path]::DirectorySeparatorChar })
    $dryRunOut = (Get-ChildItem $samples -Filter '*.json' -File -Recurse | Where-Object {
      $candidate = $_.FullName
      -not ($prefixes | Where-Object { $candidate.StartsWith($_, [StringComparison]::OrdinalIgnoreCase) })
    } | Select-Object -ExpandProperty FullName) -join "`n"
    if ($dryRunOut -match 'placement-v3-|placement-media-cloudinary|grammar-a1-present-simple|counter-bootstrap') {
      throw "Default discovery picked up legacy files!`n$dryRunOut"
    }
    if ($dryRunOut -notmatch 'placement-demo-catalog.importer.json' -or $dryRunOut -notmatch 'grammar-cefr-a1-b2.v2.importer.json') { throw 'Default import must include both canonical catalogs' }

    Write-Host '[2/6] Checking EMPTY -> CANONICAL import -> idempotent rerun...'
    Drop-TempDb
    $preEmpty = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'placement,grammar'
    }
    if ($preEmpty.ExitCode -ne 0) { throw "Empty preflight failed: $($preEmpty.Output)" }
    $jsonEmpty = $preEmpty.Output | ConvertFrom-Json
    if ($jsonEmpty.placement.state -ne 'EMPTY' -or $jsonEmpty.grammar.state -ne 'EMPTY') { throw 'Expected EMPTY for both modules' }

    $files = '["/workspace/tools/mongo-json-importer/samples/placement/placement-demo-catalog.importer.json","/workspace/tools/mongo-json-importer/samples/grammar/grammar-cefr-a1-b2.v2.importer.json"]'
    $imp = Run-Mongosh '/workspace/tools/mongo-json-importer/importer.mongosh.js' @{
      MONGO_IMPORT_URI = $uri; MONGO_IMPORT_DATABASE = $tempDb; MONGO_IMPORT_FILES_JSON = $files
      MONGO_IMPORT_OBJECT_ID_FIELDS = 'none'; MONGO_IMPORT_CONFLICT_POLICY = 'fail'
      MONGO_IMPORT_BATCH_SIZE = '500'; MONGO_IMPORT_CONTINUE_ON_ERROR = 'false'; MONGO_IMPORT_APPLY = '1'
    }
    if ($imp.ExitCode -ne 0) { throw "Canonical import failed: $($imp.Output)" }

    $preCanon = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'placement,grammar'
    }
    if ($preCanon.ExitCode -ne 0) { throw "Canonical preflight failed: $($preCanon.Output)" }
    $jsonCanon = $preCanon.Output | ConvertFrom-Json
    if ($jsonCanon.placement.state -ne 'CANONICAL' -or $jsonCanon.grammar.state -ne 'CANONICAL') { throw 'Expected CANONICAL for both modules' }

    $rerun = Run-Mongosh '/workspace/tools/mongo-json-importer/importer.mongosh.js' @{
      MONGO_IMPORT_URI = $uri; MONGO_IMPORT_DATABASE = $tempDb; MONGO_IMPORT_FILES_JSON = $files
      MONGO_IMPORT_OBJECT_ID_FIELDS = 'none'; MONGO_IMPORT_CONFLICT_POLICY = 'skip'
      MONGO_IMPORT_BATCH_SIZE = '500'; MONGO_IMPORT_CONTINUE_ON_ERROR = 'false'; MONGO_IMPORT_APPLY = '1'
    }
    if ($rerun.ExitCode -ne 0) { throw "Idempotent rerun failed: $($rerun.Output)" }

    Write-Host 'Checking runtime BSON numbers and increasing counters...'
    Eval-Mongosh "const d=db.getSiblingDB('$tempDb'); d.placement_questions.find().forEach(q=>d.placement_questions.updateOne({_id:q._id},{`$set:{revision:Long(q.revision),publication_guard:Long(q.publication_guard||0)}})); d.grammar_counters.updateOne({}, {`$set:{topic_sequence:Long(44),ordering_revision:Long(94)}});" | Out-Null
    $runtime = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'placement,grammar'
    }
    if ($runtime.ExitCode -ne 0) { throw "Valid runtime numeric representations rejected: $($runtime.Output)" }

    Write-Host 'Checking existing DB with an older historical revision and current matching content...'
    Eval-Mongosh "const d=db.getSiblingDB('$tempDb');const l=d.grammar_lessons.findOne({status:'PUBLISHED'});d.grammar_published_revisions.updateOne({_id:l._id+':1'},{`$set:{'content.objective':'Historical previous content'}});d.grammar_published_revisions.insertOne({_id:l._id+':2',topic_id:l.topic_id,lesson_id:l._id,content_version:2,content:l.published});d.grammar_lessons.updateOne({_id:l._id},{`$set:{content_version:2}});" | Out-Null
    $historical = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'grammar'
    }
    if ($historical.ExitCode -ne 0) { throw 'Valid current revision rejected because historical revision differs' }
    Eval-Mongosh "const d=db.getSiblingDB('$tempDb');const c=EJSON.parse(require('fs').readFileSync('/workspace/tools/mongo-json-importer/samples/grammar/grammar-cefr-a1-b2.v2.importer.json','utf8')).collections;c.grammar_published_revisions.forEach(r=>d.grammar_published_revisions.replaceOne({_id:r._id},r));c.grammar_lessons.forEach(l=>d.grammar_lessons.replaceOne({_id:l._id},l));d.grammar_published_revisions.deleteMany({content_version:2});" | Out-Null

    Write-Host 'Checking archived topic is blocked...'
    Eval-Mongosh "db.getSiblingDB('$tempDb').grammar_topics.updateOne({}, {`$set:{status:'ARCHIVED'}})" | Out-Null
    $archived = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'grammar'
    }
    if ($archived.ExitCode -ne 2) { throw 'Archived canonical topic was accepted' }
    Eval-Mongosh "const c=EJSON.parse(require('fs').readFileSync('/workspace/tools/mongo-json-importer/samples/grammar/grammar-cefr-a1-b2.v2.importer.json','utf8')).collections; c.grammar_topics.forEach(t=>db.getSiblingDB('$tempDb').grammar_topics.replaceOne({_id:t._id},t));" | Out-Null

    Write-Host 'Checking published content without draft is accepted with a valid revision...'
    $inventory = Eval-Mongosh "const d=db.getSiblingDB('$tempDb');print(JSON.stringify({published:d.grammar_lessons.countDocuments({status:'PUBLISHED'}),revisions:d.grammar_published_revisions.countDocuments()}));"
    $inventory = $inventory | ConvertFrom-Json
    if ($inventory.published -ne 99 -or $inventory.revisions -ne 99) { throw 'Imported catalog must already contain 99 Published lessons and revisions' }
    $published = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'grammar'
    }
    if ($published.ExitCode -ne 0) { throw "Valid Published content rejected: $($published.Output)" }

    Write-Host 'Checking invalid Grammar lesson schema and missing Published revision...'
    foreach ($change in @("{schema_version:99}", "{schema_version:2,status:'PUBLISHED',published:null}")) {
      Eval-Mongosh "db.getSiblingDB('$tempDb').grammar_lessons.updateOne({}, {`$set:$change})" | Out-Null
      $invalidLesson = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
        CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'grammar'
      }
      if ($invalidLesson.ExitCode -ne 2) { throw 'Invalid lesson schema or missing published revision was accepted' }
      Eval-Mongosh "const c=EJSON.parse(require('fs').readFileSync('/workspace/tools/mongo-json-importer/samples/grammar/grammar-cefr-a1-b2.v2.importer.json','utf8')).collections; c.grammar_lessons.forEach(l=>db.getSiblingDB('$tempDb').grammar_lessons.replaceOne({_id:l._id},l));" | Out-Null
    }

    Write-Host 'Checking published snapshot tampering...'
    Eval-Mongosh "db.getSiblingDB('$tempDb').placement_test_sets.updateOne({status:'PUBLISHED'}, {`$set:{'items.0.prompt':'changed snapshot'}})" | Out-Null
    $snapshot = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'placement'
    }
    if ($snapshot.ExitCode -ne 2) { throw 'Changed published snapshot was not blocked' }

    Write-Host '[3/6] Checking MIXED detection when 1 media asset is missing...'
    Eval-Mongosh "db.getSiblingDB('$tempDb').media_assets.deleteOne({ purpose: 'PLACEMENT_LISTENING' })" | Out-Null
    $preMixed = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'placement'
    }
    if ($preMixed.ExitCode -ne 2) { throw "Expected exit code 2 for MIXED placement, got $($preMixed.ExitCode)" }
    $jsonMixed = $preMixed.Output | ConvertFrom-Json
    if ($jsonMixed.placement.state -ne 'MIXED' -or $jsonMixed.placement.mediaAssets.missing -ne 1) { throw 'Expected MIXED with 1 missing mediaAsset' }

    Write-Host '[4/6] Checking LEGACY Placement (320 same IDs, different data/audio)...'
    Drop-TempDb
    $impLegacyPlt = Run-Mongosh '/workspace/tools/mongo-json-importer/importer.mongosh.js' @{
      MONGO_IMPORT_URI = $uri; MONGO_IMPORT_DATABASE = $tempDb
      MONGO_IMPORT_FILES_JSON = '["/workspace/tools/mongo-json-importer/samples/placement/legacy/placement-v3-questions.importer.json"]'
      MONGO_IMPORT_OBJECT_ID_FIELDS = 'none'; MONGO_IMPORT_CONFLICT_POLICY = 'fail'
      MONGO_IMPORT_BATCH_SIZE = '500'; MONGO_IMPORT_CONTINUE_ON_ERROR = 'false'; MONGO_IMPORT_APPLY = '1'
    }
    if ($impLegacyPlt.ExitCode -ne 0) { throw "Legacy placement seed failed: $($impLegacyPlt.Output)" }
    $preLegacyPlt = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'placement'
    }
    if ($preLegacyPlt.ExitCode -ne 2) { throw "Expected exit code 2 for LEGACY placement, got $($preLegacyPlt.ExitCode)" }
    $jsonLegacyPlt = $preLegacyPlt.Output | ConvertFrom-Json
    if ($jsonLegacyPlt.placement.state -ne 'LEGACY' -or $jsonLegacyPlt.placement.questions.mismatched -ne 320) {
      throw "Expected LEGACY placement with 320 mismatched questions: $($preLegacyPlt.Output)"
    }

    Write-Host '[5/6] Checking LEGACY Grammar (same code ENG-GRM-T0001, different ID + V1 schema)...'
    Drop-TempDb
    $impLegacyGrm = Run-Mongosh '/workspace/tools/mongo-json-importer/importer.mongosh.js' @{
      MONGO_IMPORT_URI = $uri; MONGO_IMPORT_DATABASE = $tempDb
      MONGO_IMPORT_FILES_JSON = '["/workspace/tools/mongo-json-importer/samples/grammar/legacy/grammar-a1-present-simple.importer.json"]'
      MONGO_IMPORT_OBJECT_ID_FIELDS = 'none'; MONGO_IMPORT_CONFLICT_POLICY = 'fail'
      MONGO_IMPORT_BATCH_SIZE = '500'; MONGO_IMPORT_CONTINUE_ON_ERROR = 'false'; MONGO_IMPORT_APPLY = '1'
    }
    if ($impLegacyGrm.ExitCode -ne 0) { throw "Legacy grammar seed failed: $($impLegacyGrm.Output)" }
    $preLegacyGrm = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'grammar'
    }
    if ($preLegacyGrm.ExitCode -ne 2) { throw "Expected exit code 2 for LEGACY grammar, got $($preLegacyGrm.ExitCode)" }
    $jsonLegacyGrm = $preLegacyGrm.Output | ConvertFrom-Json
    if ($jsonLegacyGrm.grammar.state -ne 'LEGACY' -or $jsonLegacyGrm.grammar.wrongTopicCodes -lt 1) {
      throw "Expected LEGACY grammar with wrongTopicCodes >= 1: $($preLegacyGrm.Output)"
    }

    Write-Host 'Checking legacy V2 business-code collision...'
    Drop-TempDb
    $v2 = Run-Mongosh '/workspace/tools/mongo-json-importer/importer.mongosh.js' @{
      MONGO_IMPORT_URI = $uri; MONGO_IMPORT_DATABASE = $tempDb
      MONGO_IMPORT_FILES_JSON = '["/workspace/tools/mongo-json-importer/samples/grammar/legacy/grammar-a1-present-simple.v2.importer.json"]'
      MONGO_IMPORT_OBJECT_ID_FIELDS = 'none'; MONGO_IMPORT_CONFLICT_POLICY = 'fail'; MONGO_IMPORT_APPLY = '1'
    }
    if ($v2.ExitCode -ne 0) { throw $v2.Output }
    $collision = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'grammar'
    }
    $collisionReport = $collision.Output | ConvertFrom-Json
    if ($collision.ExitCode -ne 2 -or $collisionReport.grammar.wrongTopicCodes -lt 1 -or $collisionReport.grammar.wrongLessonCodes -ne 3) { throw 'Legacy V2 code collisions were not detected' }

    Write-Host 'Checking orphaned practice history is not EMPTY...'
    Drop-TempDb
    Eval-Mongosh "db.getSiblingDB('$tempDb').grammar_practice_sessions.insertOne({_id:'test-orphan-history'})" | Out-Null
    $history = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'grammar'
    }
    if ($history.ExitCode -ne 2) { throw 'Orphan history incorrectly permitted initial import' }

    Write-Host '[6/6] Checking LEGACY Grammar Counter (same _id, different data/BSON)...'
    Drop-TempDb
    $impLegacyCnt = Run-Mongosh '/workspace/tools/mongo-json-importer/importer.mongosh.js' @{
      MONGO_IMPORT_URI = $uri; MONGO_IMPORT_DATABASE = $tempDb
      MONGO_IMPORT_FILES_JSON = '["/workspace/tools/mongo-json-importer/samples/grammar/legacy/grammar-v2-counter-bootstrap.importer.json"]'
      MONGO_IMPORT_OBJECT_ID_FIELDS = 'none'; MONGO_IMPORT_CONFLICT_POLICY = 'fail'
      MONGO_IMPORT_BATCH_SIZE = '500'; MONGO_IMPORT_CONTINUE_ON_ERROR = 'false'; MONGO_IMPORT_APPLY = '1'
    }
    if ($impLegacyCnt.ExitCode -ne 0) { throw "Legacy counter seed failed: $($impLegacyCnt.Output)" }
    $preLegacyCnt = Run-Mongosh '/workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js' @{
      CATALOG_PREFLIGHT_URI = $uri; CATALOG_PREFLIGHT_DATABASE = $tempDb; CATALOG_PREFLIGHT_MODULES = 'grammar'
    }
    if ($preLegacyCnt.ExitCode -ne 2) { throw "Expected exit code 2 for LEGACY counter, got $($preLegacyCnt.ExitCode)" }
    $jsonLegacyCnt = $preLegacyCnt.Output | ConvertFrom-Json
    if ($jsonLegacyCnt.grammar.state -ne 'LEGACY' -or $jsonLegacyCnt.grammar.counterMatches -ne $false) {
      throw "Expected LEGACY grammar with counterMatches=false: $($preLegacyCnt.Output)"
    }

    Write-Host 'Checking canonical setup-local wrapper: apply then rerun...'
    Drop-TempDb
    & (Join-Path $root 'tools/placement/setup-local.ps1') -Apply -NoStartMongo -Database $tempDb -MongoUri $uri -Network $network
    & (Join-Path $root 'tools/placement/setup-local.ps1') -Apply -NoStartMongo -Database $tempDb -MongoUri $uri -Network $network

    Write-Host 'ALL HANDOFF PREFLIGHT TESTS PASSED (six base cases plus snapshot, V2 code collision, orphan history and setup wrapper regressions)!'
  } finally {
    Drop-TempDb
  }
} finally {
  Pop-Location
}

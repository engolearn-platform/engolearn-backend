[CmdletBinding()]
param(
  [string]$Database,
  [string]$Modules = 'placement,grammar',
  [switch]$NoStartMongo
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$values = @{}
function Read-Settings([string]$File) {
  $result = @{}
  Get-Content -Encoding UTF8 -LiteralPath $File | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') {
      $value = $matches[2].Trim()
      $key = $matches[1]
      if (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'"))) { $value = $value.Substring(1, $value.Length - 2) }
      $result[$key] = $value
    }
  }
  return $result
}
$values = Read-Settings (Join-Path $root '.env')
$importSettings = Read-Settings (Join-Path $PSScriptRoot '.env')
if ([string]::IsNullOrWhiteSpace($Database)) { $Database = $importSettings['MONGO_IMPORT_DATABASE'] }
if ([string]::IsNullOrWhiteSpace($Database)) { $Database = $values['APP_DB'] }
if ([string]::IsNullOrWhiteSpace($Database)) { throw 'APP_DB or -Database is required.' }
$user = [Uri]::EscapeDataString($values['MONGO_USER']); $password = [Uri]::EscapeDataString($values['MONGO_PASS'])
$uri = 'mongodb://{0}:{1}@mongodb:27017/?authSource=admin' -f $user, $password
if (-not [string]::IsNullOrWhiteSpace($importSettings['MONGO_IMPORT_URI'])) { $uri = $importSettings['MONGO_IMPORT_URI'] }
Push-Location $root
try {
  if (-not $NoStartMongo) {
    & docker compose up -d --wait mongodb
    if ($LASTEXITCODE -ne 0) { throw 'MongoDB startup failed.' }
  }
  $id = (docker compose ps -q mongodb).Trim(); if (!$id) { throw 'MongoDB container was not found.' }
  $network = ((docker inspect $id | ConvertFrom-Json)[0].NetworkSettings.Networks.PSObject.Properties | Select-Object -First 1).Name
  $mount = "type=bind,source=$root,target=/workspace,readonly"
  & docker run --rm --network $network --mount $mount --workdir /workspace `
    -e "CATALOG_PREFLIGHT_URI=$uri" `
    -e "CATALOG_PREFLIGHT_DATABASE=$Database" `
    -e "CATALOG_PREFLIGHT_MODULES=$Modules" `
    mongo:8.0.29-noble mongosh --nodb --norc --quiet --file /workspace/tools/mongo-json-importer/placement-grammar-catalog-preflight.mongosh.js
  if ($LASTEXITCODE -eq 2) { throw 'Catalog is LEGACY or MIXED. No data was written; do not import or replace it.' }
  if ($LASTEXITCODE -ne 0) { throw 'Catalog preflight failed.' }
} finally { Pop-Location }

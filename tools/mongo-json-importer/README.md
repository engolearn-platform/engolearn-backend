# Generic MongoDB JSON Importer

A domain-agnostic development tool for importing JSON datasets into MongoDB. It uses a tool-local .env for importer options and reads only shared MongoDB credentials/database defaults from the repository root .env. No application-specific schema or collection names are hard-coded.

## Quick start

Run commands from the repository root:

    Copy-Item .env.example .env
    Copy-Item .\tools\mongo-json-importer\.env.example .\tools\mongo-json-importer\.env

    # Check default JSON files recursively under samples/; writes nothing
    .\tools\mongo-json-importer\import.ps1 -DryRun

    # Import default JSON files recursively under samples/
    .\tools\mongo-json-importer\import.ps1

    # Check or import one specific JSON file
    .\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\example.json -DryRun
    .\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\example.json

When -File is omitted, JSON files under tools/mongo-json-importer/samples/ are discovered recursively in sorted full-path order. This includes the current Grammar and Placement catalogs alongside the other team datasets. A directory containing an empty or text .importer-explicit-only marker (and its descendants) is excluded from automatic discovery; -File still works there. Historical alternatives and standalone counters live under each module's `legacy/` directory behind that marker. Every selected input file is parsed and preflighted before the first write.

## Input format

Each file contains a top-level collections object. Each property name is a MongoDB collection name and each value is an array of documents:

    {
      "metadata": { "name": "team-samples", "version": 1 },
      "collections": {
        "users": [{ "_id": "user-001", "name": "Alice" }],
        "products": [{ "_id": "product-001", "name": "Keyboard", "price": 100 }]
      }
    }

- metadata is optional and ignored.
- collections is required.
- Collection names are dynamic; no application domain is assumed.
- Every document must have a non-null _id. IDs are never generated automatically.
- MongoDB Extended JSON supports ObjectId, Date, Decimal128, and binary values.
- By default, 24-character hexadecimal strings in fields named _id, ending in _id, or ending in _ids are converted to BSON ObjectId. Arrays in matching *_ids fields are converted element by element. Other strings are unchanged.
- Set MONGO_IMPORT_OBJECT_ID_FIELDS in the tool-local .env to a comma-separated list of exact field names or wildcard patterns. Use "none" to disable conversion. This lets datasets with string-based identifiers opt out or define their own conventions.
- The importer validates the JSON envelope and document shape. Duplicate IDs within a single file are rejected. Across selected files, identical Extended JSON documents (including field order and explicit type declarations) are imported once and counted as identicalCrossFileDuplicates; differing documents with the same collection and ID fail preflight regardless of the conflict policy. It does not validate domain schemas or cross-collection references.

### Datasets with string user IDs

Learning Path stores `user_id` as a BSON string, even when it contains 24 hexadecimal
characters. For mixed Assessment / Learning Path datasets, set the following in the
tool-local `.env` before both dry-run and import:

```dotenv
MONGO_IMPORT_OBJECT_ID_FIELDS=none
```

Use explicit Extended JSON (`{"$oid":"..."}`) for every field that must remain an ObjectId,
such as a Learning Path `_id` or question snapshot `path_id`.
Keep `user_id`, `source.assessment_attempt_id`, and `source.paper_id` as plain JSON text.
Assessment owns its native attempt IDs; preserve their original BSON representation in
`assessment_attempts._id`. Learning Path no longer requires `attempts` or `micro_skill_results`.
Disabling automatic conversion does not disable Extended JSON decoding. Inspect the full
dataset first: a bare 24-hex `_id` also remains a string with this setting.

The repository's importer `.env.example` now selects `none` for whole-project imports; keep it when copying the template. The engine still supports opt-in automatic ObjectId conversion for older external datasets. See the
[Learning Path ID conventions](../../docs/technical/learningpath/learning-path-list-api.md#user-id-storage).

## Configuration

Importer-specific settings live in tools/mongo-json-importer/.env. Create it by copying tools/mongo-json-importer/.env.example. Shared connection settings remain in the repository root .env: MONGO_USER, MONGO_PASS, and APP_DB. The importer-local file can override the URI or target database.

| Variable | Default | Purpose |
|---|---|---|
| MONGO_IMPORT_URI | derived from root MONGO_USER / MONGO_PASS | Optional URI override reachable from Docker network |
| MONGO_IMPORT_DATABASE | root APP_DB | Target database |
| MONGO_IMPORT_CONFLICT_POLICY | skip | skip, fail, or replace |
| MONGO_IMPORT_OBJECT_ID_FIELDS | _id,*_id,*_ids | Field names/patterns whose 24-hex string values are converted to ObjectId; "none" disables |
| MONGO_IMPORT_BATCH_SIZE | 500 | Documents per bulk-write batch |
| MONGO_IMPORT_CONTINUE_ON_ERROR | false | Continue after a failed batch |
| MONGO_IMPORT_REQUIRE_CONFIRMATION | true | Require typing IMPORT before writes |

The default URI connects to the local Compose service mongodb. An override URI must be reachable from a temporary container attached to the Compose network.

## Conflict policies

- skip: keep existing documents with matching _id; insert only missing documents.
- fail: preflight all input and abort before writing if any _id already exists.
- replace: replace the entire existing document; old fields missing from the input are removed.

replace is destructive. Use -DryRun first and inspect the report.

## Safety and limitations

- -DryRun always performs read-only preflight and never writes.
- The tool refuses system databases and database names that look like production.
- The name check rejects `admin`, `config`, `local` and names with a `prod` or `production` token bounded by the start/end of the name or `_`/`-`. This is only a guard against obvious targets: it does not prove that a database is disposable or non-production. Confirm the configured target before every dry-run or write, and use these sample datasets only with a local development database.
- All input files are preflighted before writes. A fail conflict therefore prevents all writes.
- MongoDB writes are batched, not transactional. If a later batch fails, earlier successful batches remain.
- MONGO_IMPORT_CONTINUE_ON_ERROR=true attempts later batches after a failed batch; it does not roll back successful writes.
- The importer does not infer dependency order or enforce foreign-key-like relationships. If documents depend on one another, order collection properties in the JSON accordingly.
- Input files must be inside the repository because the repository is mounted read-only into the temporary mongosh container.
- The tool starts only the mongodb Docker Compose service; it does not start the backend or Mongo Express.

## Troubleshooting

- Missing root .env: configure the project's MongoDB credentials. Missing importer .env: copy tools/mongo-json-importer/.env.example to tools/mongo-json-importer/.env.
- Docker unavailable: start Docker Desktop and retry.
- Empty samples/: add one or more JSON files or pass -File.
- Invalid JSON, missing collections, or missing _id: fix the input file before retrying.
- Import error: inspect the report. Earlier successful batches are not rolled back.

## Local management accounts

`samples/management-accounts.importer.json` adds demo `ADMIN`, `CONTENT_MANAGER`, and `USER` accounts, each with a profile and initial subscription record. Use it only with a disposable local database and the default `skip` policy. See the [auth runbook](../../docs/runbooks/user-auth.md#seed-the-first-management-accounts) for login credentials.

For a targeted import, load the [development Subscription catalog](#development-subscription-catalog) into the same database before importing the account sample. The membership page uses the account record together with the shared published plans and active policies. If the demo accounts are already present and the catalog was omitted, import the catalog alone. The all-samples import already includes both files.

## Development Topic samples

The Topic examples are development content fixtures. Select each file explicitly so unrelated
samples are not included. Their identifiers and references are BSON strings, so set
`MONGO_IMPORT_OBJECT_ID_FIELDS=none` in the importer-local `.env` before both dry-run and import.
This overrides the generic 24-hex ObjectId conversion for `_id` and `*_id` fields. If you use
`none` for the mixed Assessment/Learning Path datasets as well, preserve that setting; restore
the prior value only when switching to a dataset that depends on automatic ObjectId conversion.

```powershell
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\a1-shopping-deep-v3.json -DryRun
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\a1-shopping-deep-v3.json
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\all-cefr-topic-samples-v2.json -DryRun
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\all-cefr-topic-samples-v2.json
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\daily-routine-a1-v1.json -DryRun
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\daily-routine-a1-v1.json
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\self-introduction-a1-v1.json -DryRun
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\self-introduction-a1-v1.json
```

Review each preflight report and confirm the local database target before importing. The
examples do not establish that any production database contains these records or that an
import has been run. Use the application in `dev` to verify the resulting content.

## Development Subscription catalog

`samples/subscription-development-sample.json` contains demonstration Free and Premium plan
versions, Free/Trial/Premium policy versions, their policy-state pointers and three development
account records. It
replaces the former runtime manifest workflow. Import only this file to a disposable local
development database with the default `skip` policy:

```powershell
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\subscription-development-sample.json -DryRun
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\subscription-development-sample.json
```

Inspect the dry-run report and target database before confirming the import. This sample is
not a production catalog or evidence of production data. Admin catalog changes continue to
use the Subscription Admin API and preserve its validation and audit behavior.

For a fresh disposable development database, this sample includes AI Companion quota rules for Free (10,000,000), Trial (50,000,000), and Premium (50,000,000) tokens per day for local AI evaluation only. As a temporary development fixture, all three Trial quota rules and benefit texts match Premium (7,200 speaking seconds/day, 5 assessment attempts/month, 50,000,000 AI tokens/day). The independent Trial policy remains in the current implementation pending domain redesign; this is not a production pricing decision. See ../../docs/technical/subscription/trial-product-handoff.md. Import the catalog before registering learners; Quota derives its snapshots from Subscription at runtime. Do not seed or overwrite Quota snapshots, counters, projections, or ledgers separately. Verify a new account through GET /api/v1/quota/me/usage and confirm AI_COMPANION_TOKEN_USAGE is available with used=0. Reimport with skip is safe only for identical catalog versions; if an existing database has older policy versions, publish a new version instead of editing an immutable snapshot.

For AI Companion quotas in an existing database, use the existing Admin Free/Trial/Premium publication flow. Managed Premium changes must use the existing product draft and publish flow; use the legacy policy path only where applicable. Preserve the other quota rules. If versions are already imported, `skip` leaves them intact. Do not use replace to update an existing catalog or learner database.

## Rich learner demo

The file `samples/rich-learner/rich-learner.json` is a learner-only overlay for one synthetic account (271 documents in 10 collections). Shared catalog records are owned by the original module samples and must not be copied into this overlay. Account IDs, references and historical embedded Assessment/ Learning Path snapshots remain unchanged.

Dependencies are `subscription-development-sample.json` (plan/policy catalog), `assessment-demo.json` (assessment paper), `learning-path-demo.json` (question pool and passages), and the Topic samples `a1-shopping-deep-v3.json`, `all-cefr-topic-samples-v2.json`, `daily-routine-a1-v1.json`, `self-introduction-a1-v1.json`. These files and the overlay are included by default recursive discovery.

On a fresh local development database use the normal importer with `MONGO_IMPORT_OBJECT_ID_FIELDS=_id` and `MONGO_IMPORT_CONFLICT_POLICY=skip`; review `-DryRun` before applying. Required ObjectId references use explicit Extended JSON; owner IDs remain strings. To import only the overlay with `-File`, first ensure its shared dependencies already exist. The generic importer does not validate those dependencies. Historical dates are fixed; skip preserves existing learner progress and catalog records. This change does not migrate or overwrite existing database documents.

Do not add new copies of shared catalog records to learner overlays; extend the owning module sample instead. Conflicting duplicate IDs across input files still fail preflight, irrespective of database conflict policy.

## Shared Assessment / Learning Path demo

The two datasets use account `pfc-demo-learner-v2`. The Assessment file also includes that
account's initial Subscription record, so it does not need a separate account-publication
manifest. The broader development catalog remains a separate explicit import described above:

| File in samples/ | Collections / documents |
| --- | --- |
| `assessment-demo.json` | 8 / 11: demo account/profile with periodic progress, Subscription account, baseline/gate, version-2 paper and four historical attempts |
| `learning-path-demo.json` | 5 / 1160: 6 paths, 390 referenced question snapshots, 660 pool questions, 70 passages and 34 Media assets |

The Assessment file replaces `assessment-paper-v2.json`; keeping the old file alongside it
would duplicate the paper ID during multi-file preflight. No `attempts` or `micro_skill_results`
projection is included. Snapshot/path IDs remain ObjectIds; owner IDs are strings. The 210
orphaned local question snapshots are not part of the shared dataset.

### Seed the shared micro-skill catalog

Use `samples/micro-skills.json` with `MONGO_IMPORT_CONFLICT_POLICY=skip`. Run the
importer's dry run for that file, then import it before authoring PFC content or
creating a Learning Path. Fresh databases only need this import.

If a local PFC test database already contains legacy documents keyed by R01/R02/R04/L01/L03
or pending R/L codes, the shared catalog's unique indexes require moving the legacy
documents before starting the backend. Stop the old backend, use a mongosh connection
to that exact test database on its replica set, and set `PFC_CATALOG_DATABASE` to its
name. Run `mongosh --file tools/assessment/archive-legacy-micro-skills.mongosh.js`
with your usual connection arguments and `PFC_CATALOG_MODE=plan` first. Set the mode
to `apply` for the same command after checking the reported IDs. The Mongo transaction
copies those entries to `pfc_legacy_micro_skills` and removes them from the live
catalog together. Reruns act only on remaining legacy rows. Existing shared rows,
papers, drafts, attempts and audio references are preserved. Review any archived label,
status or pending code before manually applying it to the shared catalog by agreement
with the Learning Path owner.

### Import and initialize

Use a development replica-set database. Configure both the importer and backend for that
same database; the backend does not automatically load these datasets at startup. In the
importer-local `.env`, use `MONGO_IMPORT_OBJECT_ID_FIELDS=none` and
`MONGO_IMPORT_CONFLICT_POLICY=skip`. Import the two files explicitly:

```powershell
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\assessment-demo.json -DryRun
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\assessment-demo.json
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\learning-path-demo.json -DryRun
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\learning-path-demo.json
```

Inspect the reports and enter IMPORT when prompted. Skip preserves existing IDs, including
practice progress; reimporting does not reset dates, quota, cooldown, grants or ownership of
existing documents. Do not use replace against an existing learner database to force a replay.

Import the shared catalog only if the target database does not already have it. The Assessment
file initializes the demo account without republishing or overwriting the catalog. Existing
documents are skipped by default; importing does not replace current policy or learner state.

Run the backend with `dev` active, `prod` absent, and the existing Assessment audio directory:

```powershell
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=dev' '-Dspring-boot.run.arguments=--engolearn.assessment.media-directory=./tools/mongo-json-importer/samples/assessment-media'
```

Keep the profile and media directory on normal restarts. All 13 Assessment WAV files are
already committed. No Subscription publication flag is required at startup.

### Demo account and flows

Public development credentials: `assessment-demo@example.test` / `EngoLearn-Demo-2026!`.

1. Open `/assessment/history`, then `/assessment/attempts/demo-history-64/result` (64/100).
2. Open `/learning-paths`: the dataset has three completed paths, two cancelled paths and
   one active path at export time. All six belong to the same demo account. Only the path
   with a real matching source links to `demo-history-64`; five historical paths have no
   linked Assessment result. Their baseline scores and practice progress are preserved.
3. The 64-point source returns ALREADY_CREATED. To test recommendation and creation,
   complete a new Assessment. Eligible skills still require at least 30 ACTIVE pool
   questions at the result's level; this pool currently supports B1 only. Existing active
   skills are excluded. Confirm creation in the dialog, then practice the new path at week 1.
4. Subscription starts with ordinary Free access. Full skill display follows the normal
   Trial/Premium policy; importing data does not grant a paid subscription. Assessment's
   real cooldown and quota continue to apply.

Historical dates are fixed. Startup/scheduled lifecycle processing may close days, advance
weeks or cancel overdue active paths as time passes; importing with skip does not restart them.
The file also includes the new B1-V2 catalog: 60 DRAFT passages, 300 DRAFT questions
and 30 protected Cloudinary recordings. These retain their DRAFT status and require
normal editorial review/publication; consolidation does not activate them or retire
the legacy catalog. There is one shared Learning Path import file, with no separate
Media import required.

The 240 saved Listening snapshots in this demo reference four additional protected Cloudinary
Media assets, included in the same file (34 Media assets total). Configure the backend for the same Cloudinary
account holding those recordings. Source pool/passages are preserved as historical demo
content; their legacy URLs are not the delivery source for migrated saved snapshots.
Use the [legacy migration record](../../docs/technical/learningpath/learning-path-legacy-audio-migration-2026-11-27.md)
for the historical snapshot migration scope. Do not replace existing learner collections
with demo data to migrate audio. Assessment recordings must not be substituted for
unrelated Learning Path exercises. Cancelled-path access rules remain unchanged.

## Shared Placement & Grammar canonical catalogs

For a fresh development DB configure importer-local `.env` with `MONGO_IMPORT_OBJECT_ID_FIELDS=none` (preserves declared BSON/string identities), `MONGO_IMPORT_CONFLICT_POLICY=fail` and `MONGO_IMPORT_CONTINUE_ON_ERROR=false`. Then one command imports all default team data including both ready-to-learn catalogs; review the preflight and type IMPORT:

```powershell
.\tools\mongo-json-importer\import.ps1
```

No separate module import or publication command is needed. `-DryRun` remains available for inspection and `-File` for deliberate targeted imports. Existing databases must be reviewed before rerunning; this command is not a migration or replacement tool. The included canonical bundles are:

- Placement: `samples/placement/placement-demo-catalog.importer.json` (320 questions, 16 forms: 7 Published / 9 Draft, 96 `media_assets`, 96 `placement_audio_assets`).
- Grammar: `samples/grammar/grammar-cefr-a1-b2.v2.importer.json` (43 topics,106 lessons,99 published revisions,1 counter;249 documents). It already has39 Published topics/99 Published lessons and4 Draft topics/7 Draft-ready lessons. Counter is included; do not import its separate legacy bootstrap too. Both module catalogs are ready for learner use immediately after import, with normal account/level access rules; no publication command is required.

Historical Placement V3 files (`placement-v3-questions.importer.json`, `placement-v3-test-sets.importer.json`, `placement-v3-test-sets-v2.importer.json`, `placement-media-cloudinary.importer.json`) live in `samples/placement/legacy/`. Grammar A1 alternatives and standalone counter bootstrap files live in `samples/grammar/legacy/`. Both legacy directories have `.importer-explicit-only` and are excluded from default discovery; compatibility tests use those explicit paths. The active catalog directories have no exclusion marker.

Before importing into any database, run the read-only preflight guard:

This wrapper reads the same root `.env` and importer-local `.env` overrides (`MONGO_IMPORT_URI`, `MONGO_IMPORT_DATABASE`) as `import.ps1`. Check the reported database. `-Modules grammar` or `-Modules placement` checks one module; one empty module can be imported independently of a canonical other module. `CANONICAL` means approved catalog content/identity and valid lifecycle, not a general database health verdict. Numeric BSON representations compare by value; string IDs remain strings. Published Grammar uses `published` plus its matching revision, while Draft uses `draft`. Archived topics, pending edits, changed content and missing revisions are blocked. Healthy increasing counter/revision tokens and known historical Placement Draft/Archived versions do not require reimport.

### Check IDs against the team datasets

```powershell
node .\tools\mongo-json-importer\audit-placement-grammar-ids.mjs
```

This read-only file audit uses the same default-discovered team bundles and requires both canonical module files to be included. It checks conflicting IDs within the same collection, canonical string-ID types, duplicate business codes, and topic/lesson/question/media references. Legacy alternatives are deliberately excluded. It does not inspect teammates' external databases; run the Mongo preflight against each target too. BSON types remain part of identity: an ObjectId and a string with the same text are distinct IDs.

Grammar roots use String UUIDs from the shared `BaseDocument`; Placement question/form codes and Media UUIDs are also String IDs. Other modules may legitimately use explicit ObjectIds. Use `MONGO_IMPORT_OBJECT_ID_FIELDS=none` for the combined workflow and retain explicit Extended JSON `{ "$oid": "..." }` where another module requires ObjectId. Do not convert existing module IDs: attempts/progress and media links depend on them. Mongo `_id` is unique within a collection, not across the whole database. Neither canonical module bundle imports personal `users`/`user_profiles` or learner history; Placement updates the owner's `user_profiles` through the existing User contract at runtime.

```powershell
.\tools\mongo-json-importer\preflight-placement-grammar-catalog.ps1
```

If the database is `LEGACY` or `MIXED`, the preflight stops with exit code 2 and writes nothing; do not use `replace` or `skip` to overwrite existing attempts, progress, revisions, or snapshots. For a fresh Placement namespace, `.\tools\placement\setup-local.ps1` runs preflight and dry-run (`-Apply` imports `placement-demo-catalog.importer.json` and re-verifies `CANONICAL`).

The Placement setup wrapper uses root `.env` Compose defaults, or its explicit `-MongoUri`, `-Database`, `-Network` arguments, for both preflight and import in the same invocation. Unlike the generic importer, it does not read importer-local overrides. Keep the selected target consistent when switching between these workflows.

Run `.\tools\mongo-json-importer\test-placement-grammar-catalog-preflight.ps1 -NoStartMongo` with Docker Mongo already running to test the handoff on a temporary database. The test imports only into its own temporary namespace and removes it afterwards. It covers canonical import/rerun, legacy IDs/codes/counters, missing media, modified snapshots, lesson schema/revision validation, orphaned learner history and the Placement setup wrapper.

See [Placement local runtime](../../docs/technical/placement/placement-local-runtime.md), [Placement sample README](samples/placement/README.md), and [Grammar sample README](samples/grammar/README.md).

## Shared Placement/Grammar demo state

Fresh imports already contain7 Placement Published/9 Draft forms and39 Grammar Published/4 Draft-ready Topics (99 Published/7 Draft-ready Lessons), including snapshots/revisions/counter. No post-import command is needed. The optional tool below is retained only to review or upgrade an existing matching older all-Draft43/106 database through Admin APIs; never reimport the new bundle over existing learner data. It requires Node22.18+ and a running BE. Generic importer behavior/settings stay unchanged.

From the backend root, with the existing datasets imported:

```powershell
# Read-only preflight (prompts for an existing app ADMIN; password is not saved)
.\tools\mongo-json-importer\setup-placement-grammar-demo.ps1
# Only after reviewing the target and preflight, type DEMO when prompted
.\tools\mongo-json-importer\setup-placement-grammar-demo.ps1 -Apply
```

Default API base is http://localhost:8080/api/v1. Override -ApiBaseUrl when necessary; non-local targets require -AllowRemote and explicit environment review. Credentials go to the selected app API, not Mongo. Remote APIs require HTTPS; the tool does not downgrade secure cookies. Login may create an Auth session; dry-run changes no curriculum/progress, and the tool logs out its own session on completion. Automation can use process-only ENGOLEARN_DEMO_EMAIL / ENGOLEARN_DEMO_PASSWORD with the Node script; never commit filled values.

The tool preflights the entire canonical curriculum before the first content write, refuses missing/mismatching content, pending drafts, unexpected archives or a demo-reserved Topic already Published, and uses normal Grammar Ready/Publish APIs with current version tokens. Placement is verification-only: exact7/9 status, snapshot/live question content and Cloudinary public_id/format must match the approved catalog before any Grammar write. It never imports, deletes, overwrites content, unpublishes, or resets personal learning data. Publication creates immutable revisions and audits through BE. All149 Grammar roots and16 current forms must match the shared IDs/content/order; existing extra content and historical versions are left alone.

Actions are atomic per existing API transaction, not one transaction across all Topics. If another editor changes data or a request fails, the tool stops; previous completed publications remain. Review and rerun dry-run to continue, never restore an older seed over progress. Already matching state yields0 actions. Equal publication status does not mean identical historical revision numbers/timestamps between machines.

For the exact files and empty-namespace import prerequisites, see [Grammar](samples/grammar/README.md) and [Placement](samples/placement/README.md). Pulling code or starting the app never silently runs setup.

## Micro-skill catalog

`samples/micro-skills.json` contains the ten shared bilingual definitions with fixed string IDs. Import before new Learning Path recommendation/authoring flows; use `-File` for a targeted import and `-DryRun` first. Prefer `skip` to preserve edits. Do not reset reference protection on seed entries. [Schema, commands and handoff](../../docs/technical/microskill/README.md).

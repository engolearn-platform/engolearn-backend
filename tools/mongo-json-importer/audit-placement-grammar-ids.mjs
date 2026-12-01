import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const root = path.dirname(fileURLToPath(import.meta.url));
const samples = path.join(root, 'samples');
function discover(folder) {
  if (fs.existsSync(path.join(folder, '.importer-explicit-only'))) return [];
  return fs.readdirSync(folder, {withFileTypes: true}).flatMap(entry => {
    const file = path.join(folder, entry.name);
    return entry.isDirectory() ? discover(file) : entry.name.endsWith('.json') ? [file] : [];
  });
}
const canonical = [
  'placement/placement-demo-catalog.importer.json',
  'grammar/grammar-cefr-a1-b2.v2.importer.json',
].map(file => path.join(samples, file));
const files = discover(samples);
const seen = new Map(), issues = [];
for (const file of canonical) if (!files.includes(file)) issues.push({type: 'CATALOG_NOT_IN_DEFAULT_IMPORT', file: path.relative(samples, file)});
const businessCodes = new Map();
let documents = 0, identicalDuplicates = 0;
const stable = value => JSON.stringify(value, (_, row) => row && typeof row === 'object' && !Array.isArray(row)
  ? Object.fromEntries(Object.keys(row).sort().map(key => [key, row[key]])) : row);
for (const file of files) {
  const data = JSON.parse(fs.readFileSync(file, 'utf8'));
  for (const [collection, rows] of Object.entries(data.collections)) {
    for (const row of rows) {
      documents++;
      if (['grammar_topics','grammar_lessons','placement_questions'].includes(collection) && row.code) {
        const businessKey = collection + ':' + row.code;
        const previous = businessCodes.get(businessKey);
        if (previous !== undefined && previous !== stable(row._id)) issues.push({type: 'BUSINESS_CODE_DIFFERENT_ID', collection, code: row.code});
        businessCodes.set(businessKey, stable(row._id));
      }
      const key = collection + ':' + stable(row._id);
      const existing = seen.get(key);
      if (existing && stable(existing.row) !== stable(row)) {
        issues.push({type: 'CONFLICTING_ID', collection, id: row._id,
          files: [existing.file, path.relative(samples, file)]});
      } else if (existing) identicalDuplicates++;
      else seen.set(key, {row, file: path.relative(samples, file)});
    }
  }
}
const g = JSON.parse(fs.readFileSync(canonical[1], 'utf8')).collections;
const p = JSON.parse(fs.readFileSync(canonical[0], 'utf8')).collections;
for (const [collection, rows] of Object.entries({...g, ...p})) {
  const codes = new Set();
  for (const row of rows) {
    if (typeof row._id !== 'string') issues.push({type: 'EXPECTED_STRING_ID', collection, id: row._id});
    if (row.code && codes.has(row.code) && collection !== 'placement_test_sets') issues.push({type: 'DUPLICATE_CODE', collection, code: row.code});
    codes.add(row.code);
  }
}
const topics = new Set(g.grammar_topics.map(row => row._id));
const questions = new Set(p.placement_questions.map(row => row._id));
const media = new Set(p.media_assets.map(row => row._id));
for (const row of g.grammar_lessons) if (!topics.has(row.topic_id)) issues.push({type: 'MISSING_TOPIC', id: row._id});
for (const row of p.placement_test_sets) for (const id of row.question_ids) if (!questions.has(id)) issues.push({type: 'MISSING_QUESTION', id});
for (const row of p.placement_questions) if (row.skill === 'LISTENING' && !media.has(row.audio_media_id)) issues.push({type: 'MISSING_MEDIA', id: row._id});
for (const row of p.placement_audio_assets) if (!media.has(row.media_id)) issues.push({type: 'MISSING_MEDIA', id: row._id});
console.log(JSON.stringify({files: files.length, documents, identicalDuplicates, issues,
  idPolicy: 'Compare IDs within a collection, preserve explicit BSON types; never convert UUID/code strings to ObjectId. Import with MONGO_IMPORT_OBJECT_ID_FIELDS=none.'}, null, 2));
if (issues.length) process.exitCode = 1;

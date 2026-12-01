import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import assert from 'node:assert/strict';
const root=path.dirname(fileURLToPath(import.meta.url));
const read=file=>JSON.parse(fs.readFileSync(path.join(root,'samples',file),'utf8')).collections;
const g=read('grammar/grammar-cefr-a1-b2.v2.importer.json');
const p=read('placement/placement-demo-catalog.importer.json');
assert.deepEqual(Object.keys(g).sort(),['grammar_counters','grammar_lesson_progress','grammar_lessons','grammar_published_revisions','grammar_topics']);
assert.equal(g.grammar_topics.filter(t=>t.status==='PUBLISHED').length,39);
assert.equal(g.grammar_topics.filter(t=>t.status==='DRAFT').length,4);
assert.equal(g.grammar_lessons.filter(l=>l.status==='PUBLISHED').length,99);
assert.equal(g.grammar_lessons.filter(l=>l.status==='DRAFT').length,7);
assert.equal(g.grammar_published_revisions.length,99);
const topics=new Map(g.grammar_topics.map(t=>[t._id,t]));
const revisions=new Map(g.grammar_published_revisions.map(r=>[r._id,r]));
for(const lesson of g.grammar_lessons){
 assert.equal(lesson.status,topics.get(lesson.topic_id).status);
 assert.equal(lesson.ready,true);
 if(lesson.status==='PUBLISHED'){
  assert.equal(lesson.draft??null,null);
  assert.ok(lesson.first_published_at?.$date);
  const revision=revisions.get(lesson._id+':'+lesson.content_version);
  assert.ok(revision);
  assert.equal(revision.topic_id,lesson.topic_id);
  assert.equal(revision.lesson_id,lesson._id);
  assert.deepEqual(revision.content,lesson.published);
 }else assert.ok(lesson.draft);
}
assert.equal(g.grammar_lesson_progress.length,0);
assert.equal(p.placement_test_sets.filter(t=>t.status==='PUBLISHED').length,7);
assert.equal(p.placement_test_sets.filter(t=>t.status==='DRAFT').length,9);
console.log('PASS: ready-to-learn catalogs;39/4 Grammar topics,99/7 lessons,99 revisions;7/9 Placement forms; no learner progress.');

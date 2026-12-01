/* Read-only guard for the canonical Placement and Grammar development catalogs. */
(function () {
  'use strict';
  var fs = require('fs');
  function fail(message) { throw new Error(message); }
  var uri = process.env.CATALOG_PREFLIGHT_URI;
  var database = process.env.CATALOG_PREFLIGHT_DATABASE;
  if (!uri || !database) fail('CATALOG_PREFLIGHT_URI and CATALOG_PREFLIGHT_DATABASE are required.');
  if (/^(admin|config|local)$|(^|[_-])prod(uction)?($|[_-])/i.test(database)) {
    fail('Refusing system or production-like database: ' + database);
  }
  var moduleList = (process.env.CATALOG_PREFLIGHT_MODULES || 'placement,grammar')
    .split(',').map(function (m) { return m.trim().toLowerCase(); }).filter(Boolean);
  var checkPlacement = moduleList.indexOf('placement') !== -1;
  var checkGrammar = moduleList.indexOf('grammar') !== -1;
  if (!checkPlacement && !checkGrammar) fail('CATALOG_PREFLIGHT_MODULES must include placement and/or grammar.');

  var root = process.env.CATALOG_PREFLIGHT_ROOT || '/workspace';
  function read(file) { return EJSON.parse(fs.readFileSync(root + '/' + file, 'utf8')); }
  var grammar = read('tools/mongo-json-importer/samples/grammar/grammar-cefr-a1-b2.v2.importer.json').collections;
  var counter = read('tools/mongo-json-importer/samples/grammar/grammar-cefr-a1-b2.counter-bootstrap.importer.json').collections.grammar_counters[0];
  var placement = read('tools/mongo-json-importer/samples/placement/placement-demo-catalog.importer.json').collections;
  var target = new Mongo(uri).getDB(database);

  function same(a, b) {
    return EJSON.stringify(a, null, 0, { relaxed: false }) === EJSON.stringify(b, null, 0, { relaxed: false });
  }

  function inspectRows(collectionName, rows, projection) {
    var matching = 0, mismatched = 0, missing = 0;
    var sampleMismatches = [];
    rows.forEach(function (row) {
      var actual = target.getCollection(collectionName).findOne({ _id: row._id });
      if (!actual) {
        missing++;
        return;
      }
      if (same(projection(actual), projection(row))) {
        matching++;
      } else {
        mismatched++;
        if (sampleMismatches.length < 5) sampleMismatches.push(String(row._id));
      }
    });
    return { total: rows.length, matching: matching, mismatched: mismatched, missing: missing, sampleMismatches: sampleMismatches };
  }

  function placementQuestion(value) {
    return {
      _id: value._id, code: value.code, skill: value.skill, level: value.level, prompt: value.prompt,
      passage: value.passage, options: value.options, correct_option_id: value.correct_option_id,
      explanation: value.explanation, transcript: value.transcript, status: value.status,
      revision: value.revision, publication_guard: value.publication_guard, audio_media_id: value.audio_media_id
    };
  }
  function placementForm(value) {
    return { _id: value._id, code: value.code, name: value.name, version: value.version, status: value.status, question_ids: value.question_ids, items: value.items };
  }
  function mediaAssetProj(value) {
    return { _id: value._id, storage: value.storage, purpose: value.purpose, access_policy: value.access_policy };
  }
  function placementAudioProj(value) {
    return { _id: value._id, media_id: value.media_id, status: value.status };
  }
  function grammarTopic(value) {
    return {
      _id: value._id, code: value.code, level: value.level, order: value.order,
      title_vi: value.title_vi, title_en: value.title_en, description: value.description,
      schema_version: value.schema_version
    };
  }
  function grammarLesson(value) {
    var lifecycleValid = value.schema_version === 2 && ['DRAFT', 'PUBLISHED'].indexOf(value.status) !== -1;
    if (value.status === 'PUBLISHED') {
      var revision = target.grammar_published_revisions.findOne({lesson_id: value._id, topic_id: value.topic_id, content_version: value.content_version});
      lifecycleValid = lifecycleValid && !!value.published && !!revision && same(revision.content, value.published);
    }
    return { _id: value._id, topic_id: value.topic_id, code: value.code, order: value.order, draft: value.draft, lifecycleValid: lifecycleValid };
  }

  function classifyPlacement() {
    var questionCount = target.placement_questions.countDocuments();
    var formCount = target.placement_test_sets.countDocuments();
    var publishedFormCount = target.placement_test_sets.countDocuments({ status: 'PUBLISHED' });
    var draftFormCount = target.placement_test_sets.countDocuments({ status: 'DRAFT' });
    var mediaCount = target.media_assets.countDocuments({ purpose: 'PLACEMENT_LISTENING' });
    var audioCount = target.placement_audio_assets.countDocuments();
    var attemptCount = target.placement_attempts.countDocuments();
    var resultCount = target.placement_results.countDocuments();
    var hasLearnerHistory = (attemptCount + resultCount) > 0;

    if (questionCount + formCount + mediaCount + audioCount + attemptCount + resultCount === 0) {
      return {
        state: 'EMPTY',
        questionCount: questionCount, formCount: formCount,
        publishedFormCount: publishedFormCount, draftFormCount: draftFormCount,
        mediaCount: mediaCount, audioCount: audioCount,
        attemptCount: attemptCount, resultCount: resultCount, hasLearnerHistory: false
      };
    }

    var qStats = inspectRows('placement_questions', placement.placement_questions, placementQuestion);
    var fStats = inspectRows('placement_test_sets', placement.placement_test_sets, placementForm);
    var mStats = inspectRows('media_assets', placement.media_assets, mediaAssetProj);
    var aStats = inspectRows('placement_audio_assets', placement.placement_audio_assets, placementAudioProj);

    var canonicalFormIds = placement.placement_test_sets.map(function (r) { return r._id; });
    var extraActiveForms = target.placement_test_sets.countDocuments({
      _id: { $nin: canonicalFormIds },
      status: { $in: ['PUBLISHED', 'DRAFT'] }
    });
    var legacyFormIdsPresent = target.placement_test_sets.countDocuments({
      _id: { $in: ['PLT-V3-DEV-001', 'PLT-V3-DEV-001-V1', 'PLT-V3-DEV-001-V2', 'PLT-V3-DEV-001-V3'] }
    });

    var exact = qStats.matching === 320 && qStats.mismatched === 0 && questionCount === 320
      && fStats.matching === 16 && fStats.mismatched === 0 && extraActiveForms === 0
      && publishedFormCount === 7 && draftFormCount === 9
      && mStats.matching === 96 && mStats.mismatched === 0
      && aStats.matching === 96 && aStats.mismatched === 0;

    if (exact) {
      return {
        state: 'CANONICAL',
        questionCount: questionCount, formCount: formCount,
        publishedFormCount: publishedFormCount, draftFormCount: draftFormCount,
        mediaCount: mediaCount, audioCount: audioCount,
        attemptCount: attemptCount, resultCount: resultCount, hasLearnerHistory: hasLearnerHistory
      };
    }

    var isPureLegacy = (qStats.matching === 0 && qStats.mismatched > 0)
      || (legacyFormIdsPresent > 0 && fStats.matching === 0);
    var state = isPureLegacy ? 'LEGACY' : 'MIXED';

    return {
      state: state,
      questionCount: questionCount, formCount: formCount,
      publishedFormCount: publishedFormCount, draftFormCount: draftFormCount,
      mediaCount: mediaCount, audioCount: audioCount,
      attemptCount: attemptCount, resultCount: resultCount, hasLearnerHistory: hasLearnerHistory,
      questions: qStats, forms: fStats, mediaAssets: mStats, audioAssets: aStats,
      extraActiveForms: extraActiveForms, legacyFormIdsPresent: legacyFormIdsPresent
    };
  }

  function classifyGrammar() {
    var topicCount = target.grammar_topics.countDocuments();
    var lessonCount = target.grammar_lessons.countDocuments();
    var counterCount = target.grammar_counters.countDocuments();
    var progressCount = target.grammar_lesson_progress.countDocuments();
    var revisionCount = target.grammar_published_revisions.countDocuments();
    var sessionCount = target.grammar_practice_sessions.countDocuments();
    var unlockCount = target.grammar_level_unlocks.countDocuments();
    var hasLearnerHistory = (progressCount + revisionCount + sessionCount + unlockCount) > 0;

    if (topicCount + lessonCount + counterCount + progressCount + revisionCount + sessionCount + unlockCount === 0) {
      return {
        state: 'EMPTY',
        topicCount: topicCount, lessonCount: lessonCount, counterCount: counterCount,
        progressCount: progressCount, revisionCount: revisionCount,
        sessionCount: sessionCount, unlockCount: unlockCount, hasLearnerHistory: false
      };
    }

    var wrongTopicCodes = 0;
    grammar.grammar_topics.forEach(function (row) {
      var found = target.grammar_topics.findOne({ code: row.code });
      if (found && found._id !== row._id) wrongTopicCodes++;
    });

    var wrongLessonCodes = 0;
    grammar.grammar_lessons.forEach(function (row) {
      var found = target.grammar_lessons.findOne({ code: row.code });
      if (found && found._id !== row._id) wrongLessonCodes++;
    });

    var legacyEmbeddedTopics = target.grammar_topics.countDocuments({
      $or: [{ lessons: { $exists: true } }, { schema_version: { $ne: 2 } }]
    });

    var storedCounter = target.grammar_counters.findOne({ _id: counter._id });
    var counterProjection = storedCounter ? {
      _id: storedCounter._id,
      topic_sequence: storedCounter.topic_sequence,
      ordering_revision: storedCounter.ordering_revision
    } : null;
    var expectedCounter = {
      _id: counter._id,
      topic_sequence: counter.topic_sequence,
      ordering_revision: counter.ordering_revision
    };
    var counterMatches = !!(storedCounter && same(counterProjection, expectedCounter));
    var counterNumericMatchesOnly = !!(storedCounter && !counterMatches
      && Number(storedCounter.topic_sequence) === Number(counter.topic_sequence)
      && Number(storedCounter.ordering_revision) === Number(counter.ordering_revision));

    var tStats = inspectRows('grammar_topics', grammar.grammar_topics, grammarTopic);
    var lStats = inspectRows('grammar_lessons', grammar.grammar_lessons, grammarLesson);

    var canonical = wrongTopicCodes === 0 && wrongLessonCodes === 0
      && legacyEmbeddedTopics === 0 && counterMatches
      && tStats.matching === grammar.grammar_topics.length && tStats.mismatched === 0 && topicCount === grammar.grammar_topics.length
      && lStats.matching === grammar.grammar_lessons.length && lStats.mismatched === 0 && lessonCount === grammar.grammar_lessons.length;

    if (canonical) {
      return {
        state: 'CANONICAL',
        topicCount: topicCount, lessonCount: lessonCount, counterCount: counterCount,
        progressCount: progressCount, revisionCount: revisionCount,
        sessionCount: sessionCount, unlockCount: unlockCount, hasLearnerHistory: hasLearnerHistory
      };
    }

    var isLegacy = wrongTopicCodes > 0 || wrongLessonCodes > 0 || legacyEmbeddedTopics > 0
      || (storedCounter && !counterMatches && tStats.matching === 0 && lStats.matching === 0);
    var state = isLegacy ? 'LEGACY' : 'MIXED';

    return {
      state: state,
      topicCount: topicCount, lessonCount: lessonCount, counterCount: counterCount,
      progressCount: progressCount, revisionCount: revisionCount,
      sessionCount: sessionCount, unlockCount: unlockCount, hasLearnerHistory: hasLearnerHistory,
      wrongTopicCodes: wrongTopicCodes, wrongLessonCodes: wrongLessonCodes,
      legacyEmbeddedTopics: legacyEmbeddedTopics,
      counterPresent: !!storedCounter, counterMatches: counterMatches, counterBsonMismatchOnly: counterNumericMatchesOnly,
      topics: tStats, lessons: lStats
    };
  }

  var report = { mode: 'READ_ONLY_PREFLIGHT', database: database, modules: moduleList };
  if (checkPlacement) report.placement = classifyPlacement();
  if (checkGrammar) report.grammar = classifyGrammar();

  var states = [];
  if (report.placement) states.push(report.placement.state);
  if (report.grammar) states.push(report.grammar.state);

  report.safeForInitialImport = states.every(function (s) { return s === 'EMPTY'; });
  report.canSkipImport = states.every(function (s) { return s === 'CANONICAL'; });
  report.blocked = states.some(function (s) { return s === 'LEGACY' || s === 'MIXED'; });

  printjson(report);
  if (report.blocked) quit(2);
}());

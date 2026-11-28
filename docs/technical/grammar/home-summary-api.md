# Learner Grammar home summary

`GET /api/v1/grammar/home-summary` requires USER (inherited roles included), uses
the standard ApiResponse envelope and `Cache-Control: no-store`. The existing
GrammarLearnerServiceImpl adds a separate GrammarHomeSummaryService operation;
no existing endpoint, interface method, payload or transition is changed.

`asOf` is observation time, not a transactional snapshot. `counts.completedLessons`
and `inProgressLessons` count only currently Published lessons of Published topics.
The existing published-lesson status policy includes pending restored completion.
These are current catalog totals, not lifetime achievements. Archived lessons and
their scores do not count. Stored/profile level access and sequential lesson
availability are reused; summary never invokes roadmap, materializes completions,
evaluates new unlocks, writes a learner lock or changes progress.

`currentTopic` selects an accessible, started topic with an eligible unfinished
lesson, by most recent published-lesson `last_studied_at` descending (null last),
then topic ID. Its lesson is the most recently studied eligible IN_PROGRESS lesson
(ID tie-break), otherwise the first eligible NOT_STARTED lesson in lesson order.
It returns topic ID/bilingual titles/level, scoped completed/total lesson counts,
and lesson ID/bilingual titles/status, lastScore, bestScore and maxScore=5. Scores
belong only to this lesson and are null when absent. Content edits retain the
module's durable-progress semantics; scores are not a new mastery judgment.

States: AVAILABLE, NOT_STARTED (no saved progress), NO_CURRENT_LEARNING (no eligible
unfinished started topic, including completed or unavailable history). Null currentTopic
is normal in the latter two. UI offers Grammar discovery; actions revalidate access.
Failures propagate rather than becoming zeroes or empty states.

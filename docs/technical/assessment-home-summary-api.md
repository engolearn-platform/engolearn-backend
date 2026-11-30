# Learner Assessment home summary

`GET /api/v1/assessment/home-summary` is a new read-only USER endpoint (inherited
roles included) returning ApiResponse and `Cache-Control: no-store`. It does not
call the existing result/history service operations, settle attempts, acquire a
gate, grant analysis access, save the result or change existing endpoints.

`state=NO_COMPLETED_ASSESSMENT` has null latestResult. This means no visible READY
result with submitted_at, not no attempts ever. `AVAILABLE` contains latestResult:
attemptId, submittedAt, level (the test level, not profile), score/maxScore=100,
readingCorrect/readingTotal, listeningCorrect/listeningTotal, fullAnalysis,
demonstration and weakSkills. `asOf` is observation time, not a transactional snapshot.
The owner-scoped Mongo read sorts submitted_at descending, then native _id descending,
limits to one, and omits demonstrations unless dev is active and prod absent.

Scoring and skill visibility reuse the existing pure AssessmentMapper and read-only
grant/revocation checks. Weak skills are only visible skills with NEEDS_PRACTICE;
fullAnalysis=false may hide additional weaknesses and must not be presented as an
exhaustive assessment. An empty weakSkills list does not imply overall mastery.
Reading/Listening denominators come from the attempt's frozen unit questions and
section kinds, not a fixed 25/25 split or current published paper. No answer keys,
questions, binding, grants or other learner data are serialized into the summary.
Provider/data errors remain errors, never an empty or zero fallback. Detail actions
continue to use the existing owner/grant guarded result/review endpoints.

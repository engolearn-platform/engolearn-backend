# Learner Speaking home summary

`GET /api/v1/speaking/home-summary` is an additive read-only USER endpoint (inherited
roles included), returning ApiResponse and `Cache-Control: no-store`. It reads only
owner_id-scoped, non-deleted speaking_v2_sessions, including unfinished sessions as
the current history does. Legacy speaking_sessions are deliberately excluded.
No Topic access, Quota consumption, provider call, recovery, session mutation or
assessment finalization is triggered. Existing APIs remain unchanged.

`state=NOT_STARTED` means no non-deleted V2 sessions: sessionCount=0,
speechDurationMs=0, latestSession=null. It does not mean there was never deleted or
legacy history. `AVAILABLE` returns sessionCount and the sum of persisted learner
speech_duration_ms across that same population (not wall-clock session duration,
assistant audio or quota-billed duration). Session count includes saved sessions
with no completed turns, so it must not be labeled completed conversations.

latestSession is selected by created_at descending, ID descending, with ID, saved
scope title, createdAt/endedAt, status, speechDurationMs, assessmentStatus and optional
criteria. This matches history recency, not last activity time. Criteria contain
status, nullable score, maxScore and reason. Pronunciation/fluency maxScore=100;
Grammar/vocabulary maxScore=5, preserving the existing rubric. Only ASSESSED can
expose a score; INSUFFICIENT_DATA/UNAVAILABLE never become zero. Pending assessment
may have no criteria. No transcript, audio/media IDs, prompt, feedback examples or
provider payloads are returned. The frontend opens the existing guarded result/history
screens rather than treating summary data as a permission to start or resume.

One aggregation returns totals and latest projection; errors remain errors, never
empty fallbacks. asOf is observation time, not a transaction or freshness guarantee.

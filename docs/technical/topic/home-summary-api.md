# Learner Topic home summary

`GET /api/v1/topics/home-summary` is an additive, owner-scoped, read-only endpoint.
It requires USER (including inherited roles), returns `ApiResponse<TopicHomeSummaryResponse>`
and `Cache-Control: no-store`. Existing Topic endpoints are unchanged.

`asOf` is the request observation time, not an atomic snapshot. `counts` contains
`inProgress` and `completed`, using the existing personal catalog's current visible
content and current generation rules, not lifetime totals. `currentTopic` selects
the first in-progress personal catalog row by last access descending, null last,
then Topic ID. It includes bilingual titles, cover delivery, level, progress and
optional `currentItem` / `nextItem` (ID/title). A current item requires the existing
normal-learning continuation availability; otherwise the first eligible unstarted
item may be returned as `nextItem`. Actions must be rechecked on the owning screen.

`state=AVAILABLE` has a current topic. `NO_CURRENT_LEARNING` has a null current topic;
it does not assert that the learner never studied (including hidden/reset history).
Zero counts are valid. Failures propagate as errors, never empty or zero fallback.
Summary GET does not start, reset, advance or reconcile attempts. Catalog and detail
are separate reads and can observe concurrent publication or progress changes.

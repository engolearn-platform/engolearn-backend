# Learner Learning Path home summary

`GET /api/learning-paths/home-summary` requires authenticated USER (including inherited
roles), returns ApiResponse and `Cache-Control: no-store`. Existing endpoints and
contracts remain unchanged. Reads use existing LearningPathRepository,
AssessmentResults.latest and the recommendation service; no new cross-feature
dependency, lifecycle reconciliation, grading, creation or day start is introduced.

`asOf` is the clock observation time, not a transactional snapshot. `counts` has
active/completed/cancelled; active means persisted is_active=true and NOT_STARTED
or IN_PROGRESS, not a guarantee that practice is currently available. `currentPath`
is the newest active path (created_at descending, null last, ID descending), with
pathId, level, status, distinct microSkills, currentWeekNo, totalWeeks and nullable
assigned/answered/correct. Absent progress is not converted to zero. `canPractice`
uses the existing pure day availability predicate in the current week; the owning
practice page must revalidate. When false, UI should offer viewing rather than
promise an immediate practice start. Completion is answered/assigned, not status
or week index. The frontend may derive a display title from microSkills.

No current path: the latest owner-scoped READY Assessment source is resolved by
the existing contract (including its dev-demo policy). Recommendation is evaluated
only when there is no active path. `suggestion` contains assessmentAttemptId,
recommendationState, existingPathId and a semantic action, not a frontend URL.

| state | meaning | suggestion.action |
| --- | --- | --- |
| AVAILABLE | Recorded active path; currentPath is present | no suggestion |
| ASSESSMENT_REQUIRED | No source and no past path | OPEN_ASSESSMENT |
| PAST_PATHS_ONLY | No source but past paths, or latest source already has a path | VIEW_PATHS |
| RECOMMENDATION_AVAILABLE | Latest source has eligible skills | VIEW_RECOMMENDATION |
| NO_WEAK_SKILLS | Existing recommendation reports no weak skills | EXPLORE_LEARNING |
| NO_ELIGIBLE_SKILLS | Existing recommendation reports no eligible skills | EXPLORE_LEARNING |

Data errors, unsupported source data and provider failures remain errors, not an
empty-state reason. A concurrent path creation may change recommendation after the
initial active read; creation and practice endpoints retain their own guards.

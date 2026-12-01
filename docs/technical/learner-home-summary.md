# Learner homepage integration

The homepage uses five additive owner-scoped read APIs and the existing profile
API. Existing HTTP endpoints, request/response contracts and business transitions
are preserved. No new feature root, Maven dependency, schema migration or seed is
required. Each summary is independently fetchable/retryable, not a whole-page
atomic snapshot. Every new summary service enforces USER through Spring method
security; CONTENT_MANAGER/ADMIN inherit access. Identity comes from the authenticated
session, never a request userId. All responses use ApiResponse and no-store.

| Request | Frontend sections | Detailed contract |
| --- | --- | --- |
| GET /api/v1/topics/home-summary | Topic counters and continuation | [Topic](topic/home-summary-api.md) |
| GET /api/v1/grammar/home-summary | Grammar counters and continuation | [Grammar](grammar/home-summary-api.md) |
| GET /api/learning-paths/home-summary | Path counters, continuation and empty-state guidance | [Learning Path](learningpath/home-summary-api.md) |
| GET /api/v1/assessment/home-summary | Most recent valid assessment | [Assessment](assessment-home-summary-api.md) |
| GET /api/v1/speaking/home-summary | Speaking empty state or saved-session summary | [Speaking](speaking-ai/home-summary-api.md) |
| GET /api/v1/profile/me (existing) | Profile CEFR | [Authentication/profile](../runbooks/user-auth.md) |

Optional existing `GET /api/micro-skills` supplies current Vietnamese labels for
canonical Learning Path skill names, including inactive historical definitions;
see [catalog](microskill/README.md). Do not persist a second label catalog or invent
a custom name for a path. The UI may derive a concise title from its skill categories.

## UI handling

- Read counts and the continuation card from the same module response. Counters
  are current-state counts, not lifetime achievements. Refer to each owner's
  published-content, generation and deleted-history definitions.
- AVAILABLE means a summary exists. Optional current/next items and canPractice
  control the displayed wording; opening a card never starts a session. Owning
  detail/practice screens recheck access, availability and current state.
- Empty states are successful reads with explicit module state and nullable card.
  They are not HTTP 404. Offer the relevant catalog, assessment or recommendation
  entry point as described by the owning contract. Do not assert no prior history
  when the state only says there is no current visible learning.
- The all-new learner may see a concise introductory message with one emphasized
  action; do not require all modules or invent a mandatory onboarding order.
- Request failure is a per-card error with retry; never substitute zeros or empty
  data. Loading and retry are frontend state, not persisted business state.
- Zero is valid; null scores/level/progress are unavailable, not zero or A1. A zero
  denominator must not produce NaN or a mastery/completion claim.
- Profile CEFR, test level and path level are independent facts. Assessment skill
  visibility and Speaking rubric scales must be preserved. Percentages should use
  the returned counts/owning policy, not sample values from the design.
- Current Topic item title is the existing item title field; a separate translated
  item title is not invented. Grammar provides the stored bilingual lesson names.
- Frontend route strings and localized button/message text stay in the frontend;
  summary IDs and semantic states supply the navigation inputs.

No summary GET creates a path, starts a lesson/conversation, consumes Quota,
settles Assessment, writes an analysis grant, resets Topic progress, materializes
Grammar completion or grants Grammar unlocks. Default unavailable/loading/error
behavior in frontend must not trigger those writes as automatic follow-up requests.

## Verification

Targeted tests cover module summary decisions, preview/revoked/current grants,
fixed snapshot section totals, inherited-role HTTP access and method-proxy denial.
HomeSummaryHttpIntegrationTest exercises all five new endpoints over actual HTTP
and disposable Mongo, checks foreign-owner isolation and unchanged business data,
and verifies Grammar continuation plus non-deleted V2 Speaking totals. Existing
Topic, Grammar unlock and Learning Path reads are included in focused regression
runs. No test writes to the application's configured development database.

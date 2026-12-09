# Module map

| Package | Owns | Boundary |
| --- | --- | --- |
| `user` | User accounts, authentication and profile capabilities | Public `user.contract`; [auth reference](../runbooks/user-auth.md) |
| `topic` | Topic authoring, learner progress and quiz/practice | Uses User and Media contracts; [attempts/quiz](../technical/topic/quiz-api-handoff.md), [completion](../technical/topic/completion-api-handoff.md), [retry/reset](../technical/topic/retry-api-handoff.md) |
| `microskill` | Shared micro-skill definitions, Vietnamese labels and catalog lifecycle | Public `microskill.contract`; [catalog and Learning Path integration](../technical/microskill/README.md) |
| `learningpath` | Learning-path selection, day practice and lifecycle | [List API](../technical/learningpath/learning-path-list-api.md), [day practice](../technical/learningpath/learning-path-day-practice-api.md), [lifecycle job](../technical/learningpath/learning-path-lifecycle-job.md); reads Assessment results only through `assessment.contract.AssessmentResults` |
| `subscription` | Plan/policy versions, immutable period benefits, Trial, purchase eligibility/history and product refund eligibility; entitlement source of truth | Imports Payment commands/results; publishes entitlement/policy facts; [technical entry](../technical/subscription/README.md) |
| `payment` | Checkout, financial/payment/refund state, provider verification and reconciliation | Owns command/result contracts; no Subscription import; [boundary reference](../technical/subscription/module-contract.md#payment-owned-contracts) |
| `quota` | Availability, atomic consumption, actual usage ledger/counters, quota windows and selective policy reset | Uses Subscription entitlement contract; exposes `quota.contract`; [boundary reference](../technical/subscription/module-contract.md#quota-owned-capabilities) |
| `assessment` | Learner periodic assessment F01/F02, paper snapshots, timing, grading, immutable review | Uses Subscription/Quota public contracts; [technical reference](../technical/assessment.md) |
| `grammar` | Grammar authoring/publication, learner roadmap/practice and durable progress | Uses UserLevelLookup through user.contract; [runtime](../technical/grammar/grammar-v2-runtime.md), [module entry](../technical/grammar/README.md) |
| `companion` | Protected learner conversations, ordered history and request-scoped Gemini SSE turns | Uses `user.contract.UserLevelLookup`, bounded `assessment.contract.AssessmentCompanionResults`, read-only `topic.contract.TopicContextLookup` and `topic.contract.TopicCompanionReads`, `learningpath.contract.LearningPathCompanionReads`, and Quota availability/usage contracts; [backend contract and runtime](../technical/ai-companion/README.md) |
| `speaking` | Learner voice sessions, ticket-based WebSocket transport, conversation and speech assessment | Uses User session access, Topic Speaking access/history, Quota availability/usage and Media contracts; [technical entry](../technical/speaking-ai/README.md) |
| `placement` | Guest/User entry assessment, attempts, claim, results and review | Uses shared cookie identity; [module entry](../technical/placement/README.md) |
| `media` | Media asset metadata, public contract and storage-provider integration | Features own upload APIs, business policy, authorization and media references; [integration guide](../technical/media/integration-guide.md) |
| `managementdashboard` | Read-only role-shaped summary orchestration across public owner contracts | [Management Dashboard Summary API](../technical/managementdashboard/README.md) |
| `shared` | Base document types, web/security primitives and domain-neutral durable messaging | No feature business policy |
| `config` | Application wiring and infrastructure configuration | Follow [package policy](package-structure.md) |

Speaking reads Quota availability and records measured usage through public Quota contracts. Assessment F01/F02 implements transactional attempt consumption and reads Subscription analysis access through public contracts. Assessment owns exam timing/media and snapshot results; it does not write User or Learning Path state. Topic/resource access is not a generic Subscription or Quota permission.

The table summarizes responsibility, not a new dependency approval. The authoritative [dependency table](cross-feature-communication.md#approved-feature-dependencies) and [package policy](package-structure.md) govern changes. Do not read another module's collections or use its internal models/repositories. Detailed Payment and Quota documentation remains scoped to their integration with this Subscription pilot; no whole-module migration is implied.

Assessment: [rules and API](../technical/assessment.md). Placement baseline and exact refund-to-analysis delivery remain integration boundaries.

Micro-skill catalog: `microskill` owns bilingual definitions in `micro_skills`; Learning Path uses `microskill.contract`. [Contract](../technical/microskill/README.md). Assessment integration is owned separately and is not implemented in this delivery.

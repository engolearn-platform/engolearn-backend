# Cross-feature communication

Current implementation: Subscription-to-Payment commands, Payment-to-Subscription results and Subscription-to-Quota facts use durable Outbox/receipt delivery. Checkout, paid activation, refund consumers and the optional VNPay worker are implemented. See the [Subscription integration contracts](../technical/subscription/module-contract.md) for current routes and semantics.

Features may depend on one another only through narrow public contracts. The goal is to keep feature internals private and make future extraction possible without rewriting business logic.

This document owns communication mechanisms, caller/provider obligations and the approved feature-dependency graph. Package placement is defined in [package structure](package-structure.md#public-contract-layout); naming and representation are defined in [implementation conventions](implementation-conventions.md#6-public-data-representations). Apply these rules to new and refactored code; existing implementations may still need alignment.

## Allowed communication

New-account registration joins User and Subscription initialization in one Mongo transaction through `SubscriptionAccountInitialization`. This synchronous enrollment creates subscription history before registration succeeds. It does not invoke Payment or Quota and does not replace durable entitlement delivery.

Dev operator exception (2026-11-01, explicitly user-approved): Subscription may synchronously invoke payment.contract.DevPaymentReset while both dev-only capabilities join one local Mongo transaction to release an unresolved test purchase. Both are absent unless dev is active, prod is absent and the explicit flag is enabled. Payment retains ownership of financial eligibility/audit; Subscription retains ownership of source/account guards. No financial outcome fact or entitlement change is fabricated. Ordinary purchase/refund/entitlement flows retain durable Outbox boundaries. See [dev release](../runbooks/dev-purchase-reset.md).

1. **Contract call** — call the provider's public capability interface; callers must not access its entities or repositories.
2. **Event** — publish a fact owned by the publishing feature and let the receiving feature react. Prefer events when a direct call would create a backwards dependency.
3. **ID reference** — store another feature's ID as a plain value, not as a cross-feature object relationship. Request details through that feature's contract when needed.

Direct imports of another feature's controller, service, repository, model, or web DTO are forbidden. Features must not read another feature's collection directly.

## When feature A needs capability from feature B

1. Define the smallest operation and data A needs.
2. Declare the public capability and necessary types using the [public contract layout](package-structure.md#public-contract-layout).
3. Implement it inside B, delegating to B's existing internals rather than exposing them to A.
4. Inject the interface into A; remove direct references to B's internals.
5. Update the dependency table below and run `ArchitectureTest`.

```java
// dictionary/contract/VocabularyLookup.java
public interface VocabularyLookup {
    Optional<VocabSenseDto> findSense(String vocabId, String senseId);
}

// dictionary/service/impl/VocabularyLookupImpl.java
@Service
class VocabularyLookupImpl implements VocabularyLookup {
    // Uses dictionary repositories and maps results to contract DTOs.
}

// topic/service/TopicAuthoringService.java
private final VocabularyLookup vocabularyLookup;
```

## Public contract semantics

- Treat the contract as a public interface: document its input meaning, invariants, absence/failure behavior and ordering/transaction requirements where relevant. Use types such as `Optional` when absence is a valid result.
- Publish only capabilities, types and fields needed by real consumers. Check callers before removing/renaming fields or changing their meaning. Contract data MUST remain stable while callers use it; defensive-copy techniques belong in [implementation conventions](implementation-conventions.md#6-public-data-representations).
- Events describe facts already established. Publication timing, delivery guarantees, retries and recovery require explicit decisions; an event declaration alone does not guarantee delivery.
- Public exceptions describe failures callers can act on. MUST NOT encode HTTP status or expose persistence/framework exceptions as the public failure interface. HTTP translation belongs to the caller's HTTP handling.
- The provider owns the contract and its implementation; the receiving feature owns its event handling. Do not expose provider internals merely to make a caller's implementation easier.

## Approved feature dependencies

A new dependency needs an explicit reason and approval. Keep this table in sync with the architecture decisions; dependency arrows must not form a cycle.

| Feature | May depend on, through contract |
|---|---|
| `assessment` | `subscription.contract` (effective entitlements and verified Premium refund facts), `quota.contract` (atomic consumption), `placement.contract.PlacementBaselineLookup` (owned baseline), `media.contract.MediaManagement` (protected audio), `user.contract.UserAssessmentProgress` (periodic progress), `user.contract.UserLevelPromotion` (monotonic learning level), `microskill.contract.MicroSkillLookup` (Vietnamese labels and transactional retention of active definitions) |
| `learningpath` | `assessment.contract.AssessmentResults` for owner-scoped READY results and batch source validation; no direct Assessment collection access; `user.contract.UserLevelLookup` for current practice level (user-approved learning-path level fix); `media.contract.MediaManagement` for protected passage audio upload, authorized preview/readiness, creation-time media validation and owner-authorized learner snapshot audio delivery/renewal (owner-approved admin and learner Media flows); `microskill.contract.MicroSkillLookup` for catalog definitions, bilingual labels and atomic reference retention (owner-approved catalog integration) |
| `microskill` | None; owns shared definitions and exposes `microskill.contract.MicroSkillLookup` |
| `dictionary` | None |
| `topic` | `dictionary`, `user.contract`, `media.contract.MediaManagement` for Topic-owned protected content media |
| `user` | `subscription.contract.SubscriptionAccountInitialization` for new-account enrollment in the registration Mongo transaction |
| `subscription` | `payment.contract` for purchase/refund commands and results; conditional dev-only reset capability as described above |
| `quota` | `subscription.contract` (effective-entitlement lookup and durable Subscription-owned facts) |
| `payment` | None; must never depend on Subscription |
| `media` | None; provider exposes `media.contract.MediaManagement`; consuming features declare their own dependency when they integrate it |
| `grammar` | `user.contract.UserLevelLookup` for read-only profile-based roadmap and access; Grammar persists its own permanent unlocks only (owner-approved 2026-11-23). See [integration design](../technical/grammar/grammar-placement-level-integration.md). |
| `companion` | `user.contract.UserLevelLookup` for the learner's current CEFR context; `assessment.contract.AssessmentCompanionResults` for bounded owner-scoped Assessment context; `quota.contract.QuotaAvailability` for pre-inference availability and `quota.contract.QuotaUsageRecording` for completed-turn usage (approved for AI Companion M2); `topic.contract.TopicContextLookup` for bounded read-only Screen Awareness (approved for M4); Phase 1 approved read-only learning context via `topic.contract.TopicCompanionReads` and `learningpath.contract.LearningPathCompanionReads`, and dated grant-aware history through the existing `assessment.contract.AssessmentCompanionResults`. No cross-feature repository or collection reads. |
| `placement` | `media.contract.MediaManagement` for Placement-owned audio upload and response delivery (user-approved 2026-11-23); `user.contract.UserLevelPromotion` for atomic monotonic profile promotion on owned completion/Guest claim and explicit learning activation (user-approved 2026-11-08) |
| `managementdashboard` | Read-only `topic`, `grammar`, `learningpath`, `user`, `subscription` and `placement` summary providers; administration providers are invoked only for authenticated `ROLE_ADMIN` callers |
| `speaking` | `user.contract.AccountSessionAccess` for live ticket and inbound socket session checks, `topic.contract.TopicSpeakingAccess` for new-session admission, `topic.contract.TopicSpeakingHistory` for current learning status and published metadata, `quota.contract.QuotaAvailability`, `quota.contract.QuotaUsageRecording` for measured Speaking usage, `media.contract.MediaManagement` for protected audio |

Payment owns commands in `payment.contract.dto` and facts in `payment.contract.event`; Subscription owns the receiving result consumer. Payment must never import Subscription types. Quota consumes Subscription-owned entitlement/policy facts and can resolve effective entitlements through its public capability.

Normal durable routes use local producer state/Outbox and consumer receipt/effect transactions. Recipient-scoped leases, fencing and acknowledgment after commit prevent one recipient from claiming or completing another recipient's work; lost acknowledgment permits duplicate-safe redelivery. Trial and actual Free-policy activation use this same durable path, with no parallel in-memory-only publication. No broker or historical lost-event backfill is implied. See [ADR-0002](decisions/ADR-0002-durable-subscription-payment-quota-delivery.md) and [implemented delivery contract](../technical/subscription/module-contract.md#delivery-and-transactions).

`ArchitectureTest` does **not** currently enforce this table as an exact allow-list, so reviewers must check that new dependencies are listed and approved. The complete list of current checks is maintained in [package structure](package-structure.md#what-is-automatically-enforced).

## Future service extraction — not part of current work

When a feature is extracted, its provider may expose a private/internal HTTP adapter and the caller may implement the same capability interface with a REST client. Keep service logic dependent on the interface so the transport can change without rewriting business logic. Do not build internal controllers, REST clients, or shared contract libraries before that extraction is approved.

Placement/Profile integration: User owns conditional level persistence; Placement owns result validation and the joint Mongo transaction. No direct Placement access to User collections, no Topic behavior change. See [integration handoff](../technical/placement/placement-profile-level-integration.md).

## Micro-skill catalog integration

Owner-approved dependency: `learningpath` → `microskill.contract.MicroSkillLookup` for definition lookup, bilingual response metadata and atomic reference retention. `microskill` has no feature dependencies. Assessment integration remains with its owner; no Assessment dependency is added by this change. [Contract](../technical/microskill/README.md).

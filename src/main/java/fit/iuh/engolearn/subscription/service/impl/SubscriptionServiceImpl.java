package fit.iuh.engolearn.subscription.service.impl;

import fit.iuh.engolearn.subscription.contract.*;
import fit.iuh.engolearn.subscription.contract.dto.*;
import fit.iuh.engolearn.subscription.contract.event.EntitlementChangedEvent;
import fit.iuh.engolearn.subscription.contract.exception.SubscriptionUnavailableException;
import fit.iuh.engolearn.subscription.dto.response.*;
import fit.iuh.engolearn.subscription.exception.SubscriptionRequestException;
import fit.iuh.engolearn.subscription.mapper.SubscriptionModelMapper;
import fit.iuh.engolearn.subscription.model.*;
import fit.iuh.engolearn.subscription.model.enums.PeriodKind;
import fit.iuh.engolearn.subscription.repository.SubscriptionRepository;
import fit.iuh.engolearn.subscription.service.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SubscriptionServiceImpl
        implements SubscriptionService, EffectiveEntitlementProvider, SubscriptionEntitlementUpdates {
    private final SubscriptionRepository store;
    private final SubscriptionTransactions transactions;
    private final Clock clock;
    private final SubscriptionMessagePublisher messages;
    private final SubscriptionProductService productCatalog;

    public List<PlanCardResponse> plans() {
        try {
            policy("FREE", clock.instant());
            return productCatalog.publicPlans();
        } catch (RuntimeException ex) {
            throw new SubscriptionRequestException(
                    503, "PLAN_CONFIGURATION_UNAVAILABLE", "Published plan configuration cannot be confirmed");
        }
    }

    @Override
    public PlanCardResponse product(String planCode) {
        try {
            return productCatalog.publicPlan(planCode);
        } catch (SubscriptionRequestException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new SubscriptionRequestException(
                    503, "PLAN_CONFIGURATION_UNAVAILABLE", "Published plan configuration cannot be confirmed");
        }
    }

    private SubscriptionAccount account(String userId) {
        SubscriptionAccount a = store.findAccount(userId);
        if (a == null || a.getProvenance() == null) throw new SubscriptionUnavailableException();
        return a;
    }

    private SubscriptionPeriod active(List<SubscriptionPeriod> periods, Instant at) {
        return EffectivePeriodPolicy.active(periods, at);
    }

    public PolicyVersion policy(String scope, Instant at) {
        PolicyState s = store.findPolicyState(scope);
        if (s == null) throw new SubscriptionUnavailableException();
        String id = s.getPendingVersionId() != null && !at.isBefore(s.getPendingEffectiveAt())
                ? s.getPendingVersionId()
                : s.getActiveVersionId();
        PolicyVersion p = store.findPolicyVersion(id);
        if (p == null || at.isBefore(p.getEffectiveAt())) throw new SubscriptionUnavailableException();
        return p;
    }

    @Override
    public EffectiveEntitlementDto resolveEffectiveEntitlement(String userId, Instant at) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return transactions.independent(() -> resolveOwnedEntitlement(userId, at));
            } catch (RuntimeException failure) {
                if (attempt == 2 || !retryable(failure)) throw new SubscriptionUnavailableException(failure);
                pauseBeforeRetry(attempt);
            }
        }
        throw new SubscriptionUnavailableException();
    }

    public void refreshOwned(String userId, Instant at) {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Entitlement changes require the Subscription transaction");
        resolveOwnedEntitlement(userId, at);
    }

    private EffectiveEntitlementDto resolveOwnedEntitlement(String userId, Instant at) {
        SubscriptionAccount a = account(userId);
        SubscriptionPeriod p = active(store.findPeriodsNewestFirst(userId), at);
        EffectiveEntitlementDto candidate;
        if (p != null) {
            candidate = SubscriptionModelMapper.entitlement(
                    userId,
                    a.getEntitlementVersion(),
                    p.getSnapshot().getPolicyScope().name(),
                    p.getSnapshot().getPolicySnapshotId(),
                    p.getSnapshot().getPolicyVersion(),
                    p.getSnapshot(),
                    0,
                    p.getPeriodStartAt(),
                    p.getPeriodEndAt(),
                    p.getBenefits(),
                    p.getKind() == PeriodKind.TRIAL ? "TRIAL" : p.getBenefits().getPlanCode());
        } else {
            PolicyVersion free = policy("FREE", at);
            PolicyState state = store.findPolicyState("FREE");
            boolean pending = Objects.equals(state.getPendingVersionId(), free.getId());
            Instant validUntil = state.getPendingEffectiveAt() != null && at.isBefore(state.getPendingEffectiveAt())
                    ? state.getPendingEffectiveAt()
                    : null;
            candidate = SubscriptionModelMapper.entitlement(
                    userId,
                    a.getEntitlementVersion(),
                    "FREE",
                    free.getId(),
                    free.getVersion(),
                    free.getSnapshot(),
                    state.getActivationSequence() + (pending ? 1 : 0),
                    free.getEffectiveAt(),
                    validUntil,
                    free.getBenefits(),
                    "FREE");
        }
        String fingerprint = fit.iuh.engolearn.shared.messaging.MessageHashes.hash(String.join(
                "|",
                candidate.policyScope(),
                candidate.policySnapshotId(),
                Long.toString(candidate.policyVersion()),
                Long.toString(candidate.policyActivationSequence()),
                candidate.effectiveAt().toString(),
                String.valueOf(candidate.validUntil()),
                String.valueOf(candidate.planCode()),
                String.join(",", candidate.serviceRights()),
                Boolean.toString(candidate.managedProduct())));
        if (fingerprint.equals(a.getEntitlementFingerprint())) return candidate;
        if (!store.advanceEntitlement(a, fingerprint))
            throw new org.springframework.dao.OptimisticLockingFailureException("Entitlement revision changed");
        EffectiveEntitlementDto changed = new EffectiveEntitlementDto(
                candidate.userId(),
                Math.addExact(candidate.entitlementVersion(), 1),
                candidate.policyScope(),
                candidate.policySnapshotId(),
                candidate.policyVersion(),
                candidate.policyActivationSequence(),
                candidate.effectiveAt(),
                candidate.validUntil(),
                candidate.policySnapshot(),
                candidate.planCode(),
                candidate.serviceRights(),
                candidate.managedProduct());
        messages.entitlementChanged(new EntitlementChangedEvent(changed));
        return changed;
    }

    public MySubscriptionSummaryResponse summary(String userId) {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            return transactions.execute(() -> summary(userId));
        try {
            Instant at = clock.instant();
            SubscriptionAccount a = account(userId);
            List<SubscriptionPeriod> periods = store.findPeriodsNewestFirst(userId);
            SubscriptionPeriod p = active(periods, at);
            boolean paid = p != null && !"TRIAL".equals(p.getKind().name());
            String reason = paid ? "ACTIVE_PREMIUM" : a.isTrialUsed() ? "ALREADY_USED" : null;
            SubscriptionPeriod latest = p != null ? p : periods.isEmpty() ? null : periods.getFirst();
            String planCode = p == null
                    ? "FREE"
                    : p.getKind() == PeriodKind.TRIAL
                            ? "TRIAL"
                            : p.getBenefits().getPlanCode();
            return new MySubscriptionSummaryResponse(
                    p == null ? "FREE" : "PREMIUM",
                    p != null
                            ? (paid ? "ACTIVE" : "TRIAL")
                            : latest == null
                                    ? "FREE"
                                    : "REFUNDED".equals(latest.getState().name()) ? "REFUNDED" : "EXPIRED",
                    latest == null ? null : latest.getPeriodStartAt(),
                    latest == null ? null : latest.getPeriodEndAt(),
                    reason == null,
                    reason,
                    p == null
                            ? SubscriptionModelMapper.toDto(policy("FREE", at).getBenefits())
                            : SubscriptionModelMapper.toDto(p.getBenefits()),
                    planCode);
        } catch (SubscriptionUnavailableException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new SubscriptionUnavailableException(ex);
        }
    }

    public ActivationResult activateTrial(String userId, String key) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            return activate(userId, key);
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return transactions.execute(() -> activate(userId, key));
            } catch (SubscriptionRequestException | SubscriptionUnavailableException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                if (!unknownCommit(ex) && retryable(ex)) {
                    if (attempt < 2) {
                        pauseBeforeRetry(attempt);
                        continue;
                    }
                    throw new SubscriptionUnavailableException(ex);
                }
                try {
                    TrialReceipt receipt = store.findTrialReceipt(userId, key);
                    if (receipt != null)
                        return new ActivationResult(SubscriptionModelMapper.toDto(receipt.getResult()), false);
                } catch (RuntimeException lookup) {
                    throw new SubscriptionUnavailableException(lookup);
                }
                throw new SubscriptionUnavailableException(ex);
            }
        }
        throw new SubscriptionUnavailableException();
    }

    private void pauseBeforeRetry(int attempt) {
        java.util.concurrent.locks.LockSupport.parkNanos(
                Duration.ofMillis(50L * (attempt + 1)).toNanos());
        if (Thread.currentThread().isInterrupted()) throw new SubscriptionUnavailableException();
    }

    private boolean unknownCommit(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause())
            if (cause instanceof com.mongodb.MongoException mongo
                    && mongo.hasErrorLabel("UnknownTransactionCommitResult")) return true;
        return false;
    }

    private boolean retryable(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof DuplicateKeyException
                    || cause instanceof org.springframework.dao.OptimisticLockingFailureException) return true;
            if (cause instanceof com.mongodb.MongoException mongo
                    && (mongo.hasErrorLabel("TransientTransactionError")
                            || mongo.getCode() == 112
                            || mongo.getCode() == 11000)) return true;
        }
        return false;
    }

    private ActivationResult activate(String userId, String key) {
        TrialReceipt receipt = store.findTrialReceipt(userId, key);
        if (receipt != null) {
            if (!"ACTIVATE_TRIAL:{}".equals(receipt.getFingerprint()))
                throw new SubscriptionRequestException(
                        409, "IDEMPOTENCY_CONFLICT", "The intent key was already used for another request");
            return new ActivationResult(SubscriptionModelMapper.toDto(receipt.getResult()), false);
        }
        Instant now = Instant.ofEpochMilli(clock.millis());
        SubscriptionAccount a = account(userId);
        SubscriptionPeriod p = active(store.findPeriodsNewestFirst(userId), now);
        if (p != null && !"TRIAL".equals(p.getKind().name()))
            throw new SubscriptionRequestException(409, "PREMIUM_ALREADY_ACTIVE", "Premium is already active");
        boolean created = p == null;
        if (created) {
            if (a.isTrialUsed())
                throw new SubscriptionRequestException(
                        409, "TRIAL_ALREADY_USED", "The one-time Trial has already been used");
            PolicyVersion config = policy("TRIAL", now);
            if (!store.markTrialUsed(a))
                throw new org.springframework.dao.OptimisticLockingFailureException("Subscription revision changed");
            p = store.createSubscriptionPeriod(SubscriptionModelMapper.subscriptionPeriod(
                    UUID.randomUUID().toString(),
                    userId,
                    "TRIAL",
                    "ACTIVE",
                    now,
                    now.plus(Duration.ofDays(7)),
                    config));
        }
        TrialActivationResponse result = new TrialActivationResponse(
                p.getId(),
                p.getPeriodStartAt(),
                p.getPeriodEndAt(),
                p.getSnapshot().getPolicySnapshotId());
        store.recordTrialActivation(SubscriptionModelMapper.trialReceipt(
                UUID.randomUUID().toString(), userId, "ACTIVATE_TRIAL", key, "ACTIVATE_TRIAL:{}", result));
        if (created) {
            resolveOwnedEntitlement(userId, now);
        }
        return new ActivationResult(result, created);
    }
}

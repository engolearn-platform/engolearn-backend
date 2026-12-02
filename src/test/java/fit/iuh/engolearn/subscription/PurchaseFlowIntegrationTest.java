package fit.iuh.engolearn.subscription;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import fit.iuh.engolearn.assessment.repository.AssessmentRepository;
import fit.iuh.engolearn.assessment.service.AssessmentAccess;
import fit.iuh.engolearn.config.AbstractMongoIntegrationTest;
import fit.iuh.engolearn.payment.contract.dto.CreateCheckoutCommandDto;
import fit.iuh.engolearn.payment.contract.event.*;
import fit.iuh.engolearn.payment.contract.event.PaymentExpiredEvent;
import fit.iuh.engolearn.payment.infra.event.CheckoutMessageConsumer;
import fit.iuh.engolearn.payment.model.PaymentTransaction;
import fit.iuh.engolearn.payment.model.enums.PaymentStatus;
import fit.iuh.engolearn.payment.repository.*;
import fit.iuh.engolearn.payment.service.CheckoutService;
import fit.iuh.engolearn.payment.service.PaymentOutcomeService;
import fit.iuh.engolearn.quota.contract.*;
import fit.iuh.engolearn.quota.contract.dto.UsageCommandDto;
import fit.iuh.engolearn.quota.repository.QuotaRepository;
import fit.iuh.engolearn.shared.enums.UserRole;
import fit.iuh.engolearn.shared.messaging.*;
import fit.iuh.engolearn.shared.messaging.repository.DurableMessageRepository;
import fit.iuh.engolearn.shared.security.impl.JwtTokenService;
import fit.iuh.engolearn.subscription.contract.dto.*;
import fit.iuh.engolearn.subscription.dto.request.*;
import fit.iuh.engolearn.subscription.dto.request.CreatePurchaseRequest;
import fit.iuh.engolearn.subscription.dto.response.*;
import fit.iuh.engolearn.subscription.dto.response.PurchaseResponse;
import fit.iuh.engolearn.subscription.exception.SubscriptionRequestException;
import fit.iuh.engolearn.subscription.infra.event.PaymentResultMessageConsumer;
import fit.iuh.engolearn.subscription.model.*;
import fit.iuh.engolearn.subscription.model.enums.*;
import fit.iuh.engolearn.subscription.repository.*;
import fit.iuh.engolearn.subscription.repository.SubscriptionMessageRepository;
import fit.iuh.engolearn.subscription.service.*;
import fit.iuh.engolearn.subscription.service.SubscriptionService;
import fit.iuh.engolearn.user.model.RefreshSession;
import fit.iuh.engolearn.user.model.User;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.ObjectMapper;

@EnabledIfDockerAvailable
@ActiveProfiles("dev")
@Import(PurchaseFlowIntegrationTest.TimeConfig.class)
@TestPropertySource(
        properties = {
            "engolearn.messaging.enabled=false",
            "engolearn.subscription.activation-delay-ms=3600000",
            "engolearn.payment.vnpay.enabled=false",
            "engolearn.payment.vnpay.worker-enabled=false",
            "engolearn.payment.dev-reset.enabled=true"
        })
class PurchaseFlowIntegrationTest extends AbstractMongoIntegrationTest {
    static final Instant START = Instant.parse("2027-01-31T03:00:00Z");
    static final String USER = "68f8f3a9b9e4a12345678901";
    static final CreatePurchaseRequest MONTH = new CreatePurchaseRequest("PREMIUM", "MONTHLY", 1L);

    static class MutableClock extends Clock {
        volatile Instant now = START;

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    static class TimeConfig {
        @Bean
        @Primary
        MutableClock purchaseClock() {
            return new MutableClock();
        }
    }

    @Autowired
    MutableClock clock;

    @Autowired
    List<DurableMessageRepository> repositories;

    @Autowired
    PurchaseService purchases;

    @Autowired
    AssessmentRepository assessment;

    @Autowired
    DevPurchaseResetService devResets;

    @Autowired
    PurchaseRepository store;

    @Autowired
    SubscriptionPublicationService publication;

    @Autowired
    SubscriptionTransactions transactions;

    @Autowired
    DurableMessageDispatcher dispatcher;

    @Autowired
    PaymentTransactionRepository payments;

    @Autowired
    CheckoutService checkout;

    @Autowired
    CheckoutMessageConsumer checkoutConsumer;

    @MockitoSpyBean
    PaymentMessageRepository paymentMessages;

    @Autowired
    MongoMessageTransactions messageTransactions;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    JwtTokenService tokens;

    @Autowired
    AssessmentAccess assessmentAccess;

    @BeforeEach
    void fixtures() {
        clock.now = START;
        repositories.forEach(DurableMessageRepository::ensureStorage);
        quotaStore.ensureIndexes();
        publication.publish(new PublicationManifestRequest(
                "purchase-fixture",
                "isolated-test",
                List.of(new PublicationManifestRequest.PlanRequest(
                        "premium-plan",
                        "PREMIUM",
                        1,
                        START.minusSeconds(1),
                        true,
                        0,
                        new PlanCardResponse(
                                "PREMIUM",
                                "Premium",
                                null,
                                List.of(),
                                List.of(
                                        new PlanBillingOptionResponse("MONTHLY", 100000, "VND"),
                                        new PlanBillingOptionResponse("ANNUAL", 1000000, "VND"))))),
                List.of(policy("FREE", 2), policy("TRIAL", 5), policy("PREMIUM", 10)),
                List.of(new PublicationManifestRequest.AccountHistoryRequest(USER, false, "NEW_ACCOUNT"))));
    }

    PublicationManifestRequest.PolicyRequest policy(String scope, long limit) {
        return new PublicationManifestRequest.PolicyRequest(
                scope + "1",
                scope,
                1,
                START.minusSeconds(1),
                new QuotaPolicySnapshotDto(
                        scope + "1",
                        scope,
                        1,
                        List.of(new QuotaRuleDto("TEST", "Test", limit, "ATTEMPT", "MONTHLY", 0))),
                new CurrentBenefitsResponse(
                        scope.equals("FREE") ? "FREE" : "PREMIUM",
                        scope,
                        scope + "1",
                        List.of(new PlanBenefitResponse("TEST", "Test", "Test benefit", null, 0))));
    }

    String key() {
        return UUID.randomUUID().toString();
    }

    String productsApi() {
        return "http://localhost:" + port + "/api/v1/subscription/admin/products";
    }

    HttpHeaders adminHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        authenticate(headers, ADMIN, UserRole.ADMIN);
        return headers;
    }

    tools.jackson.databind.JsonNode adminCall(
            HttpHeaders headers, HttpMethod method, String path, Object body, int status) {
        RestTemplate client =
                method == HttpMethod.PATCH ? new RestTemplate(new JdkClientHttpRequestFactory()) : restTemplate;
        var response = client.exchange(productsApi() + path, method, new HttpEntity<>(body, headers), String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        try {
            return mapper.readTree(response.getBody()).path("data");
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    tools.jackson.databind.JsonNode createPublishedProduct(
            HttpHeaders headers, String planCode, SubscriptionProductContentRequest content) {
        var created = adminCall(headers, HttpMethod.POST, "", new CreateSubscriptionProductRequest(planCode), 201);
        var saved = adminCall(
                headers,
                HttpMethod.PUT,
                "/" + planCode + "/draft",
                new SaveSubscriptionProductDraftRequest(
                        created.path("draftRevision").asLong(), content),
                200);
        headers.set("Idempotency-Key", key());
        return adminCall(
                headers,
                HttpMethod.POST,
                "/" + planCode + "/publish",
                new PublishSubscriptionProductRequest(
                        saved.path("draftRevision").asLong()),
                201);
    }

    SubscriptionProductContentRequest dynamicContent(boolean fullAnalysis, long attemptLimit) {
        var benefits = new ArrayList<AdminPublicationRequest.PlanBenefitRequest>();
        benefits.add(new AdminPublicationRequest.PlanBenefitRequest(
                "PROFICIENCY_CHECK_ATTEMPT",
                "Số lượt kiểm tra năng lực",
                "Bài kiểm tra năng lực",
                attemptLimit + " lượt/tháng",
                0));
        if (fullAnalysis)
            benefits.add(new AdminPublicationRequest.PlanBenefitRequest(
                    "ASSESSMENT_FULL_ANALYSIS", "Xem phân tích đầy đủ", "Xem phân tích đầy đủ", "Có", 1));
        return new SubscriptionProductContentRequest(
                "Dynamic plan",
                "Integration fixture",
                10,
                benefits,
                List.of(new AdminPublicationRequest.PlanBillingOptionRequest("MONTHLY", 100000L, "VND")),
                List.of(new AdminPublicationRequest.QuotaRuleRequest(
                        "PROFICIENCY_CHECK_ATTEMPT",
                        "Số lượt kiểm tra năng lực",
                        "ATTEMPT",
                        "MONTHLY",
                        attemptLimit,
                        0)));
    }

    void authenticate(HttpHeaders headers, String userId, UserRole role) {
        String sessionId = "purchase-it-session-" + userId;
        mongoTemplate.save(new User(userId, userId + "@example.test", "unused", role, false));
        mongoTemplate.save(RefreshSession.builder()
                .id(sessionId)
                .sessionId(sessionId)
                .accountId(userId)
                .expiresAt(Instant.now().plusSeconds(3600))
                .revoked(false)
                .build());
        headers.set(HttpHeaders.COOKIE, "ACCESS_TOKEN=" + tokens.create(userId, sessionId, "access", 900));
    }

    @Test
    void devResetRetainsUsageAndHistoryAndLateFactsCannotActivateOrReblock() {
        subscriptions.activateTrial(USER, key());
        consumption.consume(new UsageCommandDto(USER, "TEST", 1, "TEST", "dev-reset-usage", "r", null));
        PurchaseResponse p = vnCreate();
        var before = subscriptions.summary(USER);
        assertThat(purchases.detail(USER, p.purchaseReference()).devResetAllowed())
                .isTrue();
        clock.now = START.plusNanos(123456789);
        var reset = devResets.reset(USER, p.purchaseReference());
        assertThat(reset.resetAt()).isEqualTo(Instant.ofEpochMilli(clock.millis()));
        assertThat(devResets.reset(USER, p.purchaseReference())).isEqualTo(reset);
        var released = store.findByReference(p.purchaseReference());
        assertThat(released.isBlocksNewPurchase()).isFalse();
        assertThat(released.getCheckoutUrl()).isNull();
        assertThat(released.getDevResetBy()).isEqualTo(USER);
        assertThat(released.getDevResetPreviousStatus()).isEqualTo(PurchaseStatus.PAYMENT_PENDING);
        assertThat(payments.findById(p.paymentId()).getStatus()).isEqualTo(PaymentStatus.REVIEW_REQUIRED);
        assertThat(payments.findById(p.paymentId()).getDevResetAt()).isEqualTo(reset.resetAt());
        assertThat(subscriptions.summary(USER)).isEqualTo(before);
        assertThat(purchases.detail(USER, p.purchaseReference()).devResetAllowed())
                .isFalse();
        assertThat(vnpay.ipn(vnSigned(vnFields(p))).code()).isEqualTo("99");
        var event = success(p, key(), START);
        paymentEvent(event.eventId(), "PAYMENT_SUCCEEDED", p.purchaseReference(), event);
        drain();
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isFalse();
        var next = create();
        drain();
        var another = success(p, key(), START);
        paymentEvent(another.eventId(), "PAYMENT_SUCCEEDED", p.purchaseReference(), another);
        drain();
        assertThat(store.findBlocking(USER).getPurchaseReference()).isEqualTo(next.purchaseReference());
        assertThat(count("subscription_periods")).isEqualTo(1);
        assertThat(subscriptions.summary(USER)).isEqualTo(before);
        assertThat(count("subscription_purchases")).isEqualTo(2);
        verifyNoInteractions(vnGateway);
    }

    @Test
    void devResetHttpEnforcesOwnerAndRejectsPaidFactsAndRollsBackFailure() {
        PurchaseResponse p = vnCreate();
        String url = "http://localhost:" + port + "/api/v1/subscription/me/purchases/" + p.purchaseReference()
                + "/dev-reset";
        assertThatThrownBy(() -> restTemplate.postForEntity(url, null, String.class))
                .isInstanceOfSatisfying(
                        HttpClientErrorException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(401));
        HttpHeaders headers = new HttpHeaders();
        authenticate(headers, "dev-cm", UserRole.CONTENT_MANAGER);
        assertThatThrownBy(() -> restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(headers), String.class))
                .isInstanceOfSatisfying(
                        HttpClientErrorException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
        // The purchase write failure must roll back the Payment write in the same transaction.
        doThrow(new IllegalStateException("source write failed"))
                .when(resetStore)
                .save(any());
        assertThatThrownBy(() -> devResets.reset(USER, p.purchaseReference()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(payments.findById(p.paymentId()).getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
        doCallRealMethod().when(resetStore).save(any());
        outcomes.confirmSuccess(p.paymentId(), p.amountVnd(), "VND", START);
        assertThatThrownBy(() -> devResets.reset(USER, p.purchaseReference()))
                .isInstanceOfSatisfying(SubscriptionRequestException.class, e -> assertThat(e.code())
                        .isEqualTo("DEV_RESET_NOT_ALLOWED"));
        assertThat(store.findByReference(p.purchaseReference()).getDevResetAt()).isNull();
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
    }

    @MockitoSpyBean
    PurchaseRepository resetStore;

    PurchaseResponse create() {
        return purchases.create(USER, key(), MONTH).purchase();
    }

    void drain() {
        for (int hop = 0; hop < 4; hop++) dispatcher.dispatch();
    }

    long count(String collection) {
        return mongoTemplate.getCollection(collection).countDocuments();
    }

    void paymentEvent(String id, String type, String reference, Object event) {
        messageTransactions.independent(() -> {
            paymentMessages.append(new MessageEnvelopeDto(
                    id, type, 1, reference, "subscription.payment", clock.instant(), mapper.writeValueAsString(event)));
            return null;
        });
    }

    void historyFixture(String id, String owner, PurchaseStatus status, Instant created) {
        store.insert(PremiumPurchase.builder()
                .id(id)
                .purchaseReference(id)
                .userId(owner)
                .idempotencyKey("fixture-" + id)
                .billingPeriod(BillingPeriod.MONTHLY)
                .amountVnd(100000)
                .currency("VND")
                .status(status)
                .intentCreatedAt(created)
                .expiresAt(created.minusSeconds(1))
                .checkoutUrl("https://checkout.example.test/expired")
                .refundReference(status == PurchaseStatus.REFUNDED ? "refund-ref" : null)
                .refundId(status == PurchaseStatus.REFUNDED ? "refund-id" : null)
                .refundStatus(status == PurchaseStatus.REFUNDED ? PurchaseRefundStatus.SUCCEEDED : null)
                .build());
        mongoTemplate.updateFirst(
                org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id")
                                .is(id)),
                new org.springframework.data.mongodb.core.query.Update().set("created_at", created),
                PremiumPurchase.class);
    }

    @Test
    void historyIsOwnerScopedStableAcrossTiesAndConcurrentInsertion() {
        historyFixture("history-a", USER, PurchaseStatus.PAYMENT_PENDING, START);
        historyFixture("history-b", USER, PurchaseStatus.PAYMENT_FAILED, START);
        historyFixture("history-c", USER, PurchaseStatus.REFUNDED, START);
        historyFixture("foreign-z", "another-user", PurchaseStatus.ACTIVE, START.plusSeconds(10));
        var first = purchases.history(USER, 2, null);
        assertThat(first.items())
                .extracting(PurchaseResponse::purchaseReference)
                .containsExactly("history-c", "history-b");
        assertThat(first.items().getFirst().refundReference()).isEqualTo("refund-ref");
        assertThat(first.items().getFirst().refundStatus()).isEqualTo("SUCCEEDED");
        assertThat(first.nextCursor()).isNotBlank();
        historyFixture("history-new", USER, PurchaseStatus.PAYMENT_SETUP_PENDING, START.plusSeconds(1));
        var second = purchases.history(USER, 2, first.nextCursor());
        assertThat(second.items())
                .extracting(PurchaseResponse::purchaseReference)
                .containsExactly("history-a");
        assertThat(second.items().getFirst().checkoutUrl()).isNull();
        assertThat(second.nextCursor()).isNull();
        assertThat(purchases.history("another-user", 20, null).items())
                .extracting(PurchaseResponse::purchaseReference)
                .containsExactly("foreign-z");
        assertThat(count("subscription_purchases")).isEqualTo(5);
    }

    @Test
    void historyHttpRejectsAnonymousBadBoundsAndBadCursor() {
        String url = "http://localhost:" + port + "/api/v1/subscription/me/purchases";
        assertThatThrownBy(() -> restTemplate.getForEntity(url, String.class))
                .isInstanceOfSatisfying(
                        HttpClientErrorException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(401));
        HttpHeaders headers = new HttpHeaders();
        authenticate(headers, USER, UserRole.USER);
        var empty = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(empty.getStatusCode().value()).isEqualTo(200);
        assertThat(empty.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(mapper.readTree(empty.getBody()).path("data").path("items").size())
                .isZero();
        for (String query : List.of("?limit=0", "?limit=51", "?limit=abc", "?cursor=not-a-cursor"))
            assertThatThrownBy(() ->
                            restTemplate.exchange(url + query, HttpMethod.GET, new HttpEntity<>(headers), String.class))
                    .isInstanceOfSatisfying(HttpClientErrorException.class, e -> {
                        assertThat(e.getStatusCode().value()).isEqualTo(400);
                        assertThat(e.getResponseBodyAsString()).contains("INVALID_REQUEST");
                    });
    }

    @Test
    void sameIntentReplaysPinnedPriceAndDifferentSelectionConflicts() {
        String id = key();
        var original = purchases.create(USER, id, MONTH);
        PlanVersion plan = mongoTemplate.findById("premium-plan", PlanVersion.class);
        plan.getPlan().getBillingOptions().getFirst().setAmount(999999);
        mongoTemplate.save(plan);
        var replay = purchases.create(USER, id.toUpperCase(Locale.ROOT), MONTH);
        assertThat(replay.created()).isFalse();
        assertThat(replay.purchase().amountVnd()).isEqualTo(100000);
        assertThat(replay.purchase().purchaseReference())
                .isEqualTo(original.purchase().purchaseReference());
        assertThatThrownBy(() -> purchases.create(USER, id, new CreatePurchaseRequest("PREMIUM", "ANNUAL", 1L)))
                .isInstanceOfSatisfying(SubscriptionRequestException.class, e -> assertThat(e.code())
                        .isEqualTo("IDEMPOTENCY_CONFLICT"));
        assertThat(count("subscription_purchases")).isEqualTo(1);
        assertThat(count("subscription_outbox")).isEqualTo(1);
        assertThatThrownBy(() -> purchases.detail("dev-cm", original.purchase().purchaseReference()))
                .isInstanceOfSatisfying(SubscriptionRequestException.class, e -> assertThat(e.status())
                        .isEqualTo(404));
    }

    @Test
    void dynamicProductPurchaseKeepsPublishedSnapshotAcrossRepublishStopAndRefund() {
        HttpHeaders admin = adminHeaders();
        String code = "INTEGRATION_PLUS";
        var v1 = createPublishedProduct(admin, code, dynamicContent(true, 3));
        assertThat(v1.path("currentVersion").asLong()).isEqualTo(1);
        PurchaseResponse purchase = purchases
                .create(USER, key(), new CreatePurchaseRequest(code, "MONTHLY", 1L))
                .purchase();
        PremiumPurchase order = store.findByReference(purchase.purchaseReference());
        assertThat(order.getPlanCode()).isEqualTo(code);
        assertThat(order.getPlanVersion()).isEqualTo(1);
        assertThat(order.getBenefitsSnapshot().getBenefits())
                .extracting("code")
                .contains("PROFICIENCY_CHECK_ATTEMPT", "ASSESSMENT_FULL_ANALYSIS");
        assertThat(order.getPolicySnapshot().getRules().getFirst().getLimit()).isEqualTo(3);
        assertThat(purchase.planDisplayName()).isEqualTo("Dynamic plan");
        assertThat(purchase.planVersion()).isEqualTo(1);
        assertThat(purchase.planCode()).isEqualTo(code);
        assertThat(purchases.history(USER, 20, null).items().getFirst().planCode())
                .isEqualTo(code);

        var detail = adminCall(admin, HttpMethod.GET, "/" + code, null, 200);
        var saved = adminCall(
                admin,
                HttpMethod.PUT,
                "/" + code + "/draft",
                new SaveSubscriptionProductDraftRequest(
                        detail.path("draftRevision").asLong(), dynamicContent(false, 7)),
                200);
        admin.set("Idempotency-Key", key());
        var v2 = adminCall(
                admin,
                HttpMethod.POST,
                "/" + code + "/publish",
                new PublishSubscriptionProductRequest(
                        saved.path("draftRevision").asLong()),
                201);
        assertThat(v2.path("currentVersion").asLong()).isEqualTo(2);
        adminCall(admin, HttpMethod.PATCH, "/" + code + "/sale", new SetProductSaleStatusRequest("STOPPED"), 200);

        drain();
        outcomes.confirmSuccess(paymentId(purchase), purchase.amountVnd(), "VND", clock.instant());
        drain();
        SubscriptionPeriod period = mongoTemplate.findAll(SubscriptionPeriod.class).stream()
                .filter(value -> value.getKind() != PeriodKind.TRIAL)
                .findFirst()
                .orElseThrow();
        assertThat(period.getBenefits().getPlanCode()).isEqualTo(code);
        assertThat(period.getBenefits().isManagedProduct()).isTrue();
        assertThat(period.getBenefits().getBenefits()).extracting("code").contains("ASSESSMENT_FULL_ANALYSIS");
        assertThat(period.getSnapshot().getRules().getFirst().getLimit()).isEqualTo(3);
        assertThat(subscriptions.summary(USER).currentPlanCode()).isEqualTo(code);
        assertThat(assessmentAccess.currentGrant(USER)).isPresent();
        assertThat(availability
                        .checkAvailability(USER, "PROFICIENCY_CHECK_ATTEMPT")
                        .limit())
                .isEqualTo(3);
        consumption.consume(new UsageCommandDto(
                USER, "PROFICIENCY_CHECK_ATTEMPT", 1, "ASSESSMENT", "dynamic-refund-usage", null, null));

        var refund = subscriptionRefunds
                .request(ADMIN, purchase.purchaseReference(), key(), "Dynamic plan refund")
                .refund();
        drain();
        var refundPayment = refundTransaction(refund);
        assertThat(refundOutcomes.startProcessing(refundPayment.getId())).isTrue();
        refundOutcomes.confirmSuccess(refundPayment.getId(), purchase.amountVnd(), "VND", clock.instant());
        drain();
        assertThat(subscriptions.summary(USER).tier()).isEqualTo("FREE");
        assertThat(subscriptions.summary(USER).currentPlanCode()).isEqualTo("FREE");
        assertThat(assessmentAccess.currentGrant(USER)).isEmpty();
        assertThat(availability.checkAvailability(USER, "TEST").limit()).isEqualTo(2);
        assertThat(count("quota_usage_ledger")).isEqualTo(1);
    }

    @Test
    void differentDynamicPlanCodesStillShareOneLearnerPendingPurchaseLock() throws Exception {
        HttpHeaders admin = adminHeaders();
        createPublishedProduct(admin, "DYNAMIC_ALPHA", dynamicContent(true, 3));
        createPublishedProduct(admin, "DYNAMIC_BETA", dynamicContent(false, 5));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            java.util.function.Function<String, Callable<Boolean>> action = planCode -> () -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    purchases.create(USER, key(), new CreatePurchaseRequest(planCode, "MONTHLY", 1L));
                    return true;
                } catch (SubscriptionRequestException error) {
                    assertThat(error.code()).isEqualTo("PURCHASE_PENDING");
                    return false;
                }
            };
            Future<Boolean> first = pool.submit(action.apply("DYNAMIC_ALPHA"));
            Future<Boolean> second = pool.submit(action.apply("DYNAMIC_BETA"));
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(count("subscription_purchases")).isEqualTo(1);
            assertThat(count("subscription_outbox")).isEqualTo(1);
            assertThat(store.findBlocking(USER).getPlanCode()).isIn("DYNAMIC_ALPHA", "DYNAMIC_BETA");
        } finally {
            pool.shutdownNow();
        }
    }

    @RepeatedTest(2)
    void concurrentDifferentKeysCreateOneBlockingPurchase() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Boolean> action = () -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    purchases.create(USER, key(), MONTH);
                    return true;
                } catch (SubscriptionRequestException e) {
                    assertThat(e.code()).isEqualTo("PURCHASE_PENDING");
                    return false;
                }
            };
            Future<Boolean> first = pool.submit(action), second = pool.submit(action);
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(count("subscription_purchases")).isEqualTo(1);
            assertThat(count("subscription_outbox")).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rollbackLeavesNoIntentOrCommandAndExpiredNeverIssuedIntentUnlocks() {
        assertThatThrownBy(() -> transactions.execute(() -> {
                    create();
                    throw new IllegalStateException("rollback");
                }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count("subscription_purchases")).isZero();
        assertThat(count("subscription_outbox")).isZero();
        PurchaseResponse purchase = create();
        clock.now = purchase.expiresAt().plusSeconds(1);
        drain();
        assertThat(purchases.detail(USER, purchase.purchaseReference()).status())
                .isEqualTo("PAYMENT_EXPIRED");
        assertThat(purchases.create(USER, key(), MONTH).created()).isTrue();
    }

    @Test
    void checkoutPreparationAndAuthoritativeExpiryKeepUnknownLocked() {
        PurchaseResponse purchase = create();
        drain();
        PaymentTransaction payment = payments.findByPurchase(purchase.purchaseReference());
        assertThat(purchases.detail(USER, purchase.purchaseReference()).status())
                .isEqualTo("PAYMENT_SETUP_PENDING");
        checkout.prepared(payment.getId(), "https://checkout.example.test/session", purchase.expiresAt());
        drain();
        assertThat(purchases.detail(USER, purchase.purchaseReference()).checkoutUrl())
                .isEqualTo("https://checkout.example.test/session");
        clock.now = purchase.expiresAt().plusSeconds(1);
        assertThat(purchases.detail(USER, purchase.purchaseReference()).checkoutUrl())
                .isNull();
        assertThatThrownBy(() -> create())
                .isInstanceOfSatisfying(SubscriptionRequestException.class, e -> assertThat(e.code())
                        .isEqualTo("PURCHASE_PENDING"));
        String id = key();
        paymentEvent(
                id,
                "PAYMENT_EXPIRED",
                purchase.purchaseReference(),
                new PaymentExpiredEvent(
                        id, 1, clock.instant(), payment.getId(), purchase.purchaseReference(), USER, clock.instant()));
        drain();
        assertThat(purchases.detail(USER, purchase.purchaseReference()).status())
                .isEqualTo("PAYMENT_EXPIRED");
        assertThat(purchases.create(USER, key(), MONTH).created()).isTrue();
    }

    @Test
    void conflictingCommandCannotRejectOrUnlockLegitimatePurchase() {
        PurchaseResponse purchase = create();
        drain();
        String id = key();
        var command = new CreateCheckoutCommandDto(
                id, 1, START, purchase.purchaseReference(), USER, 100001, "VND", purchase.expiresAt());
        checkoutConsumer.consume(new MessageEnvelopeDto(
                id,
                "CREATE_CHECKOUT",
                1,
                purchase.purchaseReference(),
                "payment.checkout",
                START,
                mapper.writeValueAsString(command)));
        assertThat(count("payment_transactions")).isEqualTo(1);
        assertThat(count("payment_message_reviews")).isEqualTo(1);
        assertThat(store.findByReference(purchase.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
    }

    @Test
    void httpAuthenticationStrictBodyReplayAndOwnership() {
        String url = "http://localhost:" + port + "/api/v1/subscription/me/purchases";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key());
        assertThatThrownBy(() -> restTemplate.postForEntity(
                        url,
                        new HttpEntity<>("{\"planCode\":\"PREMIUM\",\"billingPeriod\":\"MONTHLY\"}", headers),
                        String.class))
                .isInstanceOfSatisfying(
                        HttpClientErrorException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(401));
        authenticate(headers, USER, UserRole.USER);
        assertThatThrownBy(() -> restTemplate.postForEntity(
                        url,
                        new HttpEntity<>(
                                "{\"planCode\":\"PREMIUM\",\"billingPeriod\":\"MONTHLY\",\"amount\":1}", headers),
                        String.class))
                .isInstanceOfSatisfying(
                        HttpClientErrorException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
        String body = "{\"planCode\":\"PREMIUM\",\"billingPeriod\":\"MONTHLY\",\"expectedVersion\":1}";
        assertThat(restTemplate
                        .postForEntity(url, new HttpEntity<>(body, headers), String.class)
                        .getStatusCode()
                        .value())
                .isEqualTo(201);
        assertThat(restTemplate
                        .postForEntity(url, new HttpEntity<>(body, headers), String.class)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
        var purchase = store.findByIntent(USER, headers.getFirst("Idempotency-Key"));
        authenticate(headers, "dev-cm", UserRole.CONTENT_MANAGER);
        assertThatThrownBy(() -> restTemplate.exchange(
                        url + "/" + purchase.getPurchaseReference(),
                        HttpMethod.GET,
                        new HttpEntity<>(headers),
                        String.class))
                .isInstanceOfSatisfying(
                        HttpClientErrorException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
    }

    @Autowired
    SubscriptionService subscriptions;

    @Autowired
    PaymentOutcomeService outcomes;

    @Autowired
    PaymentResultMessageConsumer consumer;

    @Autowired
    QuotaConsumption consumption;

    @Autowired
    QuotaAvailability availability;

    @Autowired
    QuotaRepository quotaStore;

    @MockitoSpyBean
    SubscriptionMessageRepository receipts;

    String paymentId(PurchaseResponse purchase) {
        return payments.findByPurchase(purchase.purchaseReference()).getId();
    }

    PaymentSucceededEvent success(PurchaseResponse purchase, String id, Instant paid) {
        return new PaymentSucceededEvent(
                id,
                1,
                clock.instant(),
                paymentId(purchase),
                purchase.purchaseReference(),
                USER,
                purchase.amountVnd(),
                "VND",
                paid);
    }

    MessageEnvelopeDto envelope(PaymentSucceededEvent event) {
        return new MessageEnvelopeDto(
                event.eventId(),
                "PAYMENT_SUCCEEDED",
                1,
                event.purchaseReference(),
                "subscription.payment",
                event.occurredAt(),
                mapper.writeValueAsString(event));
    }

    @Test
    void trialConversionCalendarClampRetainsUsageAndLateFactsCannotRegress() {
        subscriptions.activateTrial(USER, key());
        consumption.consume(new UsageCommandDto(USER, "TEST", 1, "TEST", "usage", "r", null));
        PurchaseResponse purchase = create();
        drain();
        clock.now = START.plusSeconds(60);
        Instant paid = clock.instant();
        outcomes.confirmSuccess(paymentId(purchase), purchase.amountVnd(), "VND", paid);
        drain();
        PurchaseResponse active = purchases.detail(USER, purchase.purchaseReference());
        assertThat(active.status()).isEqualTo("ACTIVE");
        assertThat(active.periodEndAt()).isEqualTo(Instant.parse("2027-02-28T03:01:00Z"));
        SubscriptionPeriod trial = mongoTemplate.findAll(SubscriptionPeriod.class).stream()
                .filter(p -> p.getKind() == PeriodKind.TRIAL)
                .findFirst()
                .orElseThrow();
        assertThat(trial.getState()).isEqualTo(PeriodState.SUPERSEDED);
        assertThat(trial.getSupersededAt()).isEqualTo(paid);
        assertThat(mongoTemplate.findById(USER, SubscriptionAccount.class).isTrialUsed())
                .isTrue();
        assertThat(availability.checkAvailability(USER, "TEST").used()).isEqualTo(1);
        assertThat(availability.checkAvailability(USER, "TEST").limit()).isEqualTo(10);
        consumer.consume(envelope(success(purchase, key(), paid)));
        String late = key();
        paymentEvent(
                late,
                "CHECKOUT_READY",
                purchase.purchaseReference(),
                new CheckoutReadyEvent(
                        late,
                        1,
                        clock.instant(),
                        purchase.purchaseReference(),
                        paymentId(purchase),
                        "https://checkout.example.test/late",
                        purchase.expiresAt()));
        outcomes.confirmFailure(paymentId(purchase), "LATE_FAILURE");
        drain();
        assertThat(purchases.detail(USER, purchase.purchaseReference()).status())
                .isEqualTo("ACTIVE");
        assertThat(count("subscription_periods")).isEqualTo(2);
        assertThatThrownBy(() -> create())
                .isInstanceOfSatisfying(SubscriptionRequestException.class, e -> assertThat(e.code())
                        .isEqualTo("PREMIUM_ALREADY_ACTIVE"));
    }

    @RepeatedTest(2)
    void concurrentSuccessFactsCreateOnePeriod() throws Exception {
        PurchaseResponse purchase = create();
        drain();
        MessageEnvelopeDto first = envelope(success(purchase, key(), clock.instant())),
                second = envelope(success(purchase, key(), clock.instant()));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            java.util.function.Function<MessageEnvelopeDto, Callable<Boolean>> action = message -> () -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    consumer.consume(message);
                    return true;
                } catch (DataAccessException | com.mongodb.MongoException contention) {
                    return false;
                }
            };
            Future<Boolean> a = pool.submit(action.apply(first)), b = pool.submit(action.apply(second));
            start.countDown();
            boolean aa = a.get(20, TimeUnit.SECONDS), bb = b.get(20, TimeUnit.SECONDS);
            assertThat(aa || bb).isTrue();
            consumer.consume(first);
            consumer.consume(second);
            assertThat(count("subscription_periods")).isEqualTo(1);
            assertThat(count("subscription_message_receipts")).isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void mismatchedSuccessGoesToReviewWithoutGrantingOrUnlocking() {
        PurchaseResponse purchase = create();
        drain();
        String id = key();
        var invalid = new PaymentSucceededEvent(
                id,
                1,
                clock.instant(),
                paymentId(purchase),
                purchase.purchaseReference(),
                USER,
                100001,
                "VND",
                clock.instant());
        consumer.consume(envelope(invalid));
        assertThat(count("subscription_periods")).isZero();
        assertThat(store.findByReference(purchase.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
        assertThat(purchases.detail(USER, purchase.purchaseReference()).status())
                .isEqualTo("REQUIRES_REVIEW");
        assertThat(count("subscription_message_reviews")).isEqualTo(1);
        outcomes.confirmSuccess(paymentId(purchase), 100001, "VND", clock.instant());
        assertThat(payments.findById(paymentId(purchase)).getStatus()).isEqualTo(PaymentStatus.REVIEW_REQUIRED);
    }

    @Test
    void activationReceiptFailureRollsBackTrialPeriodPurchaseAndEntitlementOutbox() {
        subscriptions.activateTrial(USER, key());
        PurchaseResponse purchase = create();
        drain();
        outcomes.confirmSuccess(paymentId(purchase), purchase.amountVnd(), "VND", clock.instant());
        var delivery = paymentMessages.claim(
                Set.of("subscription.payment"), clock.instant(), clock.instant().plusSeconds(30));
        long outboxBefore = count("subscription_outbox");
        doThrow(new IllegalStateException("receipt failure")).when(receipts).recordReceipt(any(), any());
        assertThatThrownBy(() -> consumer.consume(delivery.envelope())).isInstanceOf(IllegalStateException.class);
        assertThat(count("subscription_periods")).isEqualTo(1);
        assertThat(mongoTemplate.findAll(SubscriptionPeriod.class).getFirst().getState())
                .isEqualTo(PeriodState.ACTIVE);
        assertThat(store.findByReference(purchase.purchaseReference()).getPeriodId())
                .isNull();
        assertThat(count("subscription_outbox")).isEqualTo(outboxBefore);
        reset(receipts);
        consumer.consume(delivery.envelope());
        consumer.consume(delivery.envelope());
        assertThat(count("subscription_periods")).isEqualTo(2);
        assertThat(purchases.detail(USER, purchase.purchaseReference()).status())
                .isEqualTo("ACTIVE");
    }

    @Test
    void annualLeapDayAndDelayedSuccessDoNotExtendExpiredPremium() {
        clock.now = Instant.parse("2028-02-29T03:00:00Z");
        Instant paid = clock.instant();
        PurchaseResponse purchase = purchases
                .create(USER, key(), new CreatePurchaseRequest("PREMIUM", "ANNUAL", 1L))
                .purchase();
        drain();
        outcomes.markUnknown(paymentId(purchase));
        assertThat(store.findByReference(purchase.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
        clock.now = paid.plus(Duration.ofDays(400));
        outcomes.confirmSuccess(paymentId(purchase), purchase.amountVnd(), "VND", paid);
        drain();
        assertThat(purchases.detail(USER, purchase.purchaseReference()).periodEndAt())
                .isEqualTo(Instant.parse("2029-02-28T03:00:00Z"));
        assertThat(mongoTemplate.findAll(SubscriptionPeriod.class).getFirst().getState())
                .isEqualTo(PeriodState.EXPIRED);
        assertThat(subscriptions.summary(USER).tier()).isEqualTo("FREE");
    }

    @Test
    void lateSuccessAfterFailurePreservesNewPurchaseLockForReview() {
        PurchaseResponse first = create();
        drain();
        outcomes.confirmFailure(paymentId(first), "DECLINED");
        drain();
        assertThat(purchases.detail(USER, first.purchaseReference()).status()).isEqualTo("PAYMENT_FAILED");
        PurchaseResponse second = create();
        consumer.consume(envelope(success(first, key(), clock.instant())));
        assertThat(count("subscription_periods")).isZero();
        assertThat(purchases.detail(USER, first.purchaseReference()).status()).isEqualTo("REQUIRES_REVIEW");
        assertThat(store.findByReference(second.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
        assertThat(store.findBlocking(USER).getPurchaseReference()).isEqualTo(second.purchaseReference());
        assertThat(count("subscription_message_reviews")).isEqualTo(1);
    }

    @Autowired
    SubscriptionRefundService subscriptionRefunds;

    @Autowired
    SubscriptionRefundRepository refundRequests;

    @Autowired
    fit.iuh.engolearn.payment.service.RefundService refundOutcomes;

    @Autowired
    fit.iuh.engolearn.payment.repository.RefundTransactionRepository refundStore;

    @Autowired
    fit.iuh.engolearn.payment.infra.event.RefundMessageConsumer refundConsumer;

    static final String ADMIN = "68f8f3a9b9e4a12345678903";

    PurchaseResponse paidPurchase(String billing) {
        PurchaseResponse p = purchases
                .create(USER, key(), new CreatePurchaseRequest("PREMIUM", billing, 1L))
                .purchase();
        drain();
        outcomes.confirmSuccess(paymentId(p), p.amountVnd(), "VND", clock.instant());
        drain();
        return purchases.detail(USER, p.purchaseReference());
    }

    fit.iuh.engolearn.payment.model.RefundTransaction refundTransaction(RefundResponse request) {
        return refundStore.findByReference(request.refundReference());
    }

    MessageEnvelopeDto refundEnvelope(String type, Object event, String id, String reference) {
        return new MessageEnvelopeDto(
                id, type, 1, reference, "subscription.payment", clock.instant(), mapper.writeValueAsString(event));
    }

    @Test
    void refundSuccessIsAtomicRetainsUsageAndDoesNotRestoreTrial() {
        subscriptions.activateTrial(USER, key());
        consumption.consume(new UsageCommandDto(USER, "TEST", 1, "TEST", "usage", "refund-r", null));
        PurchaseResponse p = paidPurchase("MONTHLY");
        var paidPeriod = mongoTemplate.findById(p.periodId(), SubscriptionPeriod.class);
        String assessmentGrant = AssessmentAccess.sourceKey(
                "PREMIUM", paidPeriod.getSnapshot().getPolicySnapshotId(), paidPeriod.getPeriodStartAt());
        String otherGrant = AssessmentAccess.sourceKey(
                "PREMIUM",
                paidPeriod.getSnapshot().getPolicySnapshotId(),
                paidPeriod.getPeriodStartAt().minusSeconds(86400));
        long outbox = count("subscription_outbox");
        assertThatThrownBy(() -> transactions.execute(() -> {
                    subscriptionRefunds.request(ADMIN, p.purchaseReference(), key(), "Rollback");
                    throw new IllegalStateException("rollback");
                }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count("subscription_refund_requests")).isZero();
        assertThat(count("subscription_outbox")).isEqualTo(outbox);
        var request = subscriptionRefunds
                .request(ADMIN, p.purchaseReference(), key(), "Requested by learner")
                .refund();
        drain();
        assertThat(subscriptions.summary(USER).tier()).isEqualTo("PREMIUM");
        assertThat(assessment.revoked(USER, assessmentGrant)).isFalse();
        var refund = refundTransaction(request);
        assertThat(refund.getAmountVnd()).isEqualTo(p.amountVnd());
        assertThat(refund.getRequestedBy()).isEqualTo(ADMIN);
        assertThat(refundOutcomes.startProcessing(refund.getId())).isTrue();
        assertThat(refundOutcomes.startProcessing(refund.getId())).isFalse();
        refundOutcomes.markUnknown(refund.getId());
        assertThat(refundOutcomes.startProcessing(refund.getId())).isFalse();
        assertThatThrownBy(() -> subscriptionRefunds.request(ADMIN, p.purchaseReference(), key(), "Again"))
                .isInstanceOfSatisfying(SubscriptionRequestException.class, e -> assertThat(e.code())
                        .isEqualTo("REFUND_PENDING"));
        refundOutcomes.confirmSuccess(refund.getId(), 1, "VND", clock.instant());
        assertThat(refundStore.findById(refund.getId()).getStatus())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.RefundStatus.UNKNOWN);
        doThrow(new IllegalStateException("outbox failure"))
                .when(paymentMessages)
                .append(any());
        assertThatThrownBy(() -> refundOutcomes.confirmSuccess(refund.getId(), p.amountVnd(), "VND", clock.instant()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(refundStore.findById(refund.getId()).getStatus())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.RefundStatus.UNKNOWN);
        reset(paymentMessages);
        refundOutcomes.confirmSuccess(refund.getId(), p.amountVnd(), "VND", clock.instant());
        var delivery = paymentMessages.claim(
                Set.of("subscription.payment"), clock.instant(), clock.instant().plusSeconds(30));
        doThrow(new IllegalStateException("receipt failure")).when(receipts).recordReceipt(any(), any());
        assertThat(assessment.revoked(USER, assessmentGrant)).isFalse();
        long before = count("subscription_outbox");
        assertThatThrownBy(() -> consumer.consume(delivery.envelope())).isInstanceOf(IllegalStateException.class);
        assertThat(store.findByReference(p.purchaseReference()).getStatus()).isEqualTo(PurchaseStatus.REFUND_PENDING);
        assertThat(mongoTemplate
                        .findById(p.periodId(), SubscriptionPeriod.class)
                        .getState())
                .isEqualTo(PeriodState.ACTIVE);
        assertThat(count("subscription_outbox")).isEqualTo(before);
        reset(receipts);
        consumer.consume(delivery.envelope());
        consumer.consume(delivery.envelope());
        drain();
        assertThat(assessment.revoked(USER, assessmentGrant)).isTrue();
        assertThat(assessment.revoked(USER, otherGrant)).isFalse();
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("REFUNDED");
        assertThat(mongoTemplate
                        .findById(p.periodId(), SubscriptionPeriod.class)
                        .getState())
                .isEqualTo(PeriodState.REFUNDED);
        assertThat(subscriptions.summary(USER).tier()).isEqualTo("FREE");
        assertThat(availability.checkAvailability(USER, "TEST").used()).isEqualTo(1);
        assertThat(availability.checkAvailability(USER, "TEST").limit()).isEqualTo(2);
        assertThat(mongoTemplate.findById(USER, SubscriptionAccount.class).isTrialUsed())
                .isTrue();
        assertThat(mongoTemplate.findAll(SubscriptionPeriod.class))
                .filteredOn(x -> x.getKind() == PeriodKind.TRIAL)
                .extracting(SubscriptionPeriod::getState)
                .containsExactly(PeriodState.SUPERSEDED);
        refundOutcomes.confirmFailure(refund.getId(), "LATE", clock.instant());
        consumer.consume(envelope(success(p, key(), p.paidAt())));
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("REFUNDED");
        assertThat(count("payment_refunds")).isEqualTo(1);
    }

    @Test
    void refundFailureRetryOldFactsAndNaturalExpiryPreserveRights() {
        PurchaseResponse p = paidPurchase("MONTHLY");
        String firstKey = key();
        var first = subscriptionRefunds
                .request(ADMIN, p.purchaseReference(), firstKey, "First")
                .refund();
        drain();
        String firstId = refundTransaction(first).getId();
        refundOutcomes.confirmFailure(firstId, "DECLINED", clock.instant());
        drain();
        assertThat(subscriptions.summary(USER).tier()).isEqualTo("PREMIUM");
        assertThat(subscriptionRefunds
                        .request(ADMIN, p.purchaseReference(), firstKey, "First")
                        .refund()
                        .status())
                .isEqualTo("FAILED");
        var second = subscriptionRefunds
                .request(ADMIN, p.purchaseReference(), key(), "Retry")
                .refund();
        drain();
        String old = key();
        var oldFailure = new PaymentRefundFailedEvent(
                old,
                1,
                clock.instant(),
                first.refundReference(),
                firstId,
                p.paymentId(),
                p.purchaseReference(),
                USER,
                "DECLINED",
                clock.instant());
        consumer.consume(refundEnvelope("PAYMENT_REFUND_FAILED", oldFailure, old, p.purchaseReference()));
        String conflict = key();
        var oldSuccess = new PaymentRefundSucceededEvent(
                conflict,
                1,
                clock.instant(),
                first.refundReference(),
                firstId,
                p.paymentId(),
                p.purchaseReference(),
                USER,
                clock.instant());
        consumer.consume(refundEnvelope("PAYMENT_REFUND_SUCCEEDED", oldSuccess, conflict, p.purchaseReference()));
        assertThat(purchases.detail(USER, p.purchaseReference()).refundReference())
                .isEqualTo(second.refundReference());
        assertThat(purchases.detail(USER, p.purchaseReference()).refundStatus()).isEqualTo("REQUESTED");
        refundOutcomes.confirmSuccess(firstId, p.amountVnd(), "VND", clock.instant());
        assertThat(refundOutcomes.startProcessing(refundTransaction(second).getId()))
                .isFalse();
        assertThat(refundStore.findById(refundTransaction(second).getId()).getStatus())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.RefundStatus.UNKNOWN);
        clock.now = p.periodEndAt().plusSeconds(1);
        SubscriptionPeriod period = mongoTemplate.findById(p.periodId(), SubscriptionPeriod.class);
        period.setState(PeriodState.EXPIRED);
        mongoTemplate.save(period);
        assertThatThrownBy(() -> create())
                .isInstanceOfSatisfying(SubscriptionRequestException.class, e -> assertThat(e.code())
                        .isEqualTo("REFUND_PENDING"));
        refundOutcomes.confirmFailure(refundTransaction(second).getId(), "CLOSED", clock.instant());
        drain();
        assertThat(mongoTemplate
                        .findById(p.periodId(), SubscriptionPeriod.class)
                        .getState())
                .isEqualTo(PeriodState.EXPIRED);
        assertThat(subscriptions.summary(USER).tier()).isEqualTo("FREE");
        assertThat(subscriptionRefunds
                        .request(ADMIN, p.purchaseReference(), firstKey, "First")
                        .refund()
                        .status())
                .isEqualTo("FAILED");
        assertThat(count("payment_refunds")).isEqualTo(2);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"MONTHLY", "ANNUAL"})
    void refundWindowUsesPinnedPaidAtAndExcludesDeadline(String billing) {
        PurchaseResponse p = paidPurchase(billing);
        String id = key();
        Instant end = START.plus(Duration.ofDays(billing.equals("MONTHLY") ? 7 : 30));
        assertThat(store.findByReference(p.purchaseReference()).getRefundEligibleUntil())
                .isEqualTo(end);
        clock.now = end.minusMillis(1);
        var accepted = subscriptionRefunds.request(ADMIN, p.purchaseReference(), id, "At boundary");
        drain();
        refundOutcomes.confirmFailure(refundTransaction(accepted.refund()).getId(), "DECLINED", clock.instant());
        drain();
        clock.now = end;
        assertThatThrownBy(() -> subscriptionRefunds.request(ADMIN, p.purchaseReference(), key(), "Expired"))
                .isInstanceOfSatisfying(SubscriptionRequestException.class, e -> assertThat(e.code())
                        .isEqualTo("REFUND_INELIGIBLE"));
        assertThat(subscriptionRefunds
                        .request(ADMIN, p.purchaseReference(), id, "At boundary")
                        .created())
                .isFalse();
    }

    @RepeatedTest(2)
    void refundConcurrentRequestsAndOutcomesProduceOneAttemptAndFact() throws Exception {
        PurchaseResponse p = paidPurchase("MONTHLY");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Boolean> action = () -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    return subscriptionRefunds
                            .request(ADMIN, p.purchaseReference(), key(), "Concurrent")
                            .created();
                } catch (SubscriptionRequestException e) {
                    assertThat(e.code()).isEqualTo("REFUND_PENDING");
                    return false;
                }
            };
            Future<Boolean> a = pool.submit(action), b = pool.submit(action);
            start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            drain();
            assertThat(count("subscription_refund_requests")).isEqualTo(1);
            assertThat(count("payment_refunds")).isEqualTo(1);
            var request = refundRequests.findPending(USER);
            var refund = refundStore.findByReference(request.getRefundReference());
            CountDownLatch finish = new CountDownLatch(1);
            Callable<Boolean> outcome = () -> {
                finish.await(10, TimeUnit.SECONDS);
                try {
                    refundOutcomes.confirmSuccess(refund.getId(), p.amountVnd(), "VND", clock.instant());
                    return true;
                } catch (DataAccessException | com.mongodb.MongoException contention) {
                    return false;
                }
            };
            Future<Boolean> x = pool.submit(outcome), y = pool.submit(outcome);
            finish.countDown();
            boolean xx = x.get(20, TimeUnit.SECONDS), yy = y.get(20, TimeUnit.SECONDS);
            assertThat(xx || yy).isTrue();
            refundOutcomes.confirmSuccess(refund.getId(), p.amountVnd(), "VND", clock.instant());
            drain();
            assertThat(mongoTemplate
                            .getCollection("payment_outbox")
                            .countDocuments(new org.bson.Document("message_type", "PAYMENT_REFUND_SUCCEEDED")))
                    .isEqualTo(1);
            assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("REFUNDED");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void refundCommandReplayConflictAndSecondFullRefundAreGuarded() {
        PurchaseResponse p = paidPurchase("MONTHLY");
        var request = subscriptionRefunds
                .request(ADMIN, p.purchaseReference(), key(), "Reason")
                .refund();
        drain();
        var refund = refundTransaction(request);
        for (String reason : List.of("Reason", "Changed")) {
            String id = key();
            var command = new fit.iuh.engolearn.payment.contract.dto.FullRefundCommandDto(
                    id,
                    1,
                    clock.instant(),
                    request.refundReference(),
                    p.paymentId(),
                    p.purchaseReference(),
                    USER,
                    ADMIN,
                    reason);
            refundConsumer.consume(new MessageEnvelopeDto(
                    id,
                    "FULL_REFUND",
                    1,
                    p.purchaseReference(),
                    "payment.refund",
                    clock.instant(),
                    mapper.writeValueAsString(command)));
        }
        assertThat(count("payment_refunds")).isEqualTo(1);
        assertThat(count("payment_message_reviews")).isEqualTo(1);
        refundOutcomes.confirmSuccess(refund.getId(), p.amountVnd(), "VND", clock.instant());
        drain();
        String id = key(), ref = key();
        var second = new fit.iuh.engolearn.payment.contract.dto.FullRefundCommandDto(
                id, 1, clock.instant(), ref, p.paymentId(), p.purchaseReference(), USER, ADMIN, "Second full refund");
        refundConsumer.consume(new MessageEnvelopeDto(
                id,
                "FULL_REFUND",
                1,
                p.purchaseReference(),
                "payment.refund",
                clock.instant(),
                mapper.writeValueAsString(second)));
        assertThat(refundStore.findByReference(ref).getStatus())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.RefundStatus.FAILED);
        assertThat(refundStore.findByReference(ref).getFailureCode()).isEqualTo("REFUND_ALREADY_PENDING_OR_SUCCEEDED");
        assertThat(mongoTemplate
                        .getCollection("payment_refunds")
                        .countDocuments(new org.bson.Document("status", "SUCCEEDED")))
                .isEqualTo(1);
        PaymentTransaction unpaid = payments.insert(PaymentTransaction.builder()
                .id(key())
                .purchaseReference(key())
                .userId(USER)
                .amountVnd(100000)
                .currency("VND")
                .status(PaymentStatus.FAILED)
                .expiresAt(clock.instant())
                .build());
        String rejectedRef = key(), rejectedId = key();
        var invalid = new fit.iuh.engolearn.payment.contract.dto.FullRefundCommandDto(
                rejectedId,
                1,
                clock.instant(),
                rejectedRef,
                unpaid.getId(),
                unpaid.getPurchaseReference(),
                USER,
                ADMIN,
                "Unpaid");
        refundConsumer.consume(new MessageEnvelopeDto(
                rejectedId,
                "FULL_REFUND",
                1,
                unpaid.getPurchaseReference(),
                "payment.refund",
                clock.instant(),
                mapper.writeValueAsString(invalid)));
        assertThat(refundStore.findByReference(rejectedRef).getFailureCode()).isEqualTo("PAYMENT_NOT_SUCCEEDED");
    }

    @Test
    void refundHttpRequiresAdminStrictBodyAndReplaysStableRequest() {
        PurchaseResponse p = paidPurchase("MONTHLY");
        String url = "http://localhost:" + port + "/api/v1/subscription/admin/purchases/" + p.purchaseReference()
                + "/refund";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key());
        String body = "{\"reason\":\"Requested by learner\"}";
        assertThatThrownBy(() -> restTemplate.postForEntity(url, new HttpEntity<>(body, headers), String.class))
                .isInstanceOfSatisfying(
                        HttpClientErrorException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(401));
        for (String user : List.of("dev-user", "dev-cm")) {
            authenticate(
                    headers,
                    user.equals("dev-user") ? USER : "dev-cm",
                    user.equals("dev-user") ? UserRole.USER : UserRole.CONTENT_MANAGER);
            assertThatThrownBy(() -> restTemplate.postForEntity(url, new HttpEntity<>(body, headers), String.class))
                    .isInstanceOfSatisfying(
                            HttpClientErrorException.class,
                            e -> assertThat(e.getStatusCode().value()).isEqualTo(403));
        }
        authenticate(headers, "dev-admin", UserRole.ADMIN);
        for (String invalid : List.of(
                "{\"reason\":\"\"}", "{\"reason\":\"x\",\"amountVnd\":1}", "{\"reason\":\"x\",\"userId\":\"other\"}"))
            assertThatThrownBy(() -> restTemplate.postForEntity(url, new HttpEntity<>(invalid, headers), String.class))
                    .isInstanceOfSatisfying(
                            HttpClientErrorException.class,
                            e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
        var accepted = restTemplate.postForEntity(url, new HttpEntity<>(body, headers), String.class);
        assertThat(accepted.getStatusCode().value()).isEqualTo(202);
        assertThat(accepted.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(restTemplate
                        .postForEntity(url, new HttpEntity<>(body, headers), String.class)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
        assertThatThrownBy(() -> restTemplate.postForEntity(
                        url, new HttpEntity<>("{\"reason\":\"Changed\"}", headers), String.class))
                .isInstanceOfSatisfying(
                        HttpClientErrorException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThat(count("subscription_refund_requests")).isEqualTo(1);
    }

    @Autowired
    fit.iuh.engolearn.payment.config.VnpaySettings vnSettings;

    @Autowired
    fit.iuh.engolearn.payment.service.VnpayService vnpay;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    fit.iuh.engolearn.payment.service.VnpayGateway vnGateway;

    @AfterEach
    void disableVnpay() {
        vnSettings.setEnabled(false);
    }

    void vnEnable() {
        vnSettings.setTmnCode("TEST0001");
        vnSettings.setHashSecret("isolated-test-secret");
        vnSettings.setServerIp("127.0.0.1");
        vnSettings.setReturnUrl("https://merchant.example.test/api/payment/vnpay/return");
        vnSettings.setWorkerEnabled(false);
        vnSettings.setEnabled(true);
        vnSettings.validate();
    }

    PurchaseResponse vnCreate() {
        vnEnable();
        PurchaseResponse p = purchases.create(USER, key(), MONTH, "127.0.0.1").purchase();
        drain();
        vnpay.process();
        drain();
        return purchases.detail(USER, p.purchaseReference());
    }

    Map<String, String> vnFields(PurchaseResponse p) {
        PaymentTransaction payment = payments.findById(p.paymentId());
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("vnp_TmnCode", "TEST0001");
        fields.put("vnp_TxnRef", payment.getProviderReference());
        fields.put("vnp_Amount", fit.iuh.engolearn.payment.utils.VnpayProtocol.amount(p.amountVnd()));
        fields.put("vnp_ResponseCode", "00");
        fields.put("vnp_TransactionStatus", "00");
        fields.put("vnp_TransactionNo", "100001");
        fields.put("vnp_PayDate", fit.iuh.engolearn.payment.utils.VnpayProtocol.date(clock.instant()));
        fields.put("vnp_OrderInfo", "Premium");
        return fields;
    }

    Map<String, List<String>> vnSigned(Map<String, String> fields) {
        fields.put(
                "vnp_SecureHash",
                fit.iuh.engolearn.payment.utils.VnpayProtocol.hash(
                        vnSettings.getHashSecret(), fit.iuh.engolearn.payment.utils.VnpayProtocol.query(fields)));
        Map<String, List<String>> result = new LinkedHashMap<>();
        fields.forEach((name, value) -> result.put(name, List.of(value)));
        return result;
    }

    String vnUrl(String path, Map<String, String> fields) {
        vnSigned(fields);
        return "http://localhost:" + port + path + "?" + fit.iuh.engolearn.payment.utils.VnpayProtocol.query(fields)
                + "&vnp_SecureHash=" + fields.get("vnp_SecureHash");
    }

    Map<String, String> vnApi(PurchaseResponse p, boolean refund, String type, String status, Instant at) {
        Map<String, String> fields = vnFields(p);
        fields.remove("vnp_SecureHash");
        fields.put("vnp_ResponseId", "response1");
        fields.put("vnp_Command", refund ? "refund" : "querydr");
        fields.put("vnp_Message", "Result");
        fields.put("vnp_BankCode", "NCB");
        fields.put("vnp_TransactionType", type);
        fields.put("vnp_TransactionStatus", status);
        fields.put("vnp_TransactionNo", type.equals("02") ? "900001" : "100001");
        fields.put("vnp_PayDate", fit.iuh.engolearn.payment.utils.VnpayProtocol.date(at));
        String data = fit.iuh.engolearn.payment.utils.VnpayProtocol.pipe(
                fields,
                "ResponseId",
                "Command",
                "ResponseCode",
                "Message",
                "TmnCode",
                "TxnRef",
                "Amount",
                "BankCode",
                "PayDate",
                "TransactionNo",
                "TransactionType",
                "TransactionStatus",
                "OrderInfo");
        if (!refund) data += "||";
        fields.put(
                "vnp_SecureHash", fit.iuh.engolearn.payment.utils.VnpayProtocol.hash(vnSettings.getHashSecret(), data));
        return fields;
    }

    @Test
    void vnpayCheckoutRawIpnRejectsTamperingAndAtomicallyActivatesAtSecondPrecision() {
        clock.now = START.plusMillis(321);
        PurchaseResponse p = vnCreate();
        assertThat(p.checkoutUrl()).startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?");
        assertThat(p.checkoutUrl()).contains("vnp_Amount=10000000", "vnp_IpAddr=127.0.0.1", "vnp_ReturnUrl=");
        Map<String, String> fields = vnFields(p);
        var signed = vnSigned(fields);
        Map<String, List<String>> tampered = new LinkedHashMap<>(signed);
        tampered.put("vnp_Amount", List.of("1"));
        assertThat(vnpay.ipn(tampered).code()).isEqualTo("97");
        fields = vnFields(p);
        var returned = restTemplate.getForEntity(vnUrl("/api/payment/vnpay/return", fields), String.class);
        assertThat(mapper.readTree(returned.getBody()).path("validSignature").asBoolean())
                .isTrue();
        assertThat(payments.findById(p.paymentId()).getStatus()).isEqualTo(PaymentStatus.PENDING);
        doThrow(new IllegalStateException("outbox unavailable"))
                .when(paymentMessages)
                .append(any());
        assertThat(vnpay.ipn(vnSigned(fields)).code()).isEqualTo("99");
        assertThat(payments.findById(p.paymentId()).getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payments.findById(p.paymentId()).getProviderTransactionNo()).isNull();
        reset(paymentMessages);
        var accepted = restTemplate.getForEntity(vnUrl("/api/payment/vnpay/ipn", fields), String.class);
        var json = mapper.readTree(accepted.getBody());
        assertThat(json.size()).isEqualTo(2);
        assertThat(json.path("RspCode").asString()).isEqualTo("00");
        assertThat(json.has("data")).isFalse();
        assertThat(accepted.getHeaders().getCacheControl()).isEqualTo("no-store");
        drain();
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("ACTIVE");
        assertThat(purchases.detail(USER, p.purchaseReference()).paidAt()).isEqualTo(START);
        assertThat(vnpay.ipn(vnSigned(fields)).code()).isEqualTo("02");
        fields.put("vnp_Amount", "100");
        assertThat(vnpay.ipn(vnSigned(fields)).code()).isEqualTo("04");
        assertThat(payments.findById(p.paymentId()).getReviewReason()).isEqualTo("VNPAY_AMOUNT_MISMATCH");
        fields.put("vnp_Amount", "10000000");
        Map<String, List<String>> duplicates = new LinkedHashMap<>(vnSigned(fields));
        duplicates.put("vnp_Amount", List.of("10000000", "100"));
        assertThat(vnpay.ipn(duplicates).code()).isEqualTo("99");
        assertThat(count("subscription_periods")).isEqualTo(1);
        verifyNoInteractions(vnGateway);
    }

    @Test
    void vnpayTimeoutReconcilesSignedPaymentWithoutExpiringOrExtending() {
        PurchaseResponse p = vnCreate();
        clock.now = p.expiresAt().plusSeconds(1);
        when(vnGateway.post(anyMap()))
                .thenThrow(new fit.iuh.engolearn.payment.exception.VnpayTransportException(
                        fit.iuh.engolearn.payment.model.enums.ProviderTransportFailure.TIMEOUT,
                        null,
                        "HttpTimeoutException"));
        vnpay.process();
        assertThat(payments.findById(p.paymentId()).getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
        assertThat(payments.findById(p.paymentId()).getProviderLastCheck().getResult())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.ProviderCheckResult.TRANSPORT_ERROR);
        assertThat(payments.findById(p.paymentId()).getProviderLastCheck().getTransportFailure())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.ProviderTransportFailure.TIMEOUT);
        assertThat(payments.findById(p.paymentId()).getProviderLastCheck().getCauseType())
                .isEqualTo("HttpTimeoutException");
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
        clock.now = clock.instant().plus(Duration.ofMinutes(6));
        doReturn(vnApi(p, false, "01", "00", START.plusSeconds(60)))
                .when(vnGateway)
                .post(anyMap());
        vnpay.process();
        drain();
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("ACTIVE");
        assertThat(purchases.detail(USER, p.purchaseReference()).paidAt()).isEqualTo(START.plusSeconds(60));
        var args = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(vnGateway, times(2)).post(args.capture());
        assertThat(args.getValue().get("vnp_TransactionDate")).isEqualTo("20270131100000");
    }

    @Test
    void vnpayRefundProcessingWaitsForSignedFullRefundAndNeverResubmits() {
        PurchaseResponse p = vnCreate();
        assertThat(vnpay.ipn(vnSigned(vnFields(p))).code()).isEqualTo("00");
        drain();
        var request = subscriptionRefunds
                .request(ADMIN, p.purchaseReference(), key(), "Full refund")
                .refund();
        drain();
        doReturn(vnApi(p, true, "02", "05", clock.instant())).when(vnGateway).post(anyMap());
        vnpay.process();
        drain();
        assertThat(refundTransaction(request).getStatus())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.RefundStatus.UNKNOWN);
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("REFUND_PENDING");
        assertThat(subscriptions.summary(USER).tier()).isEqualTo("PREMIUM");
        vnpay.process();
        verify(vnGateway, times(1)).post(anyMap());
        clock.now = clock.instant().plus(Duration.ofMinutes(6));
        doReturn(vnApi(p, false, "02", "00", clock.instant())).when(vnGateway).post(anyMap());
        vnpay.process();
        drain();
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("REFUNDED");
        var args = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(vnGateway, times(2)).post(args.capture());
        assertThat(args.getAllValues().getFirst().get("vnp_Command")).isEqualTo("refund");
        assertThat(args.getAllValues().getFirst().get("vnp_RequestId").toString())
                .matches("[a-f0-9]{32}");
        assertThat(args.getAllValues().getLast().get("vnp_Command")).isEqualTo("querydr");
        assertThat(args.getAllValues().getLast().get("vnp_TransactionNo")).isEqualTo("900001");
    }

    @Test
    void vnpayRefundTimeoutOrOriginalPaymentQueryCannotConfirmRefund() {
        PurchaseResponse p = vnCreate();
        vnpay.ipn(vnSigned(vnFields(p)));
        drain();
        var request = subscriptionRefunds
                .request(ADMIN, p.purchaseReference(), key(), "Full refund")
                .refund();
        drain();
        when(vnGateway.post(anyMap())).thenThrow(new IllegalStateException("timeout"));
        vnpay.process();
        clock.now = clock.instant().plus(Duration.ofMinutes(6));
        doReturn(vnApi(p, false, "01", "00", clock.instant())).when(vnGateway).post(anyMap());
        vnpay.process();
        drain();
        assertThat(refundTransaction(request).getStatus())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.RefundStatus.UNKNOWN);
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("REFUND_PENDING");
        var args = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(vnGateway, times(2)).post(args.capture());
        assertThat(args.getAllValues()).extracting(x -> x.get("vnp_Command")).containsExactly("refund", "querydr");
        clock.now = clock.instant().plus(Duration.ofMinutes(6));
        doReturn(vnApi(p, false, "02", "00", clock.instant())).when(vnGateway).post(anyMap());
        vnpay.process();
        drain();
        assertThat(refundTransaction(request).getStatus())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.RefundStatus.UNKNOWN);
        assertThat(refundTransaction(request).getReviewReason()).isEqualTo("VNPAY_REFUND_ID_REQUIRES_RECONCILIATION");
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("REFUND_PENDING");
    }

    @RepeatedTest(2)
    void vnpayConcurrentWorkersPrepareAndSubmitRefundOnce() throws Exception {
        vnEnable();
        PurchaseResponse p = purchases.create(USER, key(), MONTH, "127.0.0.1").purchase();
        drain();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Callable<Boolean> prepare = () -> {
                start.await(10, TimeUnit.SECONDS);
                vnpay.process();
                return true;
            };
            Future<Boolean> a = pool.submit(prepare), b = pool.submit(prepare);
            start.countDown();
            a.get(20, TimeUnit.SECONDS);
            b.get(20, TimeUnit.SECONDS);
            drain();
            assertThat(mongoTemplate
                            .getCollection("payment_outbox")
                            .countDocuments(new org.bson.Document("message_type", "CHECKOUT_READY")))
                    .isEqualTo(1);
            PurchaseResponse ready = purchases.detail(USER, p.purchaseReference());
            vnpay.ipn(vnSigned(vnFields(ready)));
            drain();
            var request = subscriptionRefunds
                    .request(ADMIN, p.purchaseReference(), key(), "Concurrent refund")
                    .refund();
            drain();
            doAnswer(call -> {
                        Thread.sleep(80);
                        return vnApi(ready, true, "02", "05", clock.instant());
                    })
                    .when(vnGateway)
                    .post(anyMap());
            CountDownLatch refundStart = new CountDownLatch(1);
            Callable<Boolean> execute = () -> {
                refundStart.await(10, TimeUnit.SECONDS);
                vnpay.process();
                return true;
            };
            Future<Boolean> x = pool.submit(execute), y = pool.submit(execute);
            refundStart.countDown();
            x.get(20, TimeUnit.SECONDS);
            y.get(20, TimeUnit.SECONDS);
            verify(vnGateway, times(1)).post(anyMap());
            assertThat(refundTransaction(request).getStatus())
                    .isEqualTo(fit.iuh.engolearn.payment.model.enums.RefundStatus.UNKNOWN);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void vnpayVerifiedFailureStatusCompletesEvenUnlistedResponseCode() {
        PurchaseResponse p = vnCreate();
        var fields = vnFields(p);
        fields.put("vnp_ResponseCode", "15");
        fields.put("vnp_TransactionStatus", "02");
        fields.put("vnp_TransactionNo", "0");
        assertThat(vnpay.returned(vnSigned(fields)).validSignature()).isTrue();
        assertThat(payments.findById(p.paymentId()).getStatus()).isEqualTo(PaymentStatus.PENDING);
        Map<String, List<String>> tampered = new LinkedHashMap<>(vnSigned(fields));
        tampered.put("vnp_SecureHash", List.of("00".repeat(64)));
        assertThat(vnpay.ipn(tampered).code()).isEqualTo("97");
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
        assertThat(vnpay.ipn(vnSigned(fields)).code()).isEqualTo("00");
        drain();
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("PAYMENT_FAILED");
        assertThat(purchases.detail(USER, p.purchaseReference()).failureCode()).isEqualTo("VNPAY_15");
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isFalse();
        var check = payments.findById(p.paymentId()).getProviderLastCheck();
        assertThat(check.getSource()).isEqualTo(fit.iuh.engolearn.payment.model.enums.ProviderCheckSource.IPN);
        assertThat(check.getResult())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.ProviderCheckResult.CONFIRMED_FAILURE);
        assertThat(check.getResponseCode()).isEqualTo("15");
        assertThat(check.isSignatureVerified()).isTrue();
        assertThat(vnpay.ipn(vnSigned(fields)).code()).isEqualTo("02");
        assertThat(mongoTemplate
                        .getCollection("payment_outbox")
                        .countDocuments(new org.bson.Document("message_type", "PAYMENT_FAILED")))
                .isEqualTo(1);
        assertThat(purchases.create(USER, key(), MONTH).created()).isTrue();
        assertThat(count("subscription_periods")).isZero();
    }

    @Test
    void vnpayQueryErrorsAreObservableAndNeverUnlockUnverifiedPayment() {
        PurchaseResponse p = vnCreate();
        clock.now = clock.instant().plus(Duration.ofMinutes(6));
        doReturn(Map.of(
                        "vnp_ResponseCode",
                        "99",
                        "vnp_Message",
                        "Unexpected error\n" + vnSettings.getHashSecret() + "x".repeat(300)))
                .when(vnGateway)
                .post(anyMap());
        vnpay.process();
        drain();
        var first = payments.findById(p.paymentId()).getProviderLastCheck();
        assertThat(first.getResult()).isEqualTo(fit.iuh.engolearn.payment.model.enums.ProviderCheckResult.API_ERROR);
        assertThat(first.getResponseCode()).isEqualTo("99");
        assertThat(first.isSignatureVerified()).isFalse();
        assertThat(first.getSource()).isEqualTo(fit.iuh.engolearn.payment.model.enums.ProviderCheckSource.QUERYDR);
        assertThat(first.getMessage()).hasSizeLessThanOrEqualTo(200).doesNotContain(vnSettings.getHashSecret(), "\n");
        assertThat(first.getRequestId()).matches("[a-f0-9]{32}");
        assertThat(first.getCheckedAt()).isEqualTo(clock.instant());
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
        clock.now = clock.instant().plus(Duration.ofMinutes(6));
        var invalid = vnApi(p, false, "01", "02", clock.instant());
        invalid.put("vnp_SecureHash", "00".repeat(64));
        doReturn(invalid).when(vnGateway).post(anyMap());
        vnpay.process();
        drain();
        assertThat(payments.findById(p.paymentId()).getProviderLastCheck().getResult())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.ProviderCheckResult.INVALID_SIGNATURE);
        assertThat(payments.findById(p.paymentId()).getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("PAYMENT_PENDING");
        clock.now = clock.instant().plus(Duration.ofMinutes(6));
        doReturn(vnApi(p, false, "01", "02", clock.instant())).when(vnGateway).post(anyMap());
        vnpay.process();
        drain();
        var confirmed = payments.findById(p.paymentId());
        assertThat(confirmed.getProviderCheckCount()).isEqualTo(3);
        assertThat(confirmed.getProviderLastCheck().getResult())
                .isEqualTo(fit.iuh.engolearn.payment.model.enums.ProviderCheckResult.CONFIRMED_FAILURE);
        assertThat(confirmed.getProviderLastCheck().isSignatureVerified()).isTrue();
        assertThat(purchases.detail(USER, p.purchaseReference()).status()).isEqualTo("PAYMENT_FAILED");
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isFalse();
        var args = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(vnGateway, times(3)).post(args.capture());
        assertThat(args.getAllValues()).allSatisfy(request -> {
            assertThat(request.get("vnp_TransactionDate")).isEqualTo("20270131100000");
            assertThat(request.containsKey("vnp_Amount")).isFalse();
            assertThat(request.containsKey("vnp_TransactionNo")).isFalse();
        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"01", "04", "07"})
    void vnpayUnresolvedStatusesDoNotBecomeFailureFromResponseCodeAlone(String status) {
        PurchaseResponse p = vnCreate();
        var fields = vnFields(p);
        fields.put("vnp_ResponseCode", "15");
        fields.put("vnp_TransactionStatus", status);
        fields.put("vnp_TransactionNo", "0");
        assertThat(vnpay.ipn(vnSigned(fields)).code()).isEqualTo("99");
        drain();
        assertThat(payments.findById(p.paymentId()).getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
        assertThat(store.findByReference(p.purchaseReference()).isBlocksNewPurchase())
                .isTrue();
        assertThat(count("subscription_periods")).isZero();
    }
}

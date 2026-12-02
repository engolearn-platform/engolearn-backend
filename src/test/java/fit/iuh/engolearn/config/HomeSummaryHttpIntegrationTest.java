package fit.iuh.engolearn.config;

import static org.assertj.core.api.Assertions.*;

import fit.iuh.engolearn.grammar.model.*;
import fit.iuh.engolearn.grammar.model.enums.*;
import fit.iuh.engolearn.grammar.model.vo.GrammarLessonContentVo;
import fit.iuh.engolearn.shared.enums.CefrLevel;
import fit.iuh.engolearn.shared.enums.UserRole;
import fit.iuh.engolearn.shared.security.impl.JwtTokenService;
import fit.iuh.engolearn.speaking.model.SpeakingSession;
import fit.iuh.engolearn.speaking.model.enums.*;
import fit.iuh.engolearn.speaking.model.vo.SpeakingSnapshotVo;
import fit.iuh.engolearn.user.model.*;
import java.net.URI;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.ObjectMapper;

@EnabledIfDockerAvailable
@TestPropertySource(
        properties = {
            "engolearn.speaking.recovery.enabled=false",
            "engolearn.security.jwt.secret=home-summary-http-integration-test-secret-32-bytes"
        })
class HomeSummaryHttpIntegrationTest extends AbstractMongoIntegrationTest {
    private static final String OWNER = "68f8f3a9b9e4a12345678901";
    private static final String SESSION = "home-summary-session";
    private static final List<String> ENDPOINTS = List.of(
            "/api/v1/topics/home-summary",
            "/api/v1/grammar/home-summary",
            "/api/learning-paths/home-summary",
            "/api/v1/assessment/home-summary",
            "/api/v1/speaking/home-summary");

    @Autowired
    JwtTokenService tokens;

    @Autowired
    ObjectMapper json;

    private final HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void clearDisposableDatabase() {
        mongoTemplate.getDb().drop();
    }

    @Test
    void emptyCardsAreOwnerScopedAndAllFiveHttpReadsLeaveBusinessDataUnchanged() throws Exception {
        identity();
        mongoTemplate
                .getCollection("learning_paths")
                .insertOne(new Document("user_id", "foreign")
                        .append("status", "IN_PROGRESS")
                        .append("is_active", true));
        mongoTemplate
                .getCollection("assessment_attempts")
                .insertOne(new Document("user_id", "foreign")
                        .append("status", "READY")
                        .append("submitted_at", new Date())
                        .append("paper", new Document("demonstration", false)));
        mongoTemplate
                .getCollection("speaking_v2_sessions")
                .insertOne(new Document("owner_id", "foreign")
                        .append("status", "ENDED")
                        .append("speech_duration_ms", 999999));
        var before = snapshot();
        for (String endpoint : ENDPOINTS) {
            assertThat(get(endpoint, false).statusCode()).isEqualTo(401);
            var response = get(endpoint + "?userId=foreign", true);
            assertThat(response.statusCode()).as(endpoint).isEqualTo(200);
            assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
            var data = json.readTree(response.body()).path("data");
            assertThat(data.path("state").asText())
                    .isIn("NO_CURRENT_LEARNING", "NOT_STARTED", "ASSESSMENT_REQUIRED", "NO_COMPLETED_ASSESSMENT");
            assertThat(response.body()).doesNotContain("999999", "foreign");
        }
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void grammarAndSpeakingReturnRealProgressWithoutUnlockingOrIncludingDeletedOrLegacySessions() throws Exception {
        identity();
        var first = lesson("first", 1);
        var second = lesson("second", 2);
        mongoTemplate.insert(GrammarTopic.builder()
                .id("grammar-topic")
                .code("HOME-A1")
                .level(GrammarLevel.A1)
                .status(GrammarStatus.PUBLISHED)
                .order(1)
                .titleEn("Present Simple")
                .lessons(List.of(first, second))
                .build());
        mongoTemplate.insert(GrammarLessonProgress.builder()
                .id("first-progress")
                .userId(OWNER)
                .topicId("grammar-topic")
                .lessonId("first")
                .status(GrammarLearningStatus.COMPLETED)
                .build());
        mongoTemplate.insert(GrammarLessonProgress.builder()
                .id("second-progress")
                .userId(OWNER)
                .topicId("grammar-topic")
                .lessonId("second")
                .status(GrammarLearningStatus.IN_PROGRESS)
                .lastStudiedAt(Instant.now())
                .lastScore(1)
                .bestScore(2)
                .build());
        mongoTemplate.insert(speaking("older", 1000, Instant.now().minusSeconds(60), false));
        mongoTemplate.insert(speaking("latest", 2000, Instant.now(), false));
        mongoTemplate.insert(speaking("deleted", 999999, Instant.now().plusSeconds(10), true));
        mongoTemplate
                .getCollection("speaking_sessions")
                .insertOne(new Document("learner_id", OWNER).append("speech_duration_ms", 999999));
        var before = snapshot();
        var grammarResponse = get("/api/v1/grammar/home-summary", true);
        assertThat(grammarResponse.statusCode()).as(grammarResponse.body()).isEqualTo(200);
        var grammar = json.readTree(grammarResponse.body()).path("data");
        assertThat(grammar.path("counts").path("completedLessons").asInt()).isEqualTo(1);
        assertThat(grammar.path("currentTopic").path("totalLessons").asInt()).isEqualTo(2);
        assertThat(grammar.path("currentTopic").path("lesson").path("lessonId").asText())
                .isEqualTo("second");
        assertThat(grammar.path("currentTopic").path("lesson").path("bestScore").asInt())
                .isEqualTo(2);
        var speakingResponse = get("/api/v1/speaking/home-summary", true);
        assertThat(speakingResponse.statusCode()).as(speakingResponse.body()).isEqualTo(200);
        var speaking = json.readTree(speakingResponse.body()).path("data");
        assertThat(speaking.path("sessionCount").asInt()).isEqualTo(2);
        assertThat(speaking.path("speechDurationMs").asLong()).isEqualTo(3000);
        assertThat(speaking.path("latestSession").path("sessionId").asText()).isEqualTo("latest");
        assertThat(snapshot()).isEqualTo(before);
    }

    private void identity() {
        mongoTemplate.insert(new User(OWNER, "home@example.com", "unused", UserRole.USER, false));
        mongoTemplate.insert(
                UserProfile.builder().id(OWNER).cefrLevel(CefrLevel.A2).build());
        mongoTemplate.insert(RefreshSession.builder()
                .sessionId(SESSION)
                .accountId(OWNER)
                .expiresAt(Instant.now().plusSeconds(3600))
                .revoked(false)
                .build());
    }

    private HttpResponse<String> get(String path, boolean authenticated) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .GET();
        if (authenticated) request.header("Cookie", "ACCESS_TOKEN=" + tokens.create(OWNER, SESSION, "access", 900));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private GrammarLesson lesson(String id, int order) {
        return GrammarLesson.builder()
                .id(id)
                .order(order)
                .status(GrammarStatus.PUBLISHED)
                .contentVersion(1)
                .published(GrammarLessonContentVo.builder()
                        .titleEn(id)
                        .titleVi(id)
                        .blocks(List.of())
                        .questions(List.of())
                        .build())
                .build();
    }

    private SpeakingSession speaking(String id, long speech, Instant created, boolean deleted) {
        return SpeakingSession.builder()
                .id(id)
                .ownerId(OWNER)
                .clientRequestId(id)
                .status(SpeakingSessionStatus.ENDED)
                .createdAt(created)
                .endedAt(created)
                .deletedAt(deleted ? Instant.now() : null)
                .speechDurationMs(speech)
                .assessmentStatus(SpeakingAssessmentStatus.UNAVAILABLE)
                .snapshot(SpeakingSnapshotVo.builder().title("Saved title").build())
                .build();
    }

    private Map<String, List<Document>> snapshot() {
        Map<String, List<Document>> result = new TreeMap<>();
        for (String name : mongoTemplate.getCollectionNames()) {
            if (name.startsWith("topic")
                    || name.startsWith("user_topic")
                    || name.startsWith("grammar")
                    || name.startsWith("learning_path")
                    || name.startsWith("assessment")
                    || name.startsWith("speaking"))
                result.put(
                        name,
                        mongoTemplate
                                .getCollection(name)
                                .find()
                                .sort(new Document("_id", 1))
                                .into(new ArrayList<>()));
        }
        return result;
    }
}

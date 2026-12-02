package fit.iuh.engolearn.learningpath.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import fit.iuh.engolearn.config.AbstractMongoIntegrationTest;
import fit.iuh.engolearn.learningpath.dto.request.CreateQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.dto.request.ListQuestionPoolPassagesRequest;
import fit.iuh.engolearn.learningpath.dto.request.PublishQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.dto.request.RetireQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.dto.request.UpdateQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.model.enums.PassageReviewCheck;
import fit.iuh.engolearn.learningpath.model.enums.QuestionPoolSkill;
import fit.iuh.engolearn.learningpath.repository.QuestionPoolPassageRepository;
import fit.iuh.engolearn.learningpath.repository.QuestionPoolRepository;
import fit.iuh.engolearn.learningpath.service.QuestionPoolPassageManagementService;
import fit.iuh.engolearn.learningpath.service.QuestionPoolPassageReadinessService;
import fit.iuh.engolearn.media.contract.enums.MediaAccessPolicy;
import fit.iuh.engolearn.media.contract.exception.MediaStorageUnavailableException;
import fit.iuh.engolearn.media.model.enums.MediaDeliveryType;
import fit.iuh.engolearn.media.model.enums.MediaProvider;
import fit.iuh.engolearn.media.model.enums.MediaResourceType;
import fit.iuh.engolearn.media.model.vo.MediaStorageMetadataVo;
import fit.iuh.engolearn.media.utils.MediaStorageProvider;
import fit.iuh.engolearn.shared.enums.CefrLevel;
import fit.iuh.engolearn.shared.enums.UserRole;
import fit.iuh.engolearn.shared.security.impl.AuthenticatedUserPrincipal;
import fit.iuh.engolearn.shared.security.impl.JwtTokenService;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfDockerAvailable
@org.springframework.test.context.TestPropertySource(
        properties = {
            "spring.servlet.multipart.max-file-size=64KB",
            "spring.servlet.multipart.max-request-size=1MB",
            "engolearn.media.protected-url-lifetime=60s"
        })
class QuestionPoolPassageManagementIntegrationTest extends AbstractMongoIntegrationTest {
    private static final String BASE = "/api/management/learning-paths/passages";
    private static final String READING =
            "{\"skill\":\"READING\",\"level\":\"B1\",\"title\":\"  Library hours  \",\"text\":\"The library opens at nine.\"}";
    private static final String LISTENING =
            "{\"skill\":\"LISTENING\",\"level\":\"A2\",\"title\":\"Bus timetable\",\"transcript\":\"The bus arrives at ten.\"}";
    private static final byte[] MP3 = "ID3-test-audio-header".getBytes(StandardCharsets.US_ASCII);
    private static final String READING_PUBLICATION =
            "{\"revision\":1,\"confirmedReviewChecks\":[\"LEVEL_APPROPRIATE\",\"CONTENT_SUPPORTS_INTENDED_QUESTIONS\"]}";
    private static final String LISTENING_PUBLICATION =
            "{\"revision\":1,\"confirmedReviewChecks\":[\"LEVEL_APPROPRIATE\",\"CONTENT_SUPPORTS_INTENDED_QUESTIONS\",\"AUDIO_MATCHES_TRANSCRIPT\",\"AUDIO_QUALITY_REVIEWED\"]}";
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    private JwtTokenService tokens;

    @Autowired
    private QuestionPoolPassageManagementService service;

    @Autowired
    private QuestionPoolPassageReadinessService readinessService;

    @MockitoBean
    private MediaStorageProvider storage;

    @MockitoSpyBean
    private QuestionPoolPassageRepository passages;

    @MockitoSpyBean
    private QuestionPoolRepository questions;

    @BeforeEach
    void storageProvider() {
        restTemplate.setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        when(storage.upload(anyString(), any(), any(), any())).thenAnswer(invocation -> {
            invocation.getArgument(3, InputStream.class).readAllBytes();
            return MediaStorageMetadataVo.builder()
                    .provider(MediaProvider.CLOUDINARY)
                    .publicId(invocation.getArgument(0))
                    .assetId(UUID.randomUUID().toString())
                    .resourceType(MediaResourceType.VIDEO)
                    .deliveryType(MediaDeliveryType.AUTHENTICATED)
                    .format("mp3")
                    .version(1L)
                    .build();
        });
    }

    @ParameterizedTest
    @EnumSource(
            value = UserRole.class,
            names = {"CONTENT_MANAGER", "ADMIN"})
    void createsReadingDraftWithTrustedAuditAndNoMedia(UserRole role) throws Exception {
        var response = post(READING, null, null, role);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        JsonNode data = json.readTree(response.getBody()).path("data");
        Document saved = mongoTemplate
                .getCollection("question_pool_passages")
                .find(new Document("passage_id", data.path("passageId").asString()))
                .first();
        assertThat(saved).isNotNull();
        assertThat(saved.getString("status")).isEqualTo("DRAFT");
        assertThat(saved.getInteger("revision")).isEqualTo(1);
        assertThat(saved.getString("created_by")).isEqualTo("passage-editor");
        assertThat(saved.getString("title")).isEqualTo("Library hours");
        assertThat(saved.getString("level")).isEqualTo("B1");
        assertThat(saved.getDate("created_at")).isNotNull();
        assertThat(saved.getDate("updated_at")).isNotNull();
        assertThat(saved.get("audio_media_id")).isNull();
        verifyNoInteractions(storage);
        assertNoLearnerWrites();
    }

    @Test
    void uploadsListeningThroughRealMediaInspectionAndPersistsProtectedReference() throws Exception {
        var response = post(LISTENING, MP3, "audio/mpeg", UserRole.ADMIN);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        JsonNode data = json.readTree(response.getBody()).path("data");
        String mediaId = data.path("audioMediaId").asString();
        Document saved =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(saved.getString("audio_media_id")).isEqualTo(mediaId);
        assertThat(saved.get("audio")).isNull();
        assertThat(saved.getString("status")).isEqualTo("DRAFT");
        assertThat(saved.getString("transcript")).isEqualTo("The bus arrives at ten.");
        Document media = mongoTemplate.getCollection("media_assets").find().first();
        assertThat(media.get("_id").toString()).isEqualTo(mediaId);
        assertThat(media.getString("access_policy")).isEqualTo("PROTECTED");
        assertThat(media.getString("purpose")).isEqualTo("LEARNING_PATH_PASSAGE_AUDIO");
        verify(storage).upload(anyString(), any(), eq(MediaAccessPolicy.PROTECTED), any());
        assertNoLearnerWrites();
    }

    @Test
    void guestAndLearnerCannotUploadOrCreate() {
        assertError(post(READING, null, null, null), 401, "AUTHENTICATION_REQUIRED");
        assertError(post(READING, null, null, UserRole.USER), 403, "ACCESS_DENIED");
        assertNoPassageOrMedia();
        verifyNoInteractions(storage);
    }

    @Test
    void serviceProxyEnforcesRolesEvenWithoutAnHttpCaller() {
        assertThat(AopUtils.isAopProxy(service)).isTrue();
        var request =
                new CreateQuestionPoolPassageRequest(QuestionPoolSkill.READING, CefrLevel.B1, "Title", "Text", null);
        try {
            SecurityContextHolder.clearContext();
            assertThatThrownBy(() -> service.create(request, null, null, null, 0))
                    .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            authenticate(UserRole.USER);
            assertThatThrownBy(() -> service.create(request, null, null, null, 0))
                    .isInstanceOf(AccessDeniedException.class);
            authenticate(UserRole.CONTENT_MANAGER);
            assertThat(service.create(request, null, null, null, 0).status().name())
                    .isEqualTo("DRAFT");
            authenticate(UserRole.ADMIN);
            assertThat(service.create(request, null, null, null, 0).status().name())
                    .isEqualTo("DRAFT");
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"skill\":\"SPEAKING\",\"level\":\"B1\",\"title\":\"Title\"}",
                "{\"skill\":\"READING\",\"level\":\"INVALID\",\"title\":\"Title\"}",
                "{\"skill\":\"READING\",\"level\":\"B1\",\"title\":\"  \",\"text\":\"Text\"}",
                "{\"skill\":\"READING\",\"level\":\"B1\",\"title\":\"Title\"}",
                "{\"skill\":\"LISTENING\",\"level\":\"B1\",\"title\":\"Title\"}"
            })
    void rejectsInvalidMetadataWithoutWrites(String metadata) {
        assertThat(post(metadata, null, null, UserRole.ADMIN).getStatusCode().value())
                .isEqualTo(400);
        assertNoPassageOrMedia();
        verifyNoInteractions(storage);
    }

    @Test
    void listeningRequiresAudioAndReadingRejectsAudio() {
        assertError(post(LISTENING, null, null, UserRole.ADMIN), 400, "INVALID_PASSAGE");
        assertError(post(LISTENING, new byte[0], "audio/mpeg", UserRole.ADMIN), 400, "INVALID_PASSAGE");
        assertError(post(READING, MP3, "audio/mpeg", UserRole.ADMIN), 400, "INVALID_PASSAGE");
        assertNoPassageOrMedia();
        verifyNoInteractions(storage);
    }

    @Test
    void rejectsUnsupportedOrDisguisedAudioBeforeProviderUpload() {
        assertError(post(LISTENING, MP3, "image/png", UserRole.ADMIN), 400, "INVALID_PASSAGE");
        assertError(
                post(LISTENING, "not an mp3".getBytes(StandardCharsets.US_ASCII), "audio/mpeg", UserRole.ADMIN),
                400,
                "INVALID_PASSAGE");
        assertNoPassageOrMedia();
        verifyNoInteractions(storage);
    }

    @Test
    void mediaFailureDoesNotCreatePassage() {
        doThrow(new MediaStorageUnavailableException("provider error"))
                .when(storage)
                .upload(anyString(), any(), any(), any());
        assertError(post(LISTENING, MP3, "audio/mpeg", UserRole.ADMIN), 503, "MEDIA_STORAGE_UNAVAILABLE");
        assertNoPassageOrMedia();
    }

    @Test
    void passageFailureReturns503AndMayLeaveUploadedMedia() {
        doThrow(new DataAccessResourceFailureException("database error"))
                .when(passages)
                .insert(any());
        assertError(post(LISTENING, MP3, "audio/mpeg", UserRole.ADMIN), 503, "PASSAGE_STORAGE_UNAVAILABLE");
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isZero();
        assertThat(mongoTemplate.getCollection("media_assets").countDocuments()).isEqualTo(1);
    }

    @Test
    void rejectsOversizedMetadataAndMissingJsonPart() {
        assertThat(post(READING.replace("Library hours", "x".repeat(201)), null, null, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(400);
        assertThat(post(READING.replace("The library opens at nine.", "x".repeat(50001)), null, null, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(400);
        assertThat(post(null, null, null, UserRole.ADMIN).getStatusCode().value())
                .isEqualTo(400);
        assertNoPassageOrMedia();
    }

    @Test
    void multipartLimitReturns413WithoutUploadOrPassage() {
        byte[] oversized = new byte[70 * 1024];
        System.arraycopy(MP3, 0, oversized, 0, MP3.length);
        assertError(post(LISTENING, oversized, "audio/mpeg", UserRole.ADMIN), 413, "UPLOAD_TOO_LARGE");
        assertNoPassageOrMedia();
        verifyNoInteractions(storage);
    }

    @Test
    void listDefaultsIncludeAllStatusesAndReturnSummariesWithoutMediaResolution() {
        seedPassage("a", "READING", "B1", "DRAFT", "Reading title", "Passage text", null, 0);
        seedPassage("b", "LISTENING", "A2", "ACTIVE", "Listening title", null, "Transcript", 1);
        seedPassage("c", "READING", "C1", "RETIRED", "Retired title", "Retired text", null, 2);
        var response = list("", UserRole.CONTENT_MANAGER);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode data = json.readTree(response.getBody()).path("data");
        assertThat(data.path("page").asInt()).isZero();
        assertThat(data.path("size").asInt()).isEqualTo(20);
        assertThat(data.path("totalElements").asInt()).isEqualTo(3);
        assertThat(data.path("totalPages").asInt()).isEqualTo(1);
        assertIds(data, "c", "b", "a");
        assertCounters(data, 3, 1, 1, 1);
        JsonNode item = data.path("items").get(0);
        assertThat(item.path("title").asString()).isEqualTo("Retired title");
        assertThat(item.path("skill").asString()).isEqualTo("READING");
        assertThat(item.path("level").asString()).isEqualTo("C1");
        assertThat(item.path("status").asString()).isEqualTo("RETIRED");
        assertThat(item.path("revision").asInt()).isEqualTo(1);
        assertThat(item.path("hasAudio").asBoolean()).isFalse();
        assertThat(item.path("createdAt").asString()).isNotBlank();
        assertThat(item.path("updatedAt").asString()).isNotBlank();
        for (JsonNode row : data.path("items")) {
            for (String privateField : new String[] {"text", "transcript", "audio", "audioMediaId", "createdBy"}) {
                assertThat(row.has(privateField)).as(privateField).isFalse();
            }
        }
        verifyNoInteractions(storage);
        assertNoLearnerWrites();
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isEqualTo(3);
    }

    @Test
    void listCombinesFiltersAndSearchesTitleTextAndTranscriptCaseInsensitively() {
        seedPassage("title", "READING", "B1", "DRAFT", "LiBrArY title", "Other text", null, 0);
        seedPassage("text", "READING", "B1", "DRAFT", "Other title", "LIBRARY in text", null, 1);
        seedPassage("transcript", "LISTENING", "B1", "ACTIVE", "Other title", null, "library in transcript", 2);
        seedPassage("wrong-level", "READING", "A2", "DRAFT", "Library", "Text", null, 3);
        seedPassage("wrong-status", "READING", "B1", "RETIRED", "Library", "Text", null, 4);
        seedPassage("unmatched", "READING", "B1", "DRAFT", "Other title", "Other text", null, 5);
        JsonNode all = listData("keyword= library ");
        assertIds(all, "wrong-status", "wrong-level", "transcript", "text", "title");
        JsonNode filtered = listData("keyword=LIBRARY&skill=READING&level=B1&status=DRAFT&size=1&page=0");
        assertIds(filtered, "text");
        assertThat(filtered.path("totalElements").asInt()).isEqualTo(2);
        assertThat(filtered.path("totalPages").asInt()).isEqualTo(2);
        assertIds(listData("keyword=library&skill=READING&level=B1&status=DRAFT&size=1&page=1"), "title");
        assertIds(listData("skill=LISTENING&level=B1&status=ACTIVE"), "transcript");
        verifyNoInteractions(storage);
    }

    @Test
    void searchTreatsRegexSymbolsAsLiteralText() {
        seedPassage("literal", "READING", "B1", "DRAFT", "Literal .* and [", "Text", null, 0);
        seedPassage("ordinary", "READING", "B1", "DRAFT", "Ordinary title", "Text", null, 1);
        assertIds(listData("keyword=.*"), "literal");
        assertIds(listData("keyword=["), "literal");
        assertThat(listData("keyword=   ").path("totalElements").asInt()).isEqualTo(2);
    }

    @Test
    void pagingUsesIdAsTieBreakerAndKeepsTotalsForOutOfRangePages() {
        for (int index = 0; index < 5; index++) {
            seedPassage("same-" + index, "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        }
        assertIds(listData("size=2&page=0"), "same-4", "same-3");
        assertIds(listData("size=2&page=1"), "same-2", "same-1");
        assertIds(listData("size=2&page=2"), "same-0");
        JsonNode outside = listData("size=2&page=3");
        assertThat(outside.path("items").size()).isZero();
        assertThat(outside.path("totalElements").asInt()).isEqualTo(5);
        assertThat(outside.path("totalPages").asInt()).isEqualTo(3);
        assertThat(listData("size=100&page=2147483647").path("items").size()).isZero();
    }

    @Test
    void emptyListAndNoMatchesReturn200WithZeroTotals() {
        JsonNode empty = listData("");
        assertCounters(empty, 0, 0, 0, 0);
        assertThat(empty.path("items").size()).isZero();
        assertThat(empty.path("totalElements").asInt()).isZero();
        assertThat(empty.path("totalPages").asInt()).isZero();
        seedPassage("a", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        JsonNode unmatched = listData("keyword=no-match");
        assertThat(unmatched.path("items").size()).isZero();
        assertThat(unmatched.path("totalElements").asInt()).isZero();
        assertThat(unmatched.path("totalPages").asInt()).isZero();
    }

    @Test
    void audioFlagRecognizesNewAndLegacyReferencesWithoutReturningUrls() {
        for (String id : new String[] {"new", "old", "none", "blank", "fallback"}) {
            seedPassage(id, "LISTENING", "B1", "DRAFT", "Title", null, "Transcript", 0);
        }
        setAudio("new", new Document("audio_media_id", "media-uuid"));
        setAudio("old", new Document("audio", new Document("url", "/legacy.mp3")));
        setAudio("blank", new Document("audio_media_id", " ").append("audio", new Document("url", " ")));
        setAudio("fallback", new Document("audio_media_id", "").append("audio", new Document("url", "/fallback.mp3")));
        JsonNode items = listData("").path("items");
        for (JsonNode item : items) {
            boolean expected = java.util.Set.of("new", "old", "fallback")
                    .contains(item.path("passageId").asString());
            assertThat(item.path("hasAudio").asBoolean()).as(item.toString()).isEqualTo(expected);
        }
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "page=-1",
                "page=abc",
                "page=2147483648",
                "size=0",
                "size=101",
                "size=abc",
                "skill=SPEAKING",
                "level=INVALID",
                "status=PUBLISHED"
            })
    void listRejectsInvalidFiltersAndPagination(String query) {
        assertError(list(query, UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertNoPassageOrMedia();
    }

    @Test
    void listRejectsAnOverlongKeyword() {
        assertError(list("keyword=" + "x".repeat(201), UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
    }

    @Test
    void listRequiresManagerAuthorityAtHttpAndServiceBoundaries() {
        assertError(list("", null), 401, "AUTHENTICATION_REQUIRED");
        assertError(list("", UserRole.USER), 403, "ACCESS_DENIED");
        assertThat(list("", UserRole.CONTENT_MANAGER).getStatusCode().value()).isEqualTo(200);
        assertThat(list("", UserRole.ADMIN).getStatusCode().value()).isEqualTo(200);
        var request = new ListQuestionPoolPassagesRequest(null, null, null, null, null, null);
        try {
            SecurityContextHolder.clearContext();
            assertThatThrownBy(() -> service.list(request))
                    .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            authenticate(UserRole.USER);
            assertThatThrownBy(() -> service.list(request)).isInstanceOf(AccessDeniedException.class);
            authenticate(UserRole.CONTENT_MANAGER);
            assertThat(service.list(request).totalElements()).isZero();
            authenticate(UserRole.ADMIN);
            assertThat(service.list(request).totalElements()).isZero();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = UserRole.class,
            names = {"CONTENT_MANAGER", "ADMIN"})
    void detailReturnsCompleteReadingContentWithoutChangingPassage(UserRole role) {
        var created = post(READING, null, null, role);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        JsonNode original = json.readTree(created.getBody()).path("data");
        String id = original.path("passageId").asString();
        Document before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        var response = detail(id, role);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        JsonNode data = json.readTree(response.getBody()).path("data");
        for (String field : new String[] {
            "passageId",
            "skill",
            "level",
            "title",
            "text",
            "transcript",
            "audioMediaId",
            "status",
            "revision",
            "createdBy"
        }) {
            assertThat(data.path(field)).as(field).isEqualTo(original.path(field));
        }
        assertThat(Instant.parse(data.path("createdAt").asString()))
                .isEqualTo(before.getDate("created_at").toInstant());
        assertThat(Instant.parse(data.path("updatedAt").asString()))
                .isEqualTo(before.getDate("updated_at").toInstant());
        assertThat(data.path("audio").isNull()).isTrue();
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(before);
        verifyNoInteractions(storage);
        assertNoLearnerWrites();
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "ACTIVE", "RETIRED"})
    void detailReadsLegacyListeningAudioAcrossContentStates(String state) {
        seedPassage("legacy", "LISTENING", "B1", state, "Old recording", null, "Complete transcript", 0);
        setAudio(
                "legacy",
                new Document(
                        "audio",
                        new Document("url", "/learning-path-audio/legacy.mp3")
                                .append("duration_sec", 47)
                                .append("format", "mp3")));
        var response = detail("legacy", UserRole.CONTENT_MANAGER);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode data = json.readTree(response.getBody()).path("data");
        assertThat(data.path("status").asString()).isEqualTo(state);
        assertThat(data.path("transcript").asString()).isEqualTo("Complete transcript");
        assertThat(data.path("audio").path("url").asString()).isEqualTo("/learning-path-audio/legacy.mp3");
        assertThat(data.path("audio").path("durationSec").asInt()).isEqualTo(47);
        assertThat(data.path("audio").path("format").asString()).isEqualTo("mp3");
        assertThat(data.path("audio").path("expiresAt").isNull()).isTrue();
        assertThat(data.path("audio").path("contentType").isNull()).isTrue();
        verifyNoInteractions(storage);
    }

    @Test
    void detailResolvesProtectedMediaAndCanBeRequestedAgainWithoutPersistingUrls() {
        String id = createListeningForDetail();
        setAudio(id, new Document("audio", new Document("url", "/stale-legacy.mp3")));
        Document before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        var counter = new java.util.concurrent.atomic.AtomicInteger();
        when(storage.privateDownloadUrl(any(), any()))
                .thenAnswer(invocation -> java.net.URI.create(
                        "https://media.example.test/preview.mp3?request=" + counter.incrementAndGet()));
        clearInvocations(storage);
        var first = detail(id, UserRole.ADMIN);
        var second = detail(id, UserRole.CONTENT_MANAGER);
        assertThat(first.getStatusCode().value()).isEqualTo(200);
        assertThat(second.getStatusCode().value()).isEqualTo(200);
        assertThat(first.getHeaders().getCacheControl()).isEqualTo("no-store");
        JsonNode audio = json.readTree(first.getBody()).path("data").path("audio");
        assertThat(audio.path("url").asString()).isEqualTo("https://media.example.test/preview.mp3?request=1");
        assertThat(audio.path("contentType").asString()).isEqualTo("audio/mpeg");
        assertThat(audio.path("durationSec").isNull()).isTrue();
        assertThat(audio.path("format").isNull()).isTrue();
        Instant expiry = Instant.parse(audio.path("expiresAt").asString());
        assertThat(expiry).isAfter(Instant.now()).isBefore(Instant.now().plusSeconds(61));
        assertThat(json.readTree(second.getBody())
                        .path("data")
                        .path("audio")
                        .path("url")
                        .asString())
                .isEqualTo("https://media.example.test/preview.mp3?request=2");
        verify(storage, times(2)).privateDownloadUrl(any(), any());
        verify(storage, never()).upload(anyString(), any(), any(), any());
        verify(storage, never()).publicUrl(any());
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(before);
        assertNoLearnerWrites();
    }

    @Test
    void detailMissingPassageIs404AndUsesPassageIdRatherThanMongoId() {
        seedPassage("internal-id", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        mongoTemplate
                .getCollection("question_pool_passages")
                .updateOne(
                        new Document("_id", "internal-id"),
                        new Document("$set", new Document("passage_id", "external-passage-id")));
        assertError(detail("missing", UserRole.ADMIN), 404, "PASSAGE_NOT_FOUND");
        assertError(detail("internal-id", UserRole.ADMIN), 404, "PASSAGE_NOT_FOUND");
        assertThat(detail("external-passage-id", UserRole.ADMIN).getStatusCode().value())
                .isEqualTo(200);
        verifyNoInteractions(storage);
    }

    @Test
    void detailMissingMediaIs404WithoutFallingBackToLegacyAudio() {
        seedPassage("broken", "LISTENING", "B1", "DRAFT", "Title", null, "Transcript", 0);
        setAudio(
                "broken",
                new Document("audio_media_id", UUID.randomUUID().toString())
                        .append("audio", new Document("url", "/old.mp3")));
        assertError(detail("broken", UserRole.ADMIN), 404, "MEDIA_NOT_FOUND");
        verifyNoInteractions(storage);
    }

    @Test
    void detailMediaProviderFailureIs503AndDoesNotExposeProviderError() {
        String id = createListeningForDetail();
        doThrow(new MediaStorageUnavailableException("private provider diagnostic"))
                .when(storage)
                .privateDownloadUrl(any(), any());
        var response = detail(id, UserRole.ADMIN);
        assertError(response, 503, "MEDIA_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("private provider diagnostic");
    }

    @Test
    void detailWithoutAudioReturnsNullRatherThanInventingARecording() {
        seedPassage("incomplete", "LISTENING", "B1", "DRAFT", "Incomplete legacy draft", null, null, 0);
        var response = detail("incomplete", UserRole.ADMIN);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(json.readTree(response.getBody()).path("data").path("audio").isNull())
                .isTrue();
        verifyNoInteractions(storage);
    }

    @Test
    void detailAuthorizesBeforeLookupAndMediaResolutionAtHttpAndServiceBoundaries() {
        String id = createListeningForDetail();
        clearInvocations(storage);
        assertError(detail(id, null), 401, "AUTHENTICATION_REQUIRED");
        assertError(detail(id, UserRole.USER), 403, "ACCESS_DENIED");
        assertError(detail("missing", UserRole.USER), 403, "ACCESS_DENIED");
        try {
            SecurityContextHolder.clearContext();
            assertThatThrownBy(() -> service.detail(id)).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            authenticate(UserRole.USER);
            assertThatThrownBy(() -> service.detail(id)).isInstanceOf(AccessDeniedException.class);
            authenticate(UserRole.CONTENT_MANAGER);
            assertThatThrownBy(() -> service.detail("missing"))
                    .isInstanceOf(fit.iuh.engolearn.learningpath.exception.QuestionPoolPassageNotFoundException.class);
            authenticate(UserRole.ADMIN);
            assertThatThrownBy(() -> service.detail("missing"))
                    .isInstanceOf(fit.iuh.engolearn.learningpath.exception.QuestionPoolPassageNotFoundException.class);
        } finally {
            SecurityContextHolder.clearContext();
        }
        verifyNoInteractions(storage);
    }

    @Test
    void detailRejectsBlankAndOverlongIdentifiers() {
        assertError(detail(" ", UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertError(detail("x".repeat(101), UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
    }

    @Test
    void detailDatabaseFailureIs503() {
        doThrow(new DataAccessResourceFailureException("internal database diagnostic"))
                .when(passages)
                .findByPassageId(anyString());
        var response = detail("any-id", UserRole.ADMIN);
        assertError(response, 503, "PASSAGE_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("internal database diagnostic");
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @EnumSource(
            value = UserRole.class,
            names = {"CONTENT_MANAGER", "ADMIN"})
    void patchReadingChangesOnlyProvidedFieldsAndPreservesAuditAndUnknownData(UserRole role) {
        seedPassage("editable", "READING", "B1", "DRAFT", "Original title", "Original text", null, 0);
        setAudio("editable", new Document("editor_notes", "Keep this unmapped field"));
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        var result = patch("editable", "{\"revision\":1,\"title\":\" New title \"}", null, null, role);
        assertThat(result.getStatusCode().value()).as(result.getBody()).isEqualTo(200);
        var data = json.readTree(result.getBody()).path("data");
        assertThat(data.path("title").asString()).isEqualTo("New title");
        assertThat(data.path("text").asString()).isEqualTo("Original text");
        assertThat(data.path("revision").asInt()).isEqualTo(2);
        var after = mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(after.get("_id")).isEqualTo(before.get("_id"));
        assertThat(after.getDate("created_at")).isEqualTo(before.getDate("created_at"));
        assertThat(after.getString("created_by")).isEqualTo("another-editor");
        assertThat(after.getString("updated_by")).isEqualTo("passage-editor");
        assertThat(after.getString("editor_notes")).isEqualTo("Keep this unmapped field");
        assertThat(after.getDate("updated_at")).isAfter(before.getDate("updated_at"));
        verifyNoInteractions(storage);
        assertNoLearnerWrites();
    }

    @Test
    void patchListeningKeepsNewAndLegacyAudioWithoutUploadingOrResolving() {
        String id = createListeningForDetail();
        String mediaId = mongoTemplate
                .getCollection("question_pool_passages")
                .find()
                .first()
                .getString("audio_media_id");
        clearInvocations(storage);
        assertThat(patch(id, "{\"revision\":1,\"transcript\":\"Updated transcript\"}", null, null, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find()
                        .first()
                        .getString("audio_media_id"))
                .isEqualTo(mediaId);
        seedPassage("legacy-edit", "LISTENING", "B1", "DRAFT", "Title", null, "Transcript", 0);
        Document legacy = new Document("url", "/old.mp3")
                .append("duration_sec", 47)
                .append("format", "mp3")
                .append("extra_metadata", "preserve");
        setAudio("legacy-edit", new Document("audio", legacy));
        assertThat(patch("legacy-edit", "{\"revision\":1,\"title\":\"New title\"}", null, null, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find(new Document("passage_id", "legacy-edit"))
                        .first()
                        .get("audio", Document.class))
                .isEqualTo(legacy);
        verifyNoInteractions(storage);
    }

    @Test
    void patchCanReplaceAudioAndKeepsOldMediaAsset() {
        String id = createListeningForDetail();
        String oldMediaId = mongoTemplate
                .getCollection("question_pool_passages")
                .find()
                .first()
                .getString("audio_media_id");
        setAudio(id, new Document("audio", new Document("url", "/outdated.mp3")));
        var response = patch(id, "{\"revision\":1}", MP3, "audio/mpeg", UserRole.ADMIN);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        String newMediaId = json.readTree(response.getBody())
                .path("data")
                .path("audioMediaId")
                .asString();
        assertThat(newMediaId).isNotEqualTo(oldMediaId).isNotBlank();
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(saved.getString("audio_media_id")).isEqualTo(newMediaId);
        assertThat(saved.containsKey("audio")).isFalse();
        assertThat(mongoTemplate.getCollection("media_assets").countDocuments()).isEqualTo(2);
        verify(storage, never()).destroy(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "RETIRED"})
    void patchRejectsNonDraftBeforeUpload(String state) {
        seedPassage("immutable", "LISTENING", "B1", state, "Title", null, "Transcript", 0);
        assertError(
                patch("immutable", "{\"revision\":1,\"title\":\"New\"}", MP3, "audio/mpeg", UserRole.ADMIN),
                409,
                "PASSAGE_UPDATE_CONFLICT");
        verifyNoInteractions(storage);
    }

    @Test
    void patchMissingAndStaleRevisionDoNotUpload() {
        seedPassage("editable", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertError(
                patch("missing", "{\"revision\":1,\"title\":\"New\"}", MP3, "audio/mpeg", UserRole.ADMIN),
                404,
                "PASSAGE_NOT_FOUND");
        assertError(
                patch("editable", "{\"revision\":2,\"title\":\"New\"}", null, null, UserRole.ADMIN),
                409,
                "PASSAGE_UPDATE_CONFLICT");
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "ACTIVE", "RETIRED"})
    void patchRejectsClassificationChangesThatMismatchReferencingQuestions(String questionState) {
        seedPassage("referenced", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        mongoTemplate
                .getCollection("question_pool")
                .insertOne(new Document("question_id", "ref")
                        .append("passage_id", "referenced")
                        .append("skill", "READING")
                        .append("level", "B1")
                        .append("status", questionState));
        assertError(
                patch("referenced", "{\"revision\":1,\"level\":\"A2\"}", null, null, UserRole.ADMIN),
                409,
                "PASSAGE_UPDATE_CONFLICT");
        assertError(
                patch(
                        "referenced",
                        "{\"revision\":1,\"skill\":\"LISTENING\",\"transcript\":\"Transcript\"}",
                        MP3,
                        "audio/mpeg",
                        UserRole.ADMIN),
                409,
                "PASSAGE_UPDATE_CONFLICT");
        assertThat(patch("referenced", "{\"revision\":1,\"title\":\"New title\"}", null, null, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
        assertThat(mongoTemplate.getCollection("question_pool").find().first().getString("level"))
                .isEqualTo("B1");
        verifyNoInteractions(storage);
    }

    @Test
    void patchUnreferencedPassageCanChangeSkillAndLevelWithValidContent() {
        seedPassage("switch", "READING", "B1", "DRAFT", "Title", "Reading text", null, 0);
        var listening = patch(
                "switch",
                "{\"revision\":1,\"skill\":\"LISTENING\",\"level\":\"A2\",\"transcript\":\"Transcript\"}",
                MP3,
                "audio/mpeg",
                UserRole.ADMIN);
        assertThat(listening.getStatusCode().value()).as(listening.getBody()).isEqualTo(200);
        assertThat(json.readTree(listening.getBody()).path("data").path("text").isNull())
                .isTrue();
        var reading = patch(
                "switch",
                "{\"revision\":2,\"skill\":\"READING\",\"text\":\"New reading text\"}",
                null,
                null,
                UserRole.ADMIN);
        assertThat(reading.getStatusCode().value()).as(reading.getBody()).isEqualTo(200);
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(saved.containsKey("transcript")).isFalse();
        assertThat(saved.containsKey("audio_media_id")).isFalse();
        assertThat(saved.containsKey("audio")).isFalse();
        assertThat(saved.getString("level")).isEqualTo("A2");
        assertThat(saved.getInteger("revision")).isEqualTo(3);
        assertThat(mongoTemplate.getCollection("media_assets").countDocuments()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"revision\":0,\"title\":\"New\"}",
                "{\"revision\":1}",
                "{\"revision\":1,\"title\":\"  \"}",
                "{\"revision\":1,\"text\":\" \"}",
                "{\"revision\":1,\"skill\":\"SPEAKING\"}",
                "{\"revision\":1,\"level\":\"INVALID\"}",
                "{\"revision\":1,\"transcript\":\"Wrong for Reading\"}"
            })
    void patchRejectsInvalidRequestsWithoutChangingDraft(String body) {
        seedPassage("editable", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertThat(patch("editable", body, null, null, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(400);
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find()
                        .first()
                        .getInteger("revision"))
                .isEqualTo(1);
        verifyNoInteractions(storage);
    }

    @Test
    void patchUploadFailureLeavesOriginalReferenceAndRevision() {
        String id = createListeningForDetail();
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        doThrow(new MediaStorageUnavailableException("provider failed"))
                .when(storage)
                .upload(anyString(), any(), any(), any());
        assertError(patch(id, "{\"revision\":1}", MP3, "audio/mpeg", UserRole.ADMIN), 503, "MEDIA_STORAGE_UNAVAILABLE");
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(before);
    }

    @Test
    void patchConcurrentEditorsCannotOverwriteTheSameRevision() throws Exception {
        seedPassage("concurrent", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        doAnswer(invocation -> {
                    barrier.await(15, java.util.concurrent.TimeUnit.SECONDS);
                    return invocation.callRealMethod();
                })
                .when(passages)
                .updateDraft(any(), eq(1), eq(false));
        var first = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> patch("concurrent", "{\"revision\":1,\"title\":\"First\"}", null, null, UserRole.ADMIN));
        var second = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> patch("concurrent", "{\"revision\":1,\"title\":\"Second\"}", null, null, UserRole.ADMIN));
        assertThat(java.util.List.of(
                        first.get(25, java.util.concurrent.TimeUnit.SECONDS)
                                .getStatusCode()
                                .value(),
                        second.get(25, java.util.concurrent.TimeUnit.SECONDS)
                                .getStatusCode()
                                .value()))
                .containsExactlyInAnyOrder(200, 409);
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find()
                        .first()
                        .getInteger("revision"))
                .isEqualTo(2);
    }

    @Test
    void patchPublicationRaceRejectsWriteAndMayLeaveNewMediaUnreferenced() {
        String id = createListeningForDetail();
        String oldMediaId = mongoTemplate
                .getCollection("question_pool_passages")
                .find()
                .first()
                .getString("audio_media_id");
        doAnswer(invocation -> {
                    mongoTemplate
                            .getCollection("question_pool_passages")
                            .updateOne(
                                    new Document("passage_id", id),
                                    new Document("$set", new Document("status", "ACTIVE")));
                    return invocation.callRealMethod();
                })
                .when(passages)
                .updateDraft(any(), eq(1), eq(true));
        assertError(patch(id, "{\"revision\":1}", MP3, "audio/mpeg", UserRole.ADMIN), 409, "PASSAGE_UPDATE_CONFLICT");
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(saved.getString("status")).isEqualTo("ACTIVE");
        assertThat(saved.getString("audio_media_id")).isEqualTo(oldMediaId);
        assertThat(saved.getInteger("revision")).isEqualTo(1);
        assertThat(mongoTemplate.getCollection("media_assets").countDocuments()).isEqualTo(2);
    }

    @Test
    void patchRequiresManagerRoleAtHttpAndServiceBoundaries() {
        seedPassage("editable", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertError(
                patch("editable", "{\"revision\":1,\"title\":\"New\"}", null, null, null),
                401,
                "AUTHENTICATION_REQUIRED");
        assertError(
                patch("editable", "{\"revision\":1,\"title\":\"New\"}", null, null, UserRole.USER),
                403,
                "ACCESS_DENIED");
        var request = new UpdateQuestionPoolPassageRequest(1, null, null, "New", null, null);
        try {
            SecurityContextHolder.clearContext();
            assertThatThrownBy(() -> service.update("editable", request, null, null, null, 0))
                    .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            authenticate(UserRole.USER);
            assertThatThrownBy(() -> service.update("editable", request, null, null, null, 0))
                    .isInstanceOf(AccessDeniedException.class);
            authenticate(UserRole.CONTENT_MANAGER);
            assertThat(service.update("editable", request, null, null, null, 0).revision())
                    .isEqualTo(2);
            authenticate(UserRole.ADMIN);
            assertThat(service.update(
                                    "editable",
                                    new UpdateQuestionPoolPassageRequest(2, null, null, "Again", null, null),
                                    null,
                                    null,
                                    null,
                                    0)
                            .revision())
                    .isEqualTo(3);
        } finally {
            SecurityContextHolder.clearContext();
        }
        verifyNoInteractions(storage);
    }

    @Test
    void patchOversizedUploadReturns413() {
        seedPassage("editable", "LISTENING", "B1", "DRAFT", "Title", null, "Transcript", 0);
        byte[] oversized = new byte[70 * 1024];
        assertError(
                patch("editable", "{\"revision\":1}", oversized, "audio/mpeg", UserRole.ADMIN),
                413,
                "UPLOAD_TOO_LARGE");
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @EnumSource(
            value = UserRole.class,
            names = {"CONTENT_MANAGER", "ADMIN"})
    void deleteUnreferencedDraftRemovesOnlyThatPassage(UserRole role) {
        seedPassage("remove", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        seedPassage("keep", "READING", "B1", "DRAFT", "Other", "Other text", null, 0);
        mongoTemplate
                .getCollection("question_pool")
                .insertOne(new Document("question_id", "other-question")
                        .append("passage_id", "keep")
                        .append("status", "DRAFT"));
        var response = delete("remove", "revision=1", role);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        var data = json.readTree(response.getBody()).path("data");
        assertThat(data.path("passageId").asString()).isEqualTo("remove");
        assertThat(data.path("deleted").asBoolean()).isTrue();
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isEqualTo(1);
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find()
                        .first()
                        .getString("passage_id"))
                .isEqualTo("keep");
        assertThat(mongoTemplate.getCollection("question_pool").countDocuments())
                .isEqualTo(1);
        assertError(detail("remove", role), 404, "PASSAGE_NOT_FOUND");
        assertError(delete("remove", "revision=1", role), 404, "PASSAGE_NOT_FOUND");
        verifyNoInteractions(storage);
        assertNoLearnerWrites();
    }

    @Test
    void deleteListeningDraftKeepsMediaAndExistingLearnerSnapshots() {
        String id = createListeningForDetail();
        var originalMedia = mongoTemplate.getCollection("media_assets").find().first();
        Document snapshot = new Document("_id", "immutable-snapshot")
                .append("passage", new Document("passage_id", id).append("text", "Frozen snapshot content"));
        Document path = new Document("_id", "immutable-path").append("status", "COMPLETED");
        mongoTemplate.getCollection("learning_path_questions").insertOne(snapshot);
        mongoTemplate.getCollection("learning_paths").insertOne(path);
        clearInvocations(storage);
        assertThat(delete(id, "revision=1", UserRole.ADMIN).getStatusCode().value())
                .isEqualTo(200);
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isZero();
        assertThat(mongoTemplate.getCollection("media_assets").find().first()).isEqualTo(originalMedia);
        assertThat(mongoTemplate.getCollection("learning_path_questions").find().first())
                .isEqualTo(snapshot);
        assertThat(mongoTemplate.getCollection("learning_paths").find().first()).isEqualTo(path);
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "ACTIVE", "RETIRED", "MISSING"})
    void deleteRejectsEveryQuestionReferenceRegardlessOfStatusOrClassification(String state) {
        seedPassage("referenced", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        Document question = new Document("question_id", "reference").append("passage_id", "referenced");
        if (!state.equals("MISSING")) question.append("status", state);
        mongoTemplate.getCollection("question_pool").insertOne(question);
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        assertError(delete("referenced", "revision=1", UserRole.ADMIN), 409, "PASSAGE_DELETE_CONFLICT");
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(before);
        assertThat(mongoTemplate.getCollection("question_pool").find().first()).isEqualTo(question);
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "RETIRED"})
    void deleteRejectsNonDraftPassages(String state) {
        seedPassage("published", "READING", "B1", state, "Title", "Text", null, 0);
        assertError(delete("published", "revision=1", UserRole.ADMIN), 409, "PASSAGE_DELETE_CONFLICT");
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isEqualTo(1);
    }

    @Test
    void deleteRejectsStaleRevisionAndLooksUpPassageIdRatherThanMongoId() {
        seedPassage("internal", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        mongoTemplate
                .getCollection("question_pool_passages")
                .updateOne(
                        new Document("_id", "internal"), new Document("$set", new Document("passage_id", "external")));
        assertError(delete("external", "revision=2", UserRole.ADMIN), 409, "PASSAGE_DELETE_CONFLICT");
        assertError(delete("internal", "revision=1", UserRole.ADMIN), 404, "PASSAGE_NOT_FOUND");
        assertError(delete("missing", "revision=1", UserRole.ADMIN), 404, "PASSAGE_NOT_FOUND");
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isEqualTo(1);
        assertThat(delete("external", "revision=1", UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "revision=", "revision=0", "revision=-1", "revision=abc", "revision=2147483648"})
    void deleteRejectsMissingOrInvalidRevision(String query) {
        seedPassage("valid", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertError(delete("valid", query, UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isEqualTo(1);
    }

    @Test
    void deleteRejectsBlankAndOverlongPassageIds() {
        assertError(delete(" ", "revision=1", UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertError(delete("x".repeat(101), "revision=1", UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
    }

    @Test
    void deleteRequiresManagerAuthorityAtHttpAndServiceBoundaries() {
        seedPassage("first", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        seedPassage("second", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertError(delete("first", "revision=1", null), 401, "AUTHENTICATION_REQUIRED");
        assertError(delete("first", "revision=1", UserRole.USER), 403, "ACCESS_DENIED");
        assertError(delete("missing", "revision=1", UserRole.USER), 403, "ACCESS_DENIED");
        try {
            SecurityContextHolder.clearContext();
            assertThatThrownBy(() -> service.delete("first", 1))
                    .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            authenticate(UserRole.USER);
            assertThatThrownBy(() -> service.delete("first", 1)).isInstanceOf(AccessDeniedException.class);
            authenticate(UserRole.CONTENT_MANAGER);
            assertThat(service.delete("first", 1).deleted()).isTrue();
            authenticate(UserRole.ADMIN);
            assertThat(service.delete("second", 1).deleted()).isTrue();
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isZero();
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "RETIRED", "EDITED"})
    void deleteConditionalWritePreservesConcurrentPublicationOrEdit(String state) {
        seedPassage("race", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        doAnswer(invocation -> {
                    Document change = state.equals("EDITED")
                            ? new Document("revision", 2).append("title", "New content")
                            : new Document("status", state);
                    mongoTemplate
                            .getCollection("question_pool_passages")
                            .updateOne(new Document("passage_id", "race"), new Document("$set", change));
                    return invocation.callRealMethod();
                })
                .when(passages)
                .deleteDraft("race", 1);
        assertError(delete("race", "revision=1", UserRole.ADMIN), 409, "PASSAGE_DELETE_CONFLICT");
        var remaining =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(remaining).isNotNull();
        if (state.equals("EDITED")) {
            assertThat(remaining.getInteger("revision")).isEqualTo(2);
            assertThat(remaining.getString("title")).isEqualTo("New content");
        } else assertThat(remaining.getString("status")).isEqualTo(state);
    }

    @Test
    void concurrentDeletesReturnOnlyOneSuccess() throws Exception {
        seedPassage("race", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        doAnswer(invocation -> {
                    barrier.await(15, java.util.concurrent.TimeUnit.SECONDS);
                    return invocation.callRealMethod();
                })
                .when(passages)
                .deleteDraft("race", 1);
        var first =
                java.util.concurrent.CompletableFuture.supplyAsync(() -> delete("race", "revision=1", UserRole.ADMIN));
        var second =
                java.util.concurrent.CompletableFuture.supplyAsync(() -> delete("race", "revision=1", UserRole.ADMIN));
        assertThat(java.util.List.of(
                        first.get(25, java.util.concurrent.TimeUnit.SECONDS)
                                .getStatusCode()
                                .value(),
                        second.get(25, java.util.concurrent.TimeUnit.SECONDS)
                                .getStatusCode()
                                .value()))
                .containsExactlyInAnyOrder(200, 409);
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isZero();
    }

    @Test
    void deleteDatabaseFailurePreservesPassageAndReturns503() {
        seedPassage("failure", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        doThrow(new DataAccessResourceFailureException("private database diagnostic"))
                .when(passages)
                .deleteDraft("failure", 1);
        var response = delete("failure", "revision=1", UserRole.ADMIN);
        assertError(response, 503, "PASSAGE_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("private database diagnostic");
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isEqualTo(1);
        verifyNoInteractions(storage);
    }

    private ResponseEntity<String> delete(String id, String query, UserRole role) {
        java.net.URI uri = org.springframework.web.util.UriComponentsBuilder.fromUriString(
                        "http://localhost:" + port + BASE)
                .path("/{passageId}")
                .query(query)
                .encode()
                .buildAndExpand(id)
                .toUri();
        try {
            return restTemplate.exchange(uri, HttpMethod.DELETE, new HttpEntity<>(authHeaders(role)), String.class);
        } catch (org.springframework.web.client.HttpStatusCodeException exception) {
            return new ResponseEntity<>(
                    exception.getResponseBodyAsString(), exception.getResponseHeaders(), exception.getStatusCode());
        }
    }

    private ResponseEntity<String> patch(String id, String metadata, byte[] audio, String type, UserRole role) {
        java.net.URI uri = org.springframework.web.util.UriComponentsBuilder.fromUriString(
                        "http://localhost:" + port + BASE)
                .path("/{passageId}")
                .encode()
                .buildAndExpand(id)
                .toUri();
        return multipart(HttpMethod.PATCH, uri, metadata, audio, type, role);
    }

    private String createListeningForDetail() {
        var created = post(LISTENING, MP3, "audio/mpeg", UserRole.ADMIN);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        return json.readTree(created.getBody()).path("data").path("passageId").asString();
    }

    private ResponseEntity<String> detail(String id, UserRole role) {
        java.net.URI uri = org.springframework.web.util.UriComponentsBuilder.fromUriString(
                        "http://localhost:" + port + BASE)
                .path("/{passageId}")
                .encode()
                .buildAndExpand(id)
                .toUri();
        try {
            return restTemplate.exchange(uri, HttpMethod.GET, new HttpEntity<>(authHeaders(role)), String.class);
        } catch (org.springframework.web.client.HttpStatusCodeException exception) {
            return new ResponseEntity<>(
                    exception.getResponseBodyAsString(), exception.getResponseHeaders(), exception.getStatusCode());
        }
    }

    @Test
    void listCountersStayGlobalAcrossEveryFilterPaginationAndNoMatches() {
        seedPassage("draft-reading", "READING", "B1", "DRAFT", "Bus notice", "Text", null, 0);
        seedPassage("draft-listening", "LISTENING", "A2", "DRAFT", "Other title", null, "Transcript", 1);
        seedPassage("active-reading", "READING", "A1", "ACTIVE", "Other title", "Text", null, 2);
        seedPassage("active-listening", "LISTENING", "B1", "ACTIVE", "Bus announcement", null, "Transcript", 3);
        seedPassage("retired-reading", "READING", "C1", "RETIRED", "Other title", "Text", null, 4);
        seedPassage("retired-listening", "LISTENING", "B2", "RETIRED", "Other title", null, "Transcript", 5);
        for (String query : new String[] {
            "",
            "keyword=bus",
            "skill=LISTENING",
            "level=B1",
            "status=DRAFT",
            "status=ACTIVE",
            "status=RETIRED",
            "size=1&page=1",
            "size=1&page=99",
            "keyword=no-matches",
            "keyword=bus&skill=LISTENING&level=B1&status=ACTIVE&size=1&page=0"
        }) {
            assertCounters(listData(query), 6, 2, 2, 2);
        }
        JsonNode filtered = listData("status=DRAFT&size=1");
        assertThat(filtered.path("totalElements").asInt()).isEqualTo(2);
        assertThat(filtered.path("items").size()).isEqualTo(1);
        assertThat(listData("keyword=no-matches").path("totalElements").asInt()).isZero();
        verifyNoInteractions(storage);
    }

    @Test
    void listCountersReturnZeroForStatesAbsentFromThePool() {
        seedPassage("only-active", "READING", "B1", "ACTIVE", "Title", "Text", null, 0);
        assertCounters(listData(""), 1, 0, 1, 0);
        JsonNode filtered = listData("status=DRAFT");
        assertThat(filtered.path("items").size()).isZero();
        assertCounters(filtered, 1, 0, 1, 0);
        verifyNoInteractions(storage);
    }

    @Test
    void listCountersReflectCreatesEditsAndDeletesOnRefetch() {
        assertCounters(listData(""), 0, 0, 0, 0);
        var created = post(READING, null, null, UserRole.ADMIN);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String id =
                json.readTree(created.getBody()).path("data").path("passageId").asString();
        assertCounters(listData(""), 1, 1, 0, 0);
        assertThat(patch(id, "{\"revision\":1,\"title\":\"Updated title\"}", null, null, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
        assertCounters(listData("keyword=no-matches"), 1, 1, 0, 0);
        assertThat(delete(id, "revision=2", UserRole.ADMIN).getStatusCode().value())
                .isEqualTo(200);
        assertCounters(listData(""), 0, 0, 0, 0);
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @EnumSource(
            value = UserRole.class,
            names = {"CONTENT_MANAGER", "ADMIN"})
    void readinessAcceptsUnreferencedReadingWithoutPublishingOrRecordingHumanApproval(UserRole role) {
        seedPassage("ready", "READING", "C2", "DRAFT", "Title", "Text", null, 0);
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        var response = readiness("ready", role);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        JsonNode data = json.readTree(response.getBody()).path("data");
        assertThat(data.path("revision").asInt()).isEqualTo(1);
        assertThat(data.path("status").asString()).isEqualTo("DRAFT");
        assertThat(data.path("structurallyValid").asBoolean()).isTrue();
        assertThat(data.path("referencingQuestionCount").asLong()).isZero();
        assertThat(data.path("blockers").size()).isZero();
        assertThat(data.path("warnings").size()).isZero();
        assertThat(data.path("requiredReviewChecks").size()).isEqualTo(2);
        assertThat(response.getBody()).doesNotContain("canPublish", "reviewedBy");
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(before);
        assertNoLearnerWrites();
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "RETIRED", "UNKNOWN"})
    void readinessReportsNonDraftAsContentBlockerRatherThanPublishingIt(String status) {
        seedPassage("not-draft", "READING", "B1", status, "Title", "Text", null, 0);
        JsonNode data = readinessData("not-draft");
        assertThat(issueCodes(data, "blockers")).containsExactly("PASSAGE_NOT_DRAFT");
        assertThat(data.path("structurallyValid").asBoolean()).isFalse();
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find()
                        .first()
                        .getString("status"))
                .isEqualTo(status);
    }

    @Test
    void readinessCollectsMissingFieldsAndReadsMalformedImportedClassificationsWithoutMappingFailure() {
        seedPassage("malformed", "UNKNOWN", "B9", "DRAFT", " ", null, null, 0);
        setAudio("malformed", new Document("revision", 0));
        JsonNode data = readinessData("malformed");
        assertThat(issueCodes(data, "blockers"))
                .contains("INVALID_SKILL", "INVALID_LEVEL", "TITLE_REQUIRED", "INVALID_REVISION");
        setAudio(
                "malformed",
                new Document("skill", 123)
                        .append("level", new Document("bad", true))
                        .append("title", java.util.List.of("wrong type"))
                        .append("revision", "one"));
        data = readinessData("malformed");
        assertThat(issueCodes(data, "blockers"))
                .contains(
                        "INVALID_STORED_FIELD", "INVALID_SKILL", "INVALID_LEVEL", "TITLE_REQUIRED", "INVALID_REVISION");
        assertThat(data.path("revision").isNull()).isTrue();
    }

    @Test
    void readinessRejectsMissingAndOversizedReadingContentAndListeningFieldsOnReading() {
        seedPassage("reading-check", "READING", "B1", "DRAFT", "Title", " ", null, 0);
        assertThat(issueCodes(readinessData("reading-check"), "blockers")).contains("READING_TEXT_REQUIRED");
        setAudio(
                "reading-check",
                new Document("title", "x".repeat(201))
                        .append("text", "x".repeat(50001))
                        .append("transcript", "Not Reading")
                        .append("audio", new Document("url", "/old.mp3")));
        var data = readinessData("reading-check");
        assertThat(issueCodes(data, "blockers")).contains("CONTENT_TOO_LONG", "READING_HAS_LISTENING_CONTENT");
        assertThat(data.path("structurallyValid").asBoolean()).isFalse();
        verifyNoInteractions(storage);
    }

    @Test
    void readinessCollectsListeningTranscriptAudioAndWrongContentErrors() {
        seedPassage("listening-check", "LISTENING", "B1", "DRAFT", "Title", "Wrong text", " ", 0);
        JsonNode data = readinessData("listening-check");
        assertThat(issueCodes(data, "blockers"))
                .containsExactly("TRANSCRIPT_REQUIRED", "LISTENING_HAS_READING_TEXT", "AUDIO_MISSING");
        assertThat(data.path("requiredReviewChecks").size()).isEqualTo(4);
        setAudio("listening-check", new Document("transcript", "x".repeat(50001)));
        assertThat(issueCodes(readinessData("listening-check"), "blockers")).contains("CONTENT_TOO_LONG");
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/learning-path-audio/legacy.mp3",
                "https://audio.example.test/a.mp3",
                "http://audio.example.test/a.wav"
            })
    void readinessWarnsThatLegacyAudioRequiresHumanPlaybackReviewWithoutFetchingUrls(String url) {
        seedPassage("legacy-ready", "LISTENING", "B1", "DRAFT", "Title", null, "Transcript", 0);
        setAudio("legacy-ready", new Document("audio", new Document("url", url)));
        var data = readinessData("legacy-ready");
        assertThat(data.path("structurallyValid").asBoolean()).isTrue();
        assertThat(issueCodes(data, "warnings")).containsExactly("LEGACY_AUDIO_PLAYBACK_UNVERIFIED");
        assertThat(issueCodes(data, "blockers")).isEmpty();
        verifyNoInteractions(storage);
        assertNoLearnerWrites();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "javascript:alert(1)",
                "file:///tmp/recording.mp3",
                "//audio.example.test/a.mp3",
                "https://user:secret@audio.example.test/a.mp3",
                "broken audio URL"
            })
    void readinessRejectsMalformedLegacyAudioLocations(String url) {
        seedPassage("bad-url", "LISTENING", "B1", "DRAFT", "Title", null, "Transcript", 0);
        setAudio("bad-url", new Document("audio", new Document("url", url)));
        assertThat(issueCodes(readinessData("bad-url"), "blockers")).containsExactly("AUDIO_URL_INVALID");
        verifyNoInteractions(storage);
    }

    @Test
    void readinessAcceptsManagedAudioWithoutPersistingDeliveryUrl() {
        String id = createListeningForDetail();
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        var mediaBefore = mongoTemplate.getCollection("media_assets").find().first();
        when(storage.privateDownloadUrl(any(), any()))
                .thenReturn(java.net.URI.create("https://media.example.test/play.mp3?private=value"));
        clearInvocations(storage);
        var first = readinessData(id);
        var second = readinessData(id);
        assertThat(issueCodes(first, "blockers")).isEmpty();
        assertThat(first.path("structurallyValid").asBoolean()).isTrue();
        assertThat(first.path("requiredReviewChecks").size()).isEqualTo(4);
        assertThat(first.path("revision")).isEqualTo(second.path("revision"));
        assertThat(first.toString()).doesNotContain("private=value", "https://media", "audioMediaId");
        verify(storage, times(2)).privateDownloadUrl(any(), any());
        verify(storage, never()).upload(anyString(), any(), any(), any());
        verify(storage, never()).destroy(any());
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(before);
        assertThat(mongoTemplate.getCollection("media_assets").find().first()).isEqualTo(mediaBefore);
        assertNoLearnerWrites();
    }

    @Test
    void readinessMissingManagedAudioIsBlockerAndNeverFallsBackToLegacy() {
        seedPassage("missing-media", "LISTENING", "B1", "DRAFT", "Title", null, "Transcript", 0);
        setAudio(
                "missing-media",
                new Document("audio_media_id", "missing-media-id").append("audio", new Document("url", "/legacy.mp3")));
        assertThat(issueCodes(readinessData("missing-media"), "blockers")).containsExactly("AUDIO_MEDIA_NOT_FOUND");
        verifyNoInteractions(storage);
    }

    @Test
    void readinessInvalidMediaDeliveryAndWrongMediaTypeAreContentBlockers() {
        String id = createListeningForDetail();
        mongoTemplate
                .getCollection("media_assets")
                .updateMany(new Document(), new Document("$set", new Document("content_type", "image/png")));
        when(storage.privateDownloadUrl(any(), any())).thenReturn(java.net.URI.create("javascript:alert(1)"));
        assertThat(issueCodes(readinessData(id), "blockers"))
                .contains("AUDIO_DELIVERY_URL_INVALID", "AUDIO_CONTENT_TYPE_INVALID");
    }

    @Test
    void readinessReportsProviderAndDatabaseFailuresAs503WithoutLeakingDiagnostics() {
        String id = createListeningForDetail();
        doThrow(new MediaStorageUnavailableException("private provider diagnostic"))
                .when(storage)
                .privateDownloadUrl(any(), any());
        var response = readiness(id, UserRole.ADMIN);
        assertError(response, 503, "MEDIA_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("private provider diagnostic", "AUDIO_MEDIA_NOT_FOUND");
        doThrow(new DataAccessResourceFailureException("private database diagnostic"))
                .when(passages)
                .findReadinessSource("database-error");
        response = readiness("database-error", UserRole.ADMIN);
        assertError(response, 503, "PASSAGE_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("private database diagnostic");
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "ACTIVE", "RETIRED"})
    void readinessChecksAllReferencingQuestionClassificationsWithoutChangingQuestions(String state) {
        seedPassage("references", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        var collection = mongoTemplate.getCollection("question_pool");
        collection.insertMany(java.util.List.of(
                new Document("question_id", "match")
                        .append("passage_id", "references")
                        .append("skill", "READING")
                        .append("level", "B1")
                        .append("status", state),
                new Document("question_id", "wrong-skill")
                        .append("passage_id", "references")
                        .append("skill", "LISTENING")
                        .append("level", "B1")
                        .append("status", state),
                new Document("question_id", "missing-level")
                        .append("passage_id", "references")
                        .append("skill", "READING")
                        .append("status", state),
                new Document("question_id", "array-skill")
                        .append("passage_id", "references")
                        .append("skill", java.util.List.of("READING"))
                        .append("level", "B1")
                        .append("status", state),
                new Document("question_id", "array-level")
                        .append("passage_id", "references")
                        .append("skill", "READING")
                        .append("level", java.util.List.of("B1"))
                        .append("status", state),
                new Document("question_id", "unrelated")
                        .append("passage_id", "another")
                        .append("skill", "LISTENING")));
        var before = collection.find().into(new java.util.ArrayList<>());
        var data = readinessData("references");
        assertThat(data.path("referencingQuestionCount").asLong()).isEqualTo(5);
        assertThat(data.path("incompatibleQuestionCount").asLong()).isEqualTo(4);
        assertThat(issueCodes(data, "blockers")).containsExactly("INCOMPATIBLE_QUESTION_REFERENCES");
        assertThat(collection.find().into(new java.util.ArrayList<>())).isEqualTo(before);
    }

    @Test
    void readinessRefetchUsesCurrentRevisionAndNeverCachesPreviousSuccess() {
        seedPassage("refetch", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertThat(readinessData("refetch").path("structurallyValid").asBoolean())
                .isTrue();
        setAudio("refetch", new Document("text", " ").append("revision", 2));
        var data = readinessData("refetch");
        assertThat(data.path("revision").asInt()).isEqualTo(2);
        assertThat(data.path("structurallyValid").asBoolean()).isFalse();
        assertThat(issueCodes(data, "blockers")).contains("READING_TEXT_REQUIRED");
    }

    @Test
    void readinessAllowsOneMatchingDraftQuestionWithoutRequiringThirtyActiveQuestions() {
        seedPassage("one-question", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        mongoTemplate
                .getCollection("question_pool")
                .insertOne(new Document("question_id", "only-one")
                        .append("passage_id", "one-question")
                        .append("skill", "READING")
                        .append("level", "B1")
                        .append("status", "DRAFT"));
        var data = readinessData("one-question");
        assertThat(data.path("structurallyValid").asBoolean()).isTrue();
        assertThat(data.path("referencingQuestionCount").asLong()).isEqualTo(1);
        assertThat(data.path("incompatibleQuestionCount").asLong()).isZero();
    }

    @Test
    void readinessEnforcesHttpAndServiceProxyRolesBeforeLookupOrMedia() {
        assertError(readiness("missing", null), 401, "AUTHENTICATION_REQUIRED");
        assertError(readiness("missing", UserRole.USER), 403, "ACCESS_DENIED");
        verify(passages, never()).findReadinessSource(anyString());
        assertThat(AopUtils.isAopProxy(readinessService)).isTrue();
        try {
            SecurityContextHolder.clearContext();
            assertThatThrownBy(() -> readinessService.check("missing"))
                    .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            authenticate(UserRole.USER);
            assertThatThrownBy(() -> readinessService.check("missing")).isInstanceOf(AccessDeniedException.class);
            for (UserRole role : java.util.List.of(UserRole.CONTENT_MANAGER, UserRole.ADMIN)) {
                authenticate(role);
                assertThatThrownBy(() -> readinessService.check("missing"))
                        .isInstanceOf(
                                fit.iuh.engolearn.learningpath.exception.QuestionPoolPassageNotFoundException.class);
            }
        } finally {
            SecurityContextHolder.clearContext();
        }
        verifyNoInteractions(storage);
    }

    @Test
    void readinessValidatesIdAndReturns404ForMissingPassage() {
        assertError(readiness(" ", UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertError(readiness("x".repeat(101), UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertError(readiness("missing", UserRole.ADMIN), 404, "PASSAGE_NOT_FOUND");
    }

    private JsonNode readinessData(String id) {
        var response = readiness(id, UserRole.ADMIN);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return json.readTree(response.getBody()).path("data");
    }

    private java.util.List<String> issueCodes(JsonNode data, String field) {
        java.util.List<String> codes = new java.util.ArrayList<>();
        for (JsonNode issue : data.path(field)) codes.add(issue.path("code").asString());
        return codes;
    }

    private ResponseEntity<String> readiness(String id, UserRole role) {
        java.net.URI uri = org.springframework.web.util.UriComponentsBuilder.fromUriString(
                        "http://localhost:" + port + BASE)
                .path("/{passageId}/readiness")
                .encode()
                .buildAndExpand(id)
                .toUri();
        try {
            return restTemplate.exchange(uri, HttpMethod.GET, new HttpEntity<>(authHeaders(role)), String.class);
        } catch (org.springframework.web.client.HttpStatusCodeException exception) {
            return new ResponseEntity<>(
                    exception.getResponseBodyAsString(), exception.getResponseHeaders(), exception.getStatusCode());
        }
    }

    @Test
    void listCountsQuestionReferencesInOneBatchForOnlyTheRequestedPageAcrossAllStates() {
        seedPassage("p1", "READING", "B1", "DRAFT", "Title one", "Text", null, 0);
        seedPassage("p2", "READING", "B1", "ACTIVE", "Title two", "Text", null, 1);
        seedPassage("p3", "READING", "B1", "RETIRED", "Title three", "Text", null, 2);
        var pool = mongoTemplate.getCollection("question_pool");
        for (String state : java.util.List.of("DRAFT", "ACTIVE", "RETIRED")) {
            pool.insertOne(new Document("question_id", state)
                    .append("passage_id", "p1")
                    .append("skill", "READING")
                    .append("level", "B1")
                    .append("status", state));
        }
        pool.insertOne(new Document("question_id", "incompatible")
                .append("passage_id", "p2")
                .append("skill", "LISTENING")
                .append("level", "A2")
                .append("status", "DRAFT"));
        pool.insertOne(new Document("question_id", "unrelated").append("passage_id", "outside-page"));
        mongoTemplate.getCollection("learning_path_questions").insertOne(new Document("passage_id", "p3"));
        var before = pool.find().into(new java.util.ArrayList<>());
        var first = listData("size=2");
        assertIds(first, "p3", "p2");
        assertThat(first.path("items").get(0).has("referencingQuestionCount")).isTrue();
        assertThat(first.path("items").get(0).path("referencingQuestionCount").asLong())
                .isZero();
        assertThat(first.path("items").get(1).path("referencingQuestionCount").asLong())
                .isEqualTo(1);
        verify(questions).countReferencesByPassageIds(java.util.Set.of("p3", "p2"));
        var second = listData("size=2&page=1");
        assertIds(second, "p1");
        assertThat(second.path("items").get(0).path("referencingQuestionCount").asLong())
                .isEqualTo(3);
        verify(questions).countReferencesByPassageIds(java.util.Set.of("p1"));
        verify(questions, never()).countPassageReferences(anyString());
        verify(questions, never()).countIncompatiblePassageReferences(anyString(), any(), any());
        assertThat(pool.find().into(new java.util.ArrayList<>())).isEqualTo(before);
        assertThat(mongoTemplate.getCollection("learning_path_questions").countDocuments())
                .isEqualTo(1);
        verifyNoInteractions(storage);
    }

    @Test
    void listQuestionReferenceCountRecomputesOnRefetchAndDoesNotFollowPassageFilters() {
        seedPassage("count-refetch", "READING", "B1", "DRAFT", "Bus notice", "Text", null, 0);
        String query = "keyword=bus&skill=READING&level=B1&status=DRAFT";
        assertThat(listData(query)
                        .path("items")
                        .get(0)
                        .path("referencingQuestionCount")
                        .asLong())
                .isZero();
        var pool = mongoTemplate.getCollection("question_pool");
        pool.insertOne(new Document("question_id", "one")
                .append("passage_id", "count-refetch")
                .append("skill", "LISTENING")
                .append("level", "A1")
                .append("status", "RETIRED"));
        assertThat(listData(query)
                        .path("items")
                        .get(0)
                        .path("referencingQuestionCount")
                        .asLong())
                .isEqualTo(1);
        pool.updateOne(new Document("question_id", "one"), new Document("$set", new Document("status", "ACTIVE")));
        assertThat(listData(query)
                        .path("items")
                        .get(0)
                        .path("referencingQuestionCount")
                        .asLong())
                .isEqualTo(1);
        pool.deleteOne(new Document("question_id", "one"));
        assertThat(listData(query)
                        .path("items")
                        .get(0)
                        .path("referencingQuestionCount")
                        .asLong())
                .isZero();
    }

    @Test
    void emptyAndOutOfRangePagesDoNotQueryQuestionReferenceCounts() {
        assertThat(listData("").path("items").size()).isZero();
        seedPassage("exists", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertThat(listData("keyword=missing").path("items").size()).isZero();
        assertThat(listData("page=10&size=1").path("items").size()).isZero();
        verify(questions, never()).countReferencesByPassageIds(anySet());
    }

    @Test
    void listReferenceCountDatabaseFailureReturns503InsteadOfInventingZeroCounts() {
        seedPassage("count-failure", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        doThrow(new DataAccessResourceFailureException("private reference database diagnostic"))
                .when(questions)
                .countReferencesByPassageIds(anySet());
        var response = list("", UserRole.ADMIN);
        assertError(response, 503, "PASSAGE_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("private reference database diagnostic");
    }

    @ParameterizedTest
    @EnumSource(
            value = UserRole.class,
            names = {"CONTENT_MANAGER", "ADMIN"})
    void publishesReadingWithoutQuestionsAndAtomicallyRecordsRevisionBoundTrustedReview(UserRole role) {
        seedPassage("publish-reading", "READING", "C2", "DRAFT", "Title", "Text", null, 0);
        setAudio("publish-reading", new Document("extra_metadata", "preserve"));
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        var response = publish("publish-reading", READING_PUBLICATION, role);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode data = json.readTree(response.getBody()).path("data");
        assertThat(data.path("status").asString()).isEqualTo("ACTIVE");
        assertThat(data.path("revision").asInt()).isEqualTo(2);
        assertThat(data.path("reviewedRevision").asInt()).isEqualTo(1);
        assertThat(data.path("publishedBy").asString()).isEqualTo("passage-editor");
        assertThat(data.path("confirmedReviewChecks").size()).isEqualTo(2);
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(saved.getString("status")).isEqualTo("ACTIVE");
        assertThat(saved.getInteger("revision")).isEqualTo(2);
        assertThat(saved.get("created_at")).isEqualTo(before.get("created_at"));
        assertThat(saved.getString("created_by")).isEqualTo("another-editor");
        assertThat(saved.getString("updated_by")).isEqualTo("passage-editor");
        assertThat(saved.getString("extra_metadata")).isEqualTo("preserve");
        Document review = saved.get("publication_review", Document.class);
        assertThat(review.getInteger("source_revision")).isEqualTo(1);
        assertThat(review.getString("reviewed_by")).isEqualTo("passage-editor");
        assertThat(review.getDate("reviewed_at")).isEqualTo(saved.getDate("updated_at"));
        assertThat(review.getList("confirmed_checks", String.class))
                .containsExactly("LEVEL_APPROPRIATE", "CONTENT_SUPPORTS_INTENDED_QUESTIONS");
        assertThat(Instant.parse(data.path("publishedAt").asString()))
                .isEqualTo(review.getDate("reviewed_at").toInstant());
        assertCounters(listData("status=ACTIVE"), 1, 0, 1, 0);
        assertError(publish("publish-reading", READING_PUBLICATION, role), 409, "PASSAGE_PUBLISH_CONFLICT");
        assertError(
                patch("publish-reading", "{\"revision\":2,\"title\":\"Changed\"}", null, null, role),
                409,
                "PASSAGE_UPDATE_CONFLICT");
        assertError(delete("publish-reading", "revision=2", role), 409, "PASSAGE_DELETE_CONFLICT");
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(saved);
        verifyNoInteractions(storage);
        assertNoLearnerWrites();
    }

    @Test
    void publicationDoesNotPublishQuestionsOrChangeExistingLearnerSnapshots() {
        seedPassage("publish-linked", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        mongoTemplate
                .getCollection("question_pool")
                .insertOne(new Document("question_id", "one")
                        .append("passage_id", "publish-linked")
                        .append("skill", "READING")
                        .append("level", "B1")
                        .append("status", "DRAFT"));
        mongoTemplate
                .getCollection("learning_paths")
                .insertOne(new Document("_id", "existing-path").append("status", "ACTIVE"));
        mongoTemplate
                .getCollection("learning_path_questions")
                .insertOne(new Document("question_id", "snapshot")
                        .append("passage", new Document("title", "Old snapshot").append("revision", 1)));
        var question = mongoTemplate.getCollection("question_pool").find().first();
        var path = mongoTemplate.getCollection("learning_paths").find().first();
        var snapshot =
                mongoTemplate.getCollection("learning_path_questions").find().first();
        assertThat(publish("publish-linked", READING_PUBLICATION, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
        assertThat(mongoTemplate.getCollection("question_pool").find().first()).isEqualTo(question);
        assertThat(mongoTemplate.getCollection("learning_paths").find().first()).isEqualTo(path);
        assertThat(mongoTemplate.getCollection("learning_path_questions").find().first())
                .isEqualTo(snapshot);
    }

    @Test
    void publishesLegacyListeningOnlyWithAllHumanAudioChecksAndReturnsPlaybackWarning() {
        seedPassage("publish-legacy", "LISTENING", "B1", "DRAFT", "Title", null, "Transcript", 0);
        setAudio("publish-legacy", new Document("audio", new Document("url", "/learning-path-audio/legacy.mp3")));
        var missingChecks = publish("publish-legacy", READING_PUBLICATION, UserRole.ADMIN);
        assertError(missingChecks, 422, "PASSAGE_REVIEW_REQUIRED");
        assertThat(json.readTree(missingChecks.getBody())
                        .path("readiness")
                        .path("requiredReviewChecks")
                        .size())
                .isEqualTo(4);
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find()
                        .first()
                        .get("publication_review"))
                .isNull();
        var response = publish("publish-legacy", LISTENING_PUBLICATION, UserRole.ADMIN);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        var data = json.readTree(response.getBody()).path("data");
        assertThat(issueCodes(data, "warnings")).containsExactly("LEGACY_AUDIO_PLAYBACK_UNVERIFIED");
        assertThat(data.path("confirmedReviewChecks").size()).isEqualTo(4);
        verifyNoInteractions(storage);
    }

    @Test
    void publicationRechecksReadinessRatherThanTrustingAnEarlierSuccessfulCheck() {
        seedPassage("publish-recheck", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertThat(readinessData("publish-recheck").path("structurallyValid").asBoolean())
                .isTrue();
        setAudio("publish-recheck", new Document("text", " "));
        var response = publish("publish-recheck", READING_PUBLICATION, UserRole.ADMIN);
        assertError(response, 422, "PASSAGE_NOT_READY");
        assertThat(issueCodes(json.readTree(response.getBody()).path("readiness"), "blockers"))
                .contains("READING_TEXT_REQUIRED");
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find()
                        .first()
                        .getString("status"))
                .isEqualTo("DRAFT");
        verify(passages, never()).publishDraft(anyString(), anyInt(), any());
    }

    @Test
    void publicationRejectsNewlyAddedIncompatibleQuestionReferences() {
        seedPassage("publish-mismatch", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertThat(readinessData("publish-mismatch").path("structurallyValid").asBoolean())
                .isTrue();
        mongoTemplate
                .getCollection("question_pool")
                .insertOne(new Document("passage_id", "publish-mismatch")
                        .append("skill", "LISTENING")
                        .append("level", "A1"));
        var response = publish("publish-mismatch", READING_PUBLICATION, UserRole.ADMIN);
        assertError(response, 422, "PASSAGE_NOT_READY");
        assertThat(issueCodes(json.readTree(response.getBody()).path("readiness"), "blockers"))
                .contains("INCOMPATIBLE_QUESTION_REFERENCES");
        verify(passages, never()).publishDraft(anyString(), anyInt(), any());
    }

    @Test
    void publicationAcceptsReviewedManagedListeningWithoutUploadingOrPersistingDeliveryUrl() {
        String id = createListeningForDetail();
        when(storage.privateDownloadUrl(any(), any()))
                .thenReturn(java.net.URI.create("https://media.example.test/listening.mp3"));
        clearInvocations(storage);
        var response = publish(id, LISTENING_PUBLICATION, UserRole.ADMIN);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(saved.getString("status")).isEqualTo("ACTIVE");
        assertThat(saved.getInteger("revision")).isEqualTo(2);
        assertThat(saved.getString("audio_media_id")).isNotBlank();
        assertThat(saved.toJson()).doesNotContain("https://media.example.test/listening.mp3");
        assertThat(saved.get("publication_review", Document.class).getInteger("source_revision"))
                .isEqualTo(1);
        verify(storage, never()).upload(anyString(), any(), any(), any());
        verify(storage, never()).destroy(any());
        verify(passages).publishDraft(eq(id), eq(1), any());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "[]",
                "[\"LEVEL_APPROPRIATE\"]",
                "[\"LEVEL_APPROPRIATE\",\"CONTENT_SUPPORTS_INTENDED_QUESTIONS\",\"AUDIO_QUALITY_REVIEWED\"]"
            })
    void publicationRequiresExactlyTheChecksForTheCurrentPassage(String checks) {
        seedPassage("publish-confirm", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        assertError(
                publish("publish-confirm", "{\"revision\":1,\"confirmedReviewChecks\":" + checks + "}", UserRole.ADMIN),
                422,
                "PASSAGE_REVIEW_REQUIRED");
        verify(passages, never()).publishDraft(anyString(), anyInt(), any());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"revision\":0,\"confirmedReviewChecks\":[]}",
                "{\"revision\":-1,\"confirmedReviewChecks\":[]}",
                "{\"revision\":2147483648,\"confirmedReviewChecks\":[]}",
                "{\"revision\":1}",
                "{\"revision\":1,\"confirmedReviewChecks\":[\"UNKNOWN\"]}",
                "{\"revision\":1,\"confirmedReviewChecks\":[null]}",
                "invalid-json"
            })
    void publicationRejectsMalformedJsonRevisionAndReviewShape(String body) {
        assertError(publish("missing", body, UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        verify(passages, never()).publishDraft(anyString(), anyInt(), any());
    }

    @Test
    void publicationRequiresJsonAndValidIdAndUsesOpaquePassageId() {
        seedPassage("internal-publish", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        setAudio("internal-publish", new Document("passage_id", "external-publish"));
        assertError(publish(" ", READING_PUBLICATION, UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertError(publish("x".repeat(101), READING_PUBLICATION, UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertError(publish("internal-publish", READING_PUBLICATION, UserRole.ADMIN), 404, "PASSAGE_NOT_FOUND");
        var headers = authHeaders(UserRole.ADMIN);
        headers.setContentType(MediaType.TEXT_PLAIN);
        try {
            restTemplate.exchange(
                    "http://localhost:" + port + BASE + "/external-publish/publish",
                    HttpMethod.POST,
                    new HttpEntity<>(READING_PUBLICATION, headers),
                    String.class);
            fail("Expected unsupported media type");
        } catch (org.springframework.web.client.HttpStatusCodeException exception) {
            assertError(
                    new ResponseEntity<>(
                            exception.getResponseBodyAsString(),
                            exception.getResponseHeaders(),
                            exception.getStatusCode()),
                    415,
                    "UNSUPPORTED_MEDIA_TYPE");
            assertThat(exception.getResponseBodyAsString()).contains("application/json");
        }
        assertThat(publish("external-publish", READING_PUBLICATION, UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "RETIRED", "STALE", "EXHAUSTED"})
    void publicationRejectsStateRevisionConflictBeforeResolvingMedia(String state) {
        seedPassage(
                "publish-conflict",
                "LISTENING",
                "B1",
                state.equals("ACTIVE") || state.equals("RETIRED") ? state : "DRAFT",
                "Title",
                null,
                "Transcript",
                0);
        setAudio(
                "publish-conflict",
                new Document("audio_media_id", "missing-media")
                        .append(
                                "revision",
                                state.equals("STALE") ? 2 : state.equals("EXHAUSTED") ? Integer.MAX_VALUE : 1));
        String body = state.equals("EXHAUSTED")
                ? LISTENING_PUBLICATION.replace("\"revision\":1", "\"revision\":2147483647")
                : LISTENING_PUBLICATION;
        assertError(publish("publish-conflict", body, UserRole.ADMIN), 409, "PASSAGE_PUBLISH_CONFLICT");
        verifyNoInteractions(storage);
        verify(passages, never()).publishDraft(anyString(), anyInt(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"EDITED", "ACTIVE", "RETIRED", "DELETED"})
    void publicationConditionalWritePreservesConcurrentChanges(String state) {
        seedPassage("publish-race", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        doAnswer(invocation -> {
                    if (state.equals("DELETED"))
                        mongoTemplate
                                .getCollection("question_pool_passages")
                                .deleteOne(new Document("passage_id", "publish-race"));
                    else
                        setAudio(
                                "publish-race",
                                state.equals("EDITED")
                                        ? new Document("revision", 2).append("title", "Concurrent title")
                                        : new Document("status", state));
                    return invocation.callRealMethod();
                })
                .when(passages)
                .publishDraft(eq("publish-race"), eq(1), any());
        assertError(publish("publish-race", READING_PUBLICATION, UserRole.ADMIN), 409, "PASSAGE_PUBLISH_CONFLICT");
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        if (state.equals("DELETED")) assertThat(saved).isNull();
        else {
            assertThat(saved.get("publication_review")).isNull();
            if (state.equals("EDITED")) assertThat(saved.getString("title")).isEqualTo("Concurrent title");
            else assertThat(saved.getString("status")).isEqualTo(state);
        }
    }

    @Test
    void concurrentPublicationsHaveOneWinnerAndOneReviewRecord() throws Exception {
        seedPassage("publish-once", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        doAnswer(invocation -> {
                    barrier.await(15, java.util.concurrent.TimeUnit.SECONDS);
                    return invocation.callRealMethod();
                })
                .when(passages)
                .publishDraft(eq("publish-once"), eq(1), any());
        var first = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> publish("publish-once", READING_PUBLICATION, UserRole.ADMIN));
        var second = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> publish("publish-once", READING_PUBLICATION, UserRole.ADMIN));
        assertThat(java.util.List.of(
                        first.get(25, java.util.concurrent.TimeUnit.SECONDS)
                                .getStatusCode()
                                .value(),
                        second.get(25, java.util.concurrent.TimeUnit.SECONDS)
                                .getStatusCode()
                                .value()))
                .containsExactlyInAnyOrder(200, 409);
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        assertThat(saved.getInteger("revision")).isEqualTo(2);
        assertThat(saved.get("publication_review", Document.class).getInteger("source_revision"))
                .isEqualTo(1);
    }

    @Test
    void publicationHandlesDatabaseAndMediaOutagesWithoutRecordingApproval() {
        seedPassage("publish-db", "READING", "B1", "DRAFT", "Title", "Text", null, 0);
        doThrow(new DataAccessResourceFailureException("private publication diagnostic"))
                .when(passages)
                .publishDraft(eq("publish-db"), eq(1), any());
        var response = publish("publish-db", READING_PUBLICATION, UserRole.ADMIN);
        assertError(response, 503, "PASSAGE_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("private publication diagnostic");
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find(new Document("passage_id", "publish-db"))
                        .first()
                        .get("publication_review"))
                .isNull();
        String id = createListeningForDetail();
        doThrow(new MediaStorageUnavailableException("private provider diagnostic"))
                .when(storage)
                .privateDownloadUrl(any(), any());
        response = publish(id, LISTENING_PUBLICATION, UserRole.ADMIN);
        assertError(response, 503, "MEDIA_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("private provider diagnostic");
    }

    @Test
    void publicationEnforcesHttpAndProxyRolesAndAcceptsInheritedAdmin() {
        assertError(publish("missing", READING_PUBLICATION, null), 401, "AUTHENTICATION_REQUIRED");
        assertError(publish("missing", READING_PUBLICATION, UserRole.USER), 403, "ACCESS_DENIED");
        verify(passages, never()).findReadinessSource(anyString());
        var request = new PublishQuestionPoolPassageRequest(
                1,
                java.util.Set.of(
                        PassageReviewCheck.LEVEL_APPROPRIATE, PassageReviewCheck.CONTENT_SUPPORTS_INTENDED_QUESTIONS));
        try {
            SecurityContextHolder.clearContext();
            assertThatThrownBy(() -> service.publish("missing", request))
                    .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            authenticate(UserRole.USER);
            assertThatThrownBy(() -> service.publish("missing", request)).isInstanceOf(AccessDeniedException.class);
            for (UserRole role : java.util.List.of(UserRole.CONTENT_MANAGER, UserRole.ADMIN)) {
                seedPassage("service-" + role.name(), "READING", "B1", "DRAFT", "Title", "Text", null, 0);
                authenticate(role);
                assertThat(service.publish("service-" + role.name(), request)
                                .status()
                                .name())
                        .isEqualTo("ACTIVE");
            }
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = UserRole.class,
            names = {"CONTENT_MANAGER", "ADMIN"})
    void retirementPreservesContentReviewMediaAndLearnerDataAndUpdatesTrustedAudit(UserRole role) {
        seedPassage("retire", "LISTENING", "B1", "ACTIVE", "Title", null, "Transcript", 0);
        var review = new Document("source_revision", 1).append("reviewed_by", "original-reviewer");
        setAudio(
                "retire",
                new Document("audio_media_id", "existing-media")
                        .append("publication_review", review)
                        .append("extra_metadata", "preserve"));
        mongoTemplate
                .getCollection("media_assets")
                .insertOne(new Document("_id", "existing-media").append("status", "READY"));
        for (String state : java.util.List.of("DRAFT", "RETIRED")) {
            mongoTemplate
                    .getCollection("question_pool")
                    .insertOne(new Document("question_id", state)
                            .append("passage_id", "retire")
                            .append("status", state));
        }
        mongoTemplate
                .getCollection("question_pool")
                .insertOne(new Document("question_id", "other")
                        .append("passage_id", "other-passage")
                        .append("status", "ACTIVE"));
        mongoTemplate.getCollection("learning_paths").insertOne(new Document("_id", "existing").append("progress", 5));
        mongoTemplate
                .getCollection("learning_path_questions")
                .insertOne(new Document("question_id", "snapshot")
                        .append("passage", new Document("passage_id", "retire").append("audio", "old-audio")));
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        var unchanged = new java.util.HashMap<String, java.util.List<Document>>();
        for (String collection :
                java.util.List.of("question_pool", "learning_paths", "learning_path_questions", "media_assets")) {
            unchanged.put(
                    collection, mongoTemplate.getCollection(collection).find().into(new java.util.ArrayList<>()));
        }
        var response = retire("retire", "{\"revision\":1}", role);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        var data = json.readTree(response.getBody()).path("data");
        assertThat(data.path("passageId").asString()).isEqualTo("retire");
        assertThat(data.path("status").asString()).isEqualTo("RETIRED");
        assertThat(data.path("revision").asInt()).isEqualTo(2);
        assertThat(data.path("retiredBy").asString()).isEqualTo("passage-editor");
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        var expected = new Document(before)
                .append("status", "RETIRED")
                .append("revision", 2)
                .append("updated_by", "passage-editor")
                .append("updated_at", saved.get("updated_at"));
        assertThat(saved).isEqualTo(expected);
        assertThat(Instant.parse(data.path("retiredAt").asString()))
                .isEqualTo(saved.getDate("updated_at").toInstant());
        unchanged.forEach((collection, records) -> assertThat(
                        mongoTemplate.getCollection(collection).find().into(new java.util.ArrayList<>()))
                .isEqualTo(records));
        assertCounters(listData("status=RETIRED"), 1, 0, 0, 1);
        assertError(retire("retire", "{\"revision\":2}", role), 409, "PASSAGE_RETIRE_CONFLICT");
        assertError(
                patch("retire", "{\"revision\":2,\"title\":\"Changed\"}", null, null, role),
                409,
                "PASSAGE_UPDATE_CONFLICT");
        assertError(delete("retire", "revision=2", role), 409, "PASSAGE_DELETE_CONFLICT");
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(saved);
        verifyNoInteractions(storage);
    }

    @Test
    void retirementBlocksActiveReferencesWithCountAndDoesNotCascade() {
        seedPassage("linked", "READING", "B1", "ACTIVE", "Title", "Text", null, 0);
        for (int index = 0; index < 3; index++) {
            mongoTemplate
                    .getCollection("question_pool")
                    .insertOne(new Document("question_id", "q" + index)
                            .append("passage_id", "linked")
                            .append("status", index < 2 ? "ACTIVE" : "DRAFT"));
        }
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        var questionRecords =
                mongoTemplate.getCollection("question_pool").find().into(new java.util.ArrayList<>());
        var response = retire("linked", "{\"revision\":1}", UserRole.ADMIN);
        assertError(response, 409, "PASSAGE_ACTIVE_REFERENCES");
        assertThat(json.readTree(response.getBody()).path("activeQuestionCount").asLong())
                .isEqualTo(2);
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(before);
        assertThat(mongoTemplate.getCollection("question_pool").find().into(new java.util.ArrayList<>()))
                .isEqualTo(questionRecords);
        verify(passages, never()).retireActive(anyString(), anyInt(), anyString(), any());
    }

    @Test
    void retirementEnforcesHttpAndServiceProxyRoles() {
        assertError(retire("missing", "{\"revision\":1}", null), 401, "AUTHENTICATION_REQUIRED");
        assertError(retire("missing", "{\"revision\":1}", UserRole.USER), 403, "ACCESS_DENIED");
        verify(passages, never()).findReadinessSource(anyString());
        var request = new RetireQuestionPoolPassageRequest(1);
        try {
            SecurityContextHolder.clearContext();
            assertThatThrownBy(() -> service.retire("missing", request))
                    .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            authenticate(UserRole.USER);
            assertThatThrownBy(() -> service.retire("missing", request)).isInstanceOf(AccessDeniedException.class);
            for (UserRole role : java.util.List.of(UserRole.CONTENT_MANAGER, UserRole.ADMIN)) {
                seedPassage("retire-" + role, "READING", "B1", "ACTIVE", "Title", "Text", null, 0);
                authenticate(role);
                assertThat(service.retire("retire-" + role, request).status().name())
                        .isEqualTo("RETIRED");
            }
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"revision\":null}",
                "{\"revision\":0}",
                "{\"revision\":-1}",
                "{\"revision\":2147483648}",
                "{",
                ""
            })
    void retirementRejectsMalformedBody(String body) {
        assertError(retire("missing", body, UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        verify(passages, never()).retireActive(anyString(), anyInt(), anyString(), any());
    }

    @Test
    void retirementValidatesIdsAndUsesPublicPassageId() {
        assertError(retire(" ", "{\"revision\":1}", UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertError(retire("x".repeat(101), "{\"revision\":1}", UserRole.ADMIN), 400, "INVALID_PASSAGE_REQUEST");
        assertError(retire("missing", "{\"revision\":1}", UserRole.ADMIN), 404, "PASSAGE_NOT_FOUND");
        seedPassage("internal", "READING", "B1", "ACTIVE", "Title", "Text", null, 0);
        setAudio("internal", new Document("passage_id", "public-id"));
        assertError(retire("internal", "{\"revision\":1}", UserRole.ADMIN), 404, "PASSAGE_NOT_FOUND");
        assertThat(retire("public-id", "{\"revision\":1}", UserRole.ADMIN)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "RETIRED", "STALE", "EXHAUSTED"})
    void retirementRejectsStateOrRevisionConflictBeforeReferenceQuery(String state) {
        seedPassage(
                "conflict",
                "READING",
                "B1",
                state.equals("DRAFT") || state.equals("RETIRED") ? state : "ACTIVE",
                "Title",
                "Text",
                null,
                0);
        if (state.equals("EXHAUSTED")) setAudio("conflict", new Document("revision", Integer.MAX_VALUE));
        String body = "{\"revision\":" + (state.equals("EXHAUSTED") ? Integer.MAX_VALUE : state.equals("STALE") ? 2 : 1)
                + "}";
        assertError(retire("conflict", body, UserRole.ADMIN), 409, "PASSAGE_RETIRE_CONFLICT");
        verify(questions, never()).countActivePassageReferences(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"RETIRED", "EDITED", "DELETED"})
    void retirementConditionalWritePreservesConcurrentChanges(String change) {
        seedPassage("race", "READING", "B1", "ACTIVE", "Title", "Text", null, 0);
        doAnswer(invocation -> {
                    if (change.equals("DELETED"))
                        mongoTemplate.getCollection("question_pool_passages").deleteOne(new Document("_id", "race"));
                    else
                        setAudio(
                                "race",
                                change.equals("EDITED")
                                        ? new Document("revision", 2)
                                        : new Document("status", "RETIRED"));
                    return invocation.callRealMethod();
                })
                .when(passages)
                .retireActive(eq("race"), eq(1), anyString(), any());
        assertError(retire("race", "{\"revision\":1}", UserRole.ADMIN), 409, "PASSAGE_RETIRE_CONFLICT");
        var saved = mongoTemplate.getCollection("question_pool_passages").find().first();
        if (change.equals("DELETED")) assertThat(saved).isNull();
        else {
            assertThat(saved.get("updated_by")).isNull();
            assertThat(saved.getInteger("revision")).isEqualTo(change.equals("EDITED") ? 2 : 1);
        }
    }

    @Test
    void concurrentRetirementsHaveOneWinner() throws Exception {
        seedPassage("retire-once", "READING", "B1", "ACTIVE", "Title", "Text", null, 0);
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        doAnswer(invocation -> {
                    barrier.await(15, java.util.concurrent.TimeUnit.SECONDS);
                    return invocation.callRealMethod();
                })
                .when(passages)
                .retireActive(eq("retire-once"), eq(1), anyString(), any());
        var first = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> retire("retire-once", "{\"revision\":1}", UserRole.ADMIN));
        var second = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> retire("retire-once", "{\"revision\":1}", UserRole.ADMIN));
        assertThat(java.util.List.of(
                        first.get(25, java.util.concurrent.TimeUnit.SECONDS)
                                .getStatusCode()
                                .value(),
                        second.get(25, java.util.concurrent.TimeUnit.SECONDS)
                                .getStatusCode()
                                .value()))
                .containsExactlyInAnyOrder(200, 409);
        assertThat(mongoTemplate
                        .getCollection("question_pool_passages")
                        .find()
                        .first()
                        .getInteger("revision"))
                .isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"references", "write"})
    void retirementStorageFailureDoesNotReportSuccess(String stage) {
        seedPassage("outage", "READING", "B1", "ACTIVE", "Title", "Text", null, 0);
        var before =
                mongoTemplate.getCollection("question_pool_passages").find().first();
        if (stage.equals("references"))
            doThrow(new DataAccessResourceFailureException("private diagnostic"))
                    .when(questions)
                    .countActivePassageReferences("outage");
        else
            doThrow(new DataAccessResourceFailureException("private diagnostic"))
                    .when(passages)
                    .retireActive(eq("outage"), eq(1), anyString(), any());
        var response = retire("outage", "{\"revision\":1}", UserRole.ADMIN);
        assertError(response, 503, "PASSAGE_STORAGE_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("private diagnostic");
        assertThat(mongoTemplate.getCollection("question_pool_passages").find().first())
                .isEqualTo(before);
    }

    @Test
    void retirementRequiresJsonContentType() {
        var headers = authHeaders(UserRole.ADMIN);
        headers.setContentType(MediaType.TEXT_PLAIN);
        try {
            var response = restTemplate.exchange(
                    "http://localhost:" + port + BASE + "/one/retire",
                    HttpMethod.POST,
                    new HttpEntity<>("{\"revision\":1}", headers),
                    String.class);
            assertError(response, 415, "UNSUPPORTED_MEDIA_TYPE");
        } catch (org.springframework.web.client.HttpStatusCodeException exception) {
            assertError(
                    new ResponseEntity<>(
                            exception.getResponseBodyAsString(),
                            exception.getResponseHeaders(),
                            exception.getStatusCode()),
                    415,
                    "UNSUPPORTED_MEDIA_TYPE");
        }
    }

    private ResponseEntity<String> retire(String id, String body, UserRole role) {
        return passageTransition(id, "retire", body, role);
    }

    private ResponseEntity<String> publish(String id, String body, UserRole role) {
        return passageTransition(id, "publish", body, role);
    }

    private ResponseEntity<String> passageTransition(String id, String operation, String body, UserRole role) {
        java.net.URI uri = org.springframework.web.util.UriComponentsBuilder.fromUriString(
                        "http://localhost:" + port + BASE)
                .path("/{passageId}/" + operation)
                .encode()
                .buildAndExpand(id)
                .toUri();
        var headers = authHeaders(role);
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            return restTemplate.exchange(uri, HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
        } catch (org.springframework.web.client.HttpStatusCodeException exception) {
            return new ResponseEntity<>(
                    exception.getResponseBodyAsString(), exception.getResponseHeaders(), exception.getStatusCode());
        }
    }

    private void assertCounters(JsonNode data, long total, long draft, long active, long retired) {
        JsonNode counters = data.path("counters");
        assertThat(counters.isObject()).isTrue();
        for (String field : new String[] {"total", "draft", "active", "retired"}) {
            assertThat(counters.has(field)).as(field).isTrue();
        }
        assertThat(counters.path("total").asLong()).isEqualTo(total);
        assertThat(counters.path("draft").asLong()).isEqualTo(draft);
        assertThat(counters.path("active").asLong()).isEqualTo(active);
        assertThat(counters.path("retired").asLong()).isEqualTo(retired);
    }

    private void seedPassage(
            String id,
            String skill,
            String level,
            String status,
            String title,
            String text,
            String transcript,
            int minute) {
        Instant created = Instant.parse("2026-11-25T00:00:00Z");
        mongoTemplate
                .getCollection("question_pool_passages")
                .insertOne(new Document("_id", id)
                        .append("passage_id", id)
                        .append("skill", skill)
                        .append("level", level)
                        .append("status", status)
                        .append("title", title)
                        .append("text", text)
                        .append("transcript", transcript)
                        .append("revision", 1)
                        .append("created_by", "another-editor")
                        .append("created_at", Date.from(created))
                        .append("updated_at", Date.from(created.plusSeconds(minute * 60L))));
    }

    private void setAudio(String id, Document fields) {
        mongoTemplate
                .getCollection("question_pool_passages")
                .updateOne(new Document("_id", id), new Document("$set", fields));
    }

    private JsonNode listData(String query) {
        var response = list(query, UserRole.ADMIN);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return json.readTree(response.getBody()).path("data");
    }

    private void assertIds(JsonNode data, String... ids) {
        java.util.List<String> actual = new java.util.ArrayList<>();
        for (JsonNode item : data.path("items"))
            actual.add(item.path("passageId").asString());
        assertThat(actual).containsExactly(ids);
    }

    private ResponseEntity<String> list(String query, UserRole role) {
        java.net.URI uri = org.springframework.web.util.UriComponentsBuilder.fromUriString(
                        "http://localhost:" + port + BASE)
                .query(query)
                .build()
                .encode()
                .toUri();
        try {
            return restTemplate.exchange(uri, HttpMethod.GET, new HttpEntity<>(authHeaders(role)), String.class);
        } catch (org.springframework.web.client.HttpStatusCodeException exception) {
            return new ResponseEntity<>(
                    exception.getResponseBodyAsString(), exception.getResponseHeaders(), exception.getStatusCode());
        }
    }

    private ResponseEntity<String> post(String metadata, byte[] audio, String type, UserRole role) {
        return multipart(
                HttpMethod.POST, java.net.URI.create("http://localhost:" + port + BASE), metadata, audio, type, role);
    }

    private ResponseEntity<String> multipart(
            HttpMethod method, java.net.URI uri, String metadata, byte[] audio, String type, UserRole role) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.addAll(authHeaders(role));
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        if (metadata != null) {
            HttpHeaders part = new HttpHeaders();
            part.setContentType(MediaType.APPLICATION_JSON);
            parts.add("passage", new HttpEntity<>(metadata, part));
        }
        if (audio != null) {
            HttpHeaders part = new HttpHeaders();
            part.setContentType(MediaType.parseMediaType(type));
            parts.add(
                    "audio",
                    new HttpEntity<>(
                            new ByteArrayResource(audio) {
                                @Override
                                public String getFilename() {
                                    return "sample.mp3";
                                }
                            },
                            part));
        }
        try {
            return restTemplate.exchange(uri, method, new HttpEntity<>(parts, headers), String.class);
        } catch (org.springframework.web.client.HttpStatusCodeException exception) {
            return new ResponseEntity<>(
                    exception.getResponseBodyAsString(), exception.getResponseHeaders(), exception.getStatusCode());
        }
    }

    private HttpHeaders authHeaders(UserRole role) {
        HttpHeaders headers = new HttpHeaders();
        if (role != null) {
            String id = "passage-editor";
            mongoTemplate
                    .getCollection("users")
                    .replaceOne(
                            new Document("_id", id),
                            new Document("_id", id)
                                    .append("email", "passage@example.test")
                                    .append("password_hash", "unused")
                                    .append("role", role.name())
                                    .append("locked", false),
                            new com.mongodb.client.model.ReplaceOptions().upsert(true));
            String session = UUID.randomUUID().toString();
            mongoTemplate
                    .getCollection("refresh_sessions")
                    .insertOne(new Document("session_id", session)
                            .append("account_id", id)
                            .append("expires_at", Date.from(Instant.now().plusSeconds(3600)))
                            .append("revoked", false));
            headers.add(HttpHeaders.COOKIE, "ACCESS_TOKEN=" + tokens.create(id, session, "access", 900));
        }
        return headers;
    }

    private void authenticate(UserRole role) {
        var principal = new AuthenticatedUserPrincipal("passage-editor", "passage@example.test", role);
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private void assertError(ResponseEntity<String> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .isTrue();
        assertThat(json.readTree(response.getBody()).path("code").asString())
                .as(response.getBody())
                .isEqualTo(code);
    }

    private void assertNoPassageOrMedia() {
        assertThat(mongoTemplate.getCollection("question_pool_passages").countDocuments())
                .isZero();
        assertThat(mongoTemplate.getCollection("media_assets").countDocuments()).isZero();
    }

    private void assertNoLearnerWrites() {
        assertThat(mongoTemplate.getCollection("learning_paths").countDocuments())
                .isZero();
        assertThat(mongoTemplate.getCollection("learning_path_questions").countDocuments())
                .isZero();
    }
}

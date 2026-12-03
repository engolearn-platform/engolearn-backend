package fit.iuh.engolearn.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import fit.iuh.engolearn.learningpath.controller.LearningPathController;
import fit.iuh.engolearn.learningpath.dto.request.CreateLearningPathRequest;
import fit.iuh.engolearn.learningpath.dto.request.SaveLearningPathAnswerDraftRequest;
import fit.iuh.engolearn.learningpath.service.LearningPathService;
import fit.iuh.engolearn.shared.enums.CefrLevel;
import fit.iuh.engolearn.shared.enums.UserRole;
import fit.iuh.engolearn.shared.security.impl.JwtTokenService;
import fit.iuh.engolearn.shared.security.impl.SecurityContextCurrentUserProvider;
import fit.iuh.engolearn.topic.controller.TopicBrowseController;
import fit.iuh.engolearn.topic.controller.TopicLearningController;
import fit.iuh.engolearn.topic.service.TopicBrowseService;
import fit.iuh.engolearn.topic.service.TopicLearningService;
import fit.iuh.engolearn.user.controller.AuthController;
import fit.iuh.engolearn.user.controller.UserManagementController;
import fit.iuh.engolearn.user.controller.UserProfileController;
import fit.iuh.engolearn.user.dto.request.ManagementRequests.ListRequest;
import fit.iuh.engolearn.user.dto.response.ManagementResponses.ListResponse;
import fit.iuh.engolearn.user.dto.response.UserProfileResponse;
import fit.iuh.engolearn.user.infra.security.AccessCookieAuthFilter;
import fit.iuh.engolearn.user.model.RefreshSession;
import fit.iuh.engolearn.user.model.User;
import fit.iuh.engolearn.user.repository.RefreshSessionRepository;
import fit.iuh.engolearn.user.repository.UserRepository;
import fit.iuh.engolearn.user.service.UserAuthService;
import fit.iuh.engolearn.user.service.UserManagementService;
import fit.iuh.engolearn.user.service.UserProfileService;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(
        controllers = {
            TopicBrowseController.class,
            fit.iuh.engolearn.topic.controller.TopicHomeSummaryController.class,
            fit.iuh.engolearn.grammar.controller.GrammarHomeSummaryController.class,
            fit.iuh.engolearn.learningpath.controller.LearningPathHomeSummaryController.class,
            fit.iuh.engolearn.assessment.controller.AssessmentHomeSummaryController.class,
            fit.iuh.engolearn.speaking.controller.SpeakingHomeSummaryController.class,
            TopicLearningController.class,
            LearningPathController.class,
            AuthController.class,
            UserManagementController.class,
            UserProfileController.class
        })
@Import({
    SecurityConfig.class,
    SecurityContextCurrentUserProvider.class,
    AccessCookieAuthFilter.class,
    JwtTokenService.class,
    fit.iuh.engolearn.topic.service.impl.TopicHomeSummaryServiceImpl.class,
    fit.iuh.engolearn.grammar.service.impl.GrammarLearnerServiceImpl.class,
    fit.iuh.engolearn.learningpath.service.impl.LearningPathHomeSummaryServiceImpl.class,
    fit.iuh.engolearn.assessment.service.impl.AssessmentHomeSummaryServiceImpl.class,
    fit.iuh.engolearn.speaking.service.impl.SpeakingHomeSummaryServiceImpl.class
})
@TestPropertySource(
        properties = {
            "engolearn.security.jwt.secret=security-integration-test-key-at-least-32-bytes",
            "engolearn.security.jwt.issuer=security-integration-test",
            "engolearn.cors.allowed-origins=http://localhost:3000"
        })
class SecurityIntegrationTest {

    private static final String USER_ID = "68f8f3a9b9e4a12345678901";
    private static final String OTHER_USER_ID = "68f8f3a9b9e4a12345678902";
    private static final String PATH_ID = "68f8f3a9b9e4a12345678903";
    private static final String ATTEMPT_ID = "native-assessment-source";
    private static final String SESSION_ID = "security-integration-session";
    private static final String USER_MANAGEMENT_PATH = "/api/v1/management/users";
    private static final String DAY_URL = "/api/learning-paths/" + PATH_ID + "/weeks/1/days/1";
    private static final String CREATE_BODY =
            """
            {"attemptId":"%s","level":"A2","microSkills":["Reading for Gist"]}
            """
                    .formatted(ATTEMPT_ID);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccessDeniedHandler accessDeniedHandler;

    @MockitoBean
    private TopicBrowseService topicBrowseService;

    @MockitoBean
    private TopicLearningService topicLearningService;

    @MockitoBean
    private LearningPathService learningPathService;

    @MockitoBean
    private fit.iuh.engolearn.topic.service.TopicLearnerCatalogService learnerCatalogService;

    @MockitoBean
    private fit.iuh.engolearn.topic.service.TopicAttemptService attemptService;

    @MockitoBean
    private fit.iuh.engolearn.learningpath.service.LearningPathRecommendationService recommendationService;

    @MockitoBean
    private fit.iuh.engolearn.learningpath.service.LearningPathCreationService creationService;

    @MockitoBean
    private fit.iuh.engolearn.learningpath.service.LearningPathDayPracticeService dayPracticeService;

    @MockitoBean
    private fit.iuh.engolearn.learningpath.service.LearningPathAnswerDraftService answerDraftService;

    @MockitoBean
    private fit.iuh.engolearn.learningpath.service.LearningPathDaySubmissionService submissionService;

    @MockitoBean
    private fit.iuh.engolearn.learningpath.service.LearningPathDayResultService dayResultService;

    @MockitoBean
    private UserAuthService userAuthService;

    @MockitoBean
    private UserManagementService userManagementService;

    @MockitoBean
    private UserProfileService userProfileService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private RefreshSessionRepository refreshSessionRepository;

    @Autowired
    private fit.iuh.engolearn.topic.service.TopicHomeSummaryService topicHome;

    @Autowired
    private fit.iuh.engolearn.grammar.service.GrammarHomeSummaryService grammarHome;

    @MockitoBean
    private fit.iuh.engolearn.grammar.repository.GrammarLearnerRepository grammarRepository;

    @MockitoBean
    private fit.iuh.engolearn.user.contract.UserLevelLookup userLevels;

    @Autowired
    private fit.iuh.engolearn.learningpath.service.LearningPathHomeSummaryService pathHome;

    @MockitoBean
    private fit.iuh.engolearn.learningpath.repository.LearningPathRepository homePaths;

    @MockitoBean
    private fit.iuh.engolearn.assessment.contract.AssessmentResults homeAssessments;

    @MockitoBean
    private java.time.Clock clock;

    @Autowired
    private fit.iuh.engolearn.assessment.service.AssessmentHomeSummaryService assessmentHome;

    @MockitoBean
    private fit.iuh.engolearn.assessment.repository.AssessmentHomeSummaryRepository assessmentReads;

    @MockitoBean
    private fit.iuh.engolearn.assessment.repository.AssessmentRepository assessmentRepository;

    @MockitoBean
    private fit.iuh.engolearn.assessment.service.AssessmentAccess assessmentAccess;

    @Autowired
    private fit.iuh.engolearn.speaking.service.SpeakingHomeSummaryService speakingHome;

    @MockitoBean
    private fit.iuh.engolearn.speaking.repository.SpeakingHomeSummaryRepository speakingReads;

    @Test
    void userManagementCollectionRequiresAuthentication() throws Exception {
        mockMvc.perform(get(USER_MANAGEMENT_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(userManagementService);
    }

    @ParameterizedTest
    @EnumSource(
            value = UserRole.class,
            names = {"USER", "CONTENT_MANAGER"})
    void userManagementDetailRejectsLowerRoles(UserRole role) throws Exception {
        mockMvc.perform(get(USER_MANAGEMENT_PATH + "/" + OTHER_USER_ID).cookie(accessCookie(role)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        verifyNoInteractions(userManagementService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/"})
    void adminCanUseCollectionFilters(String suffix) throws Exception {
        var query = ListRequest.fromQuery("mei", null, null, "createdAt,desc", "0", "1");
        when(userManagementService.list(query)).thenReturn(new ListResponse(List.of(), 0, 1, 0, 0));

        mockMvc.perform(get(USER_MANAGEMENT_PATH + suffix)
                        .param("search", "mei")
                        .param("size", "1")
                        .cookie(accessCookie(UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.size").value(1));
    }

    @Test
    void formerUserManagementPathHasNoHandler() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users").cookie(accessCookie(UserRole.ADMIN)))
                .andExpect(status().isNotFound());
        verifyNoInteractions(userManagementService);
    }

    @Test
    void speakingHomeSummaryRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/speaking/home-summary")).andExpect(status().isUnauthorized());
        verifyNoInteractions(speakingReads);
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void speakingHomeSummarySupportsInheritedRoles(UserRole role) throws Exception {
        when(speakingReads.read(USER_ID))
                .thenReturn(
                        new fit.iuh.engolearn.speaking.repository.SpeakingHomeSummaryRepository.Summary(0, 0, null));
        mockMvc.perform(get("/api/v1/speaking/home-summary").cookie(accessCookie(role)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.state").value("NOT_STARTED"));
        verify(speakingReads).read(USER_ID);
    }

    @Test
    void assessmentHomeSummaryRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/assessment/home-summary")).andExpect(status().isUnauthorized());
        verifyNoInteractions(assessmentReads);
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void assessmentHomeSummarySupportsInheritedRoles(UserRole role) throws Exception {
        mockMvc.perform(get("/api/v1/assessment/home-summary").cookie(accessCookie(role)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.state").value("NO_COMPLETED_ASSESSMENT"));
        verify(assessmentReads).latestReady(USER_ID, false);
        verifyNoInteractions(assessmentRepository, assessmentAccess);
    }

    @Test
    void learningPathHomeSummaryRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/learning-paths/home-summary")).andExpect(status().isUnauthorized());
        verifyNoInteractions(homePaths, homeAssessments);
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void learningPathHomeSummarySupportsInheritedRoles(UserRole role) throws Exception {
        when(clock.instant()).thenReturn(Instant.now());
        mockMvc.perform(get("/api/learning-paths/home-summary").cookie(accessCookie(role)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.state").value("ASSESSMENT_REQUIRED"));
        verify(homePaths).findByUserIdAndActiveTrue(USER_ID);
        verify(homeAssessments).latest(USER_ID);
        verifyNoInteractions(recommendationService);
    }

    @Test
    void grammarHomeSummaryRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/grammar/home-summary")).andExpect(status().isUnauthorized());
        verifyNoInteractions(grammarRepository);
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void grammarHomeSummarySupportsInheritedRolesWithoutWrites(UserRole role) throws Exception {
        mockMvc.perform(get("/api/v1/grammar/home-summary").cookie(accessCookie(role)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.state").value("NOT_STARTED"))
                .andExpect(jsonPath("$.data.counts.completedLessons").value(0));
        verify(grammarRepository).findProgress(USER_ID);
        verify(grammarRepository).findPublishedTopics();
        verify(grammarRepository).findUnlocks(USER_ID);
        verifyNoMoreInteractions(grammarRepository);
    }

    @Test
    void topicHomeSummaryIsProtectedBeforePublicTopicDetail() throws Exception {
        mockMvc.perform(get("/api/v1/topics/home-summary")).andExpect(status().isUnauthorized());
        verifyNoInteractions(learnerCatalogService);
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void topicHomeSummaryUsesCookieOwnerForAllInheritedRoles(UserRole role) throws Exception {
        when(learnerCatalogService.mine(USER_ID, "IN_PROGRESS", 1, null))
                .thenReturn(new fit.iuh.engolearn.topic.dto.response.MyTopicPageResponse(
                        List.of(),
                        0,
                        new fit.iuh.engolearn.topic.dto.response.MyTopicPageResponse.Counts(0, 2),
                        null,
                        false));
        mockMvc.perform(get("/api/v1/topics/home-summary").cookie(accessCookie(role)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.state").value("NO_CURRENT_LEARNING"))
                .andExpect(jsonPath("$.data.counts.completed").value(2));
        verify(learnerCatalogService).mine(USER_ID, "IN_PROGRESS", 1, null);
    }

    @Test
    void topicHomeServiceRejectsInsufficientAuthorityAtProxy() {
        var context = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                "outsider",
                "unused",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_OTHER"))));
        org.springframework.security.core.context.SecurityContextHolder.setContext(context);
        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> topicHome.summary())
                    .isInstanceOf(AccessDeniedException.class);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> grammarHome.homeSummary())
                    .isInstanceOf(AccessDeniedException.class);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> pathHome.summary())
                    .isInstanceOf(AccessDeniedException.class);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> assessmentHome.summary())
                    .isInstanceOf(AccessDeniedException.class);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> speakingHome.summary())
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(learnerCatalogService);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/api/management/topics/cafe/speaking-profile/publish",
                "/api/management/topics/cafe/items/order/speaking-profile/publish"
            })
    void speakingProfilePublicationRejectsAnonymousRequests(String path) throws Exception {
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/env", "/actuator/metrics"})
    void nonHealthActuatorPathsRejectAnonymousRequests(String path) throws Exception {
        mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/env", "/actuator/metrics"})
    void nonHealthActuatorPathsRejectAuthenticatedAdmins(String path) throws Exception {
        mockMvc.perform(get(path).cookie(accessCookie(UserRole.ADMIN))).andExpect(status().isForbidden());
    }

    @Test
    void topicLearningEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/topic-items/i1/content")).andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/topics/t1/progress")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @MethodSource("learningPathRequests")
    void learningPathEndpointsRequireAuthentication(HttpMethod method, String path, String body) throws Exception {
        mockMvc.perform(request(method, path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("$.instance").value(path.split("\\?", 2)[0]))
                .andExpect(header().string("Cache-Control", "no-store"));

        verifyNoLearningPathCalls();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/assessment/preparation", "/api/v1/assessment/attempts"})
    void assessmentEndpointsRequireAuthenticationWithProblemDetail(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("$.instance").value(path))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void anonymousRequestToTheCurrentUserEndpointIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void anonymousRequestToTheCurrentUserEndpointIsUnauthorizedWithProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void anonymousProfileReadIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/profile/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(header().string("Cache-Control", "no-store"));
        verifyNoInteractions(userProfileService);
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void everySignedInRoleCanReadOnlyItsOwnProfile(UserRole role) throws Exception {
        when(userProfileService.getCurrentProfile(USER_ID)).thenReturn(new UserProfileResponse(null, CefrLevel.A2));

        mockMvc.perform(get("/api/v1/profile/me").cookie(accessCookie(role)).header("X-Dev-User-Id", OTHER_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cefrLevel").value("A2"))
                .andExpect(jsonPath("$.data.displayName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(userProfileService).getCurrentProfile(USER_ID);
    }

    @Test
    void anonymousProfileUpdateIsUnauthorized() throws Exception {
        mockMvc.perform(patch("/api/v1/profile/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Someone\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(userProfileService);
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void everySignedInRoleCanUpdateOnlyItsOwnName(UserRole role) throws Exception {
        when(userProfileService.updateDisplayName(USER_ID, "Nguyễn Minh"))
                .thenReturn(new UserProfileResponse("Nguyễn Minh", CefrLevel.A2));

        mockMvc.perform(patch("/api/v1/profile/me")
                        .cookie(accessCookie(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Nguyễn Minh\"}")
                        .header("X-Dev-User-Id", OTHER_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Nguyễn Minh"))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(userProfileService).updateDisplayName(USER_ID, "Nguyễn Minh");
    }

    @Test
    void authMutationsDoNotRequireCsrfToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/auth/refresh")).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/logout")).andExpect(status().isOk());
    }

    @Test
    void csrfEndpointIsRemoved() throws Exception {
        mockMvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isNotFound());
    }

    @Test
    void topicBrowseEndpointsStayPublicForAnonymousCallers() throws Exception {
        mockMvc.perform(get("/api/v1/topics")).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/topics/t1")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void accessCookieAuthenticatesThePersistedUserRole(UserRole role) throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").cookie(accessCookie(role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(USER_ID))
                .andExpect(jsonPath("$.data.email").value("student@example.com"))
                .andExpect(jsonPath("$.data.role").value(role.name()))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev-user", "dev-cm", "dev-admin", "not-a-fixture"})
    void legacyDevHeadersCannotAuthenticateRequests(String identity) throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("X-Dev-User-Id", identity))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/learning-paths").header("X-Dev-User-Id", identity))
                .andExpect(status().isUnauthorized());
        verifyNoLearningPathCalls();
    }

    @Test
    void anonymousSpeakingRequestRequiresTheSharedSession() throws Exception {
        mockMvc.perform(get("/api/v1/speaking/sessions/current"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void aClientSuppliedRoleHeaderIsIgnored() throws Exception {
        Cookie cookie = accessCookie(UserRole.USER);
        mockMvc.perform(get("/api/v1/auth/me")
                        .cookie(cookie)
                        .header("X-Dev-User-Id", "dev-admin")
                        .header("X-Dev-User-Role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(USER_ID))
                .andExpect(jsonPath("$.data.role").value("USER"));

        mockMvc.perform(get("/api/v1/subscription/admin").cookie(cookie).header("X-Dev-User-Role", "ADMIN"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @ParameterizedTest
    @MethodSource("learningPathRequests")
    void learningPathEndpointsUseCookieIdentityDespiteClientSuppliedUserId(HttpMethod method, String path, String body)
            throws Exception {
        mockMvc.perform(request(method, path)
                        .cookie(accessCookie(UserRole.USER))
                        .param("userId", OTHER_USER_ID)
                        .header("X-Dev-User-Id", "dev-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        String endpoint = path.split("\\?", 2)[0];
        if (endpoint.equals("/api/learning-paths/recommendation")) {
            verify(recommendationService).recommend(USER_ID, ATTEMPT_ID);
        } else if (endpoint.equals("/api/learning-paths/recommendation/by-assessment")) {
            verify(recommendationService).recommendForAssessment(USER_ID, "native-assessment-id");
        } else if (endpoint.equals("/api/learning-paths/search")) {
            verify(learningPathService).search(USER_ID, "Gist");
        } else if (endpoint.equals("/api/learning-paths/by-assessment")) {
            verify(creationService)
                    .createForAssessment(
                            new fit.iuh.engolearn.learningpath.dto.request.CreateLearningPathByAssessmentRequest(
                                    "native-assessment-id", List.of("Reading for Gist"), "A2"),
                            USER_ID);
        } else if (path.equals("/api/learning-paths") && method == HttpMethod.POST) {
            verify(creationService)
                    .create(new CreateLearningPathRequest(ATTEMPT_ID, List.of("Reading for Gist"), "A2"), USER_ID);
        } else if (path.equals("/api/learning-paths")) {
            verify(learningPathService)
                    .getByUserId(USER_ID, fit.iuh.engolearn.learningpath.dto.request.LearningPathListStatus.ACTIVE);
        } else if (path.endsWith("/start")) {
            verify(dayPracticeService).start(PATH_ID, 1, 1, USER_ID);
        } else if (path.endsWith("/draft")) {
            verify(answerDraftService).save(PATH_ID, 1, 1, "q-1", USER_ID, new SaveLearningPathAnswerDraftRequest("A"));
        } else if (path.endsWith("/submit")) {
            verify(submissionService).submit(PATH_ID, 1, 1, USER_ID);
        } else if (path.endsWith("/result")) {
            verify(dayResultService).getResult(PATH_ID, 1, 1, USER_ID);
        } else {
            verify(learningPathService).getDetail(PATH_ID, USER_ID);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"malformed", "expired", "refresh", "wrong-issuer", "tampered"})
    void invalidAccessTokensCannotReachLearningPath(String failure) throws Exception {
        String token =
                switch (failure) {
                    case "expired" -> jwtTokenService.create(USER_ID, SESSION_ID, "access", -60);
                    case "refresh" -> jwtTokenService.create(USER_ID, SESSION_ID, "refresh", 900);
                    case "wrong-issuer" ->
                        new JwtTokenService("security-integration-test-key-at-least-32-bytes", "another-issuer")
                                .create(USER_ID, SESSION_ID, "access", 900);
                    case "tampered" -> jwtTokenService.create(USER_ID, SESSION_ID, "access", 900) + "invalid";
                    default -> "invalid-token";
                };
        mockMvc.perform(get("/api/learning-paths").cookie(new Cookie("ACCESS_TOKEN", token)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(userRepository, refreshSessionRepository);
        verifyNoLearningPathCalls();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-session", "revoked", "expired", "wrong-account", "locked", "missing-user"})
    void unusableSessionsCannotReachLearningPath(String failure) throws Exception {
        User user = user(UserRole.USER);
        RefreshSession session = session();
        switch (failure) {
            case "revoked" -> session.setRevoked(true);
            case "expired" -> session.setExpiresAt(Instant.now().minusSeconds(60));
            case "wrong-account" -> session.setAccountId(OTHER_USER_ID);
            case "locked" -> user.setLocked(true);
            default -> {}
        }
        when(userRepository.findById(USER_ID))
                .thenReturn(failure.equals("missing-user") ? Optional.empty() : Optional.of(user));
        when(refreshSessionRepository.findBySessionId(SESSION_ID))
                .thenReturn(failure.equals("missing-session") ? Optional.empty() : Optional.of(session));

        mockMvc.perform(get("/api/learning-paths").cookie(tokenCookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verifyNoLearningPathCalls();
    }

    @Test
    void accessDeniedIsReportedAsAForbiddenProblemDetail() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        accessDeniedHandler.handle(
                new MockHttpServletRequest(), response, new AccessDeniedException("Access is denied"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getContentAsString()).contains("\"status\":403");
    }

    @Test
    void corsPreflightIsAllowedForTheConfiguredOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/topics")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
    }

    private Cookie accessCookie(UserRole role) {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(role)));
        when(refreshSessionRepository.findBySessionId(SESSION_ID)).thenReturn(Optional.of(session()));
        return tokenCookie();
    }

    private Cookie tokenCookie() {
        return new Cookie("ACCESS_TOKEN", jwtTokenService.create(USER_ID, SESSION_ID, "access", 900));
    }

    private User user(UserRole role) {
        return new User(USER_ID, "student@example.com", "unused", role, false);
    }

    private RefreshSession session() {
        return RefreshSession.builder()
                .sessionId(SESSION_ID)
                .accountId(USER_ID)
                .expiresAt(Instant.now().plusSeconds(3600))
                .revoked(false)
                .build();
    }

    private void verifyNoLearningPathCalls() {
        verifyNoInteractions(
                learningPathService,
                recommendationService,
                creationService,
                dayPracticeService,
                answerDraftService,
                submissionService,
                dayResultService);
    }

    private static Stream<Arguments> learningPathRequests() {
        return Stream.of(
                Arguments.of(HttpMethod.GET, "/api/learning-paths", ""),
                Arguments.of(HttpMethod.GET, "/api/learning-paths/search?keyword=Gist", ""),
                Arguments.of(HttpMethod.GET, "/api/learning-paths/recommendation?attemptId=" + ATTEMPT_ID, ""),
                Arguments.of(
                        HttpMethod.GET,
                        "/api/learning-paths/recommendation/by-assessment?assessmentAttemptId=native-assessment-id",
                        ""),
                Arguments.of(HttpMethod.POST, "/api/learning-paths", CREATE_BODY),
                Arguments.of(
                        HttpMethod.POST,
                        "/api/learning-paths/by-assessment",
                        "{\"assessmentAttemptId\":\"native-assessment-id\",\"level\":\"A2\",\"microSkills\":[\"Reading for Gist\"]}"),
                Arguments.of(HttpMethod.GET, "/api/learning-paths/" + PATH_ID, ""),
                Arguments.of(HttpMethod.POST, DAY_URL + "/start", ""),
                Arguments.of(HttpMethod.PUT, DAY_URL + "/questions/q-1/draft", "{\"selectedOptionId\":\"A\"}"),
                Arguments.of(HttpMethod.POST, DAY_URL + "/submit", ""),
                Arguments.of(HttpMethod.GET, DAY_URL + "/result", ""));
    }
}

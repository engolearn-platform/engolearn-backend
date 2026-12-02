package fit.iuh.engolearn.learningpath.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import fit.iuh.engolearn.assessment.contract.AssessmentResults;
import fit.iuh.engolearn.assessment.contract.dto.AssessmentResultDto;
import fit.iuh.engolearn.learningpath.dto.response.LearningPathRecommendationResponse;
import fit.iuh.engolearn.learningpath.model.LearningPath;
import fit.iuh.engolearn.learningpath.model.enums.LearningPathStatus;
import fit.iuh.engolearn.learningpath.model.vo.LearningPathProgress;
import fit.iuh.engolearn.learningpath.repository.LearningPathRepository;
import fit.iuh.engolearn.learningpath.service.impl.LearningPathHomeSummaryServiceImpl;
import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class LearningPathHomeSummaryServiceTest {
    private final CurrentUserProvider users = mock(CurrentUserProvider.class);
    private final LearningPathRepository paths = mock(LearningPathRepository.class);
    private final AssessmentResults assessments = mock(AssessmentResults.class);
    private final LearningPathRecommendationService recommendations = mock(LearningPathRecommendationService.class);
    private final Instant now = Instant.parse("2026-11-28T10:00:00Z");
    private final LearningPathHomeSummaryService service = new LearningPathHomeSummaryServiceImpl(
            users, paths, assessments, recommendations, Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void selectsNewestPersistedActivePathWithoutPromisingExpiredPracticeOrLoadingAssessment() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        var progress = new LearningPathProgress();
        progress.setAssigned(90);
        progress.setAnswered(6);
        progress.setCorrect(3);
        var older = LearningPath.builder()
                .id("a")
                .userId("owner")
                .active(true)
                .createdAt(now.minusSeconds(60))
                .status(LearningPathStatus.IN_PROGRESS)
                .build();
        var newest = LearningPath.builder()
                .id("b")
                .userId("owner")
                .active(true)
                .createdAt(now)
                .status(LearningPathStatus.IN_PROGRESS)
                .progress(progress)
                .build();
        when(paths.findByUserIdAndActiveTrue("owner")).thenReturn(List.of(older, newest));
        var result = service.summary();
        assertThat(result.counts().active()).isEqualTo(2);
        assertThat(result.currentPath().pathId()).isEqualTo("b");
        assertThat(result.currentPath().answered()).isEqualTo(6);
        assertThat(result.currentPath().correct()).isEqualTo(3);
        assertThat(result.currentPath().canPractice()).isFalse();
        verifyNoInteractions(assessments, recommendations);
        verify(paths, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(LearningPathRecommendationResponse.State.class)
    void emptyStateFollowsOwnerRecommendationWithoutCreatingPath(LearningPathRecommendationResponse.State state) {
        when(users.requireCurrentUserId()).thenReturn("owner");
        when(assessments.latest("owner"))
                .thenReturn(Optional.of(new AssessmentResultDto("source", now, "B1", "paper", List.of())));
        when(recommendations.recommendForAssessment("owner", "source"))
                .thenReturn(new LearningPathRecommendationResponse(
                        state,
                        null,
                        state == LearningPathRecommendationResponse.State.ALREADY_CREATED ? "past" : null,
                        "B1",
                        3,
                        1,
                        10,
                        List.of(),
                        List.of()));
        var result = service.summary();
        String expected =
                switch (state) {
                    case AVAILABLE -> "RECOMMENDATION_AVAILABLE";
                    case ALREADY_CREATED -> "PAST_PATHS_ONLY";
                    case NO_WEAK_SKILLS -> "NO_WEAK_SKILLS";
                    case NO_ELIGIBLE_SKILLS -> "NO_ELIGIBLE_SKILLS";
                };
        assertThat(result.state()).isEqualTo(expected);
        assertThat(result.currentPath()).isNull();
        assertThat(result.suggestion().assessmentAttemptId()).isEqualTo("source");
        verify(paths, never()).save(any());
    }

    @Test
    void failedRecommendationIsNotReportedAsNoEligibleSkills() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        when(assessments.latest("owner"))
                .thenReturn(Optional.of(new AssessmentResultDto("source", now, "B1", "paper", List.of())));
        when(recommendations.recommendForAssessment("owner", "source"))
                .thenThrow(new IllegalStateException("unavailable"));
        assertThatThrownBy(service::summary).isInstanceOf(IllegalStateException.class);
    }
}

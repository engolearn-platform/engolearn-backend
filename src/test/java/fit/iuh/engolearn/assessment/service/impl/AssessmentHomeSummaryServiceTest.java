package fit.iuh.engolearn.assessment.service.impl;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import fit.iuh.engolearn.assessment.model.AssessmentAttempt;
import fit.iuh.engolearn.assessment.model.enums.*;
import fit.iuh.engolearn.assessment.model.vo.*;
import fit.iuh.engolearn.assessment.repository.*;
import fit.iuh.engolearn.assessment.service.AssessmentAccess;
import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import java.time.Instant;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class AssessmentHomeSummaryServiceTest {
    private final CurrentUserProvider users = mock(CurrentUserProvider.class);
    private final AssessmentHomeSummaryRepository reads = mock(AssessmentHomeSummaryRepository.class);
    private final AssessmentRepository repository = mock(AssessmentRepository.class);
    private final AssessmentAccess access = mock(AssessmentAccess.class);
    private final MockEnvironment environment = new MockEnvironment();
    private final AssessmentHomeSummaryServiceImpl service =
            new AssessmentHomeSummaryServiceImpl(users, reads, repository, access, environment);

    @Test
    void usesFrozenDenominatorsAndRespectsPreviewWithoutGrantingOrSaving() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        var attempt = attempt();
        attempt.setAnalysisGrants(new HashSet<>(Set.of("revoked")));
        when(repository.revoked("owner", "revoked")).thenReturn(true);
        when(reads.latestReady("owner", false)).thenReturn(attempt);
        var result = service.summary().latestResult();
        assertThat(result.score()).isEqualTo(68);
        assertThat(result.readingTotal()).isEqualTo(30);
        assertThat(result.listeningTotal()).isEqualTo(20);
        assertThat(result.fullAnalysis()).isFalse();
        assertThat(result.weakSkills()).hasSize(2);
        assertThat(attempt.getAnalysisGrants()).containsExactly("revoked");
        verify(repository, never()).save(any());
        verify(repository, never()).ensureGate(anyString());
        verify(repository, never()).lock(anyString());
    }

    @Test
    void currentGrantExpandsVisibleWeaknessesWithoutPersistingGrant() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        var attempt = attempt();
        when(reads.latestReady("owner", false)).thenReturn(attempt);
        when(access.currentGrant("owner")).thenReturn(Optional.of("current"));
        assertThat(service.summary().latestResult().weakSkills()).hasSize(5);
        assertThat(attempt.getAnalysisGrants()).isEmpty();
        verify(repository, never()).save(any());
    }

    @Test
    void prodOverridesDevForDemoVisibility() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        environment.setActiveProfiles("dev", "prod");
        assertThat(service.summary().state()).isEqualTo("NO_COMPLETED_ASSESSMENT");
        verify(reads).latestReady("owner", false);
    }

    private AssessmentAttempt attempt() {
        var reading = AssessmentUnitVo.builder()
                .kind(AssessmentUnitKind.READING_SINGLE)
                .questions(IntStream.range(0, 30)
                        .mapToObj(i ->
                                AssessmentQuestionVo.builder().number(i + 21).build())
                        .toList())
                .build();
        var listening = AssessmentUnitVo.builder()
                .kind(AssessmentUnitKind.LISTENING_SINGLE)
                .questions(IntStream.range(0, 20)
                        .mapToObj(i ->
                                AssessmentQuestionVo.builder().number(i + 1).build())
                        .toList())
                .build();
        return AssessmentAttempt.builder()
                .id("attempt")
                .userId("owner")
                .status(AssessmentStatus.READY)
                .submittedAt(Instant.now())
                .level("B1")
                .correctCount(34)
                .readingCorrect(18)
                .listeningCorrect(16)
                .paper(AssessmentPaperSnapshotVo.builder()
                        .paperId("paper")
                        .series("series")
                        .version(2)
                        .units(List.of(reading, listening))
                        .build())
                .skillResults(IntStream.range(0, 5)
                        .mapToObj(i -> AssessmentSkillResultVo.builder()
                                .code("S" + i)
                                .name("Skill " + i)
                                .section(AssessmentSection.READING)
                                .correct(2)
                                .total(10)
                                .percentage(20)
                                .band(AssessmentSkillBand.NEEDS_PRACTICE)
                                .build())
                        .toList())
                .build();
    }
}

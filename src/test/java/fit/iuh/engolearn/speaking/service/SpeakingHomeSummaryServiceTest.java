package fit.iuh.engolearn.speaking.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import fit.iuh.engolearn.speaking.model.SpeakingSession;
import fit.iuh.engolearn.speaking.model.enums.*;
import fit.iuh.engolearn.speaking.model.vo.*;
import fit.iuh.engolearn.speaking.repository.SpeakingHomeSummaryRepository;
import fit.iuh.engolearn.speaking.service.impl.SpeakingHomeSummaryServiceImpl;
import org.junit.jupiter.api.Test;

class SpeakingHomeSummaryServiceTest {
    private final CurrentUserProvider users = mock(CurrentUserProvider.class);
    private final SpeakingHomeSummaryRepository reads = mock(SpeakingHomeSummaryRepository.class);
    private final SpeakingHomeSummaryService service = new SpeakingHomeSummaryServiceImpl(users, reads);

    @Test
    void criteriaKeepRubricScalesAndNeverExposeScoreForInsufficientEvidence() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        var assessed = SpeakingCriterionVo.builder()
                .status(SpeakingCriterionStatus.ASSESSED)
                .score(80.0)
                .build();
        var insufficient = SpeakingCriterionVo.builder()
                .status(SpeakingCriterionStatus.INSUFFICIENT_DATA)
                .score(0.0)
                .build();
        var grammar = SpeakingCriterionVo.builder()
                .status(SpeakingCriterionStatus.ASSESSED)
                .score(3.0)
                .build();
        var session = SpeakingSession.builder()
                .id("session")
                .status(SpeakingSessionStatus.ENDED)
                .assessmentStatus(SpeakingAssessmentStatus.PARTIAL)
                .assessment(SpeakingAssessmentVo.builder()
                        .pronunciation(assessed)
                        .fluency(insufficient)
                        .grammar(grammar)
                        .build())
                .build();
        when(reads.read("owner")).thenReturn(new SpeakingHomeSummaryRepository.Summary(2, 6000, session));
        var result = service.summary();
        assertThat(result.sessionCount()).isEqualTo(2);
        assertThat(result.speechDurationMs()).isEqualTo(6000);
        assertThat(result.latestSession().criteria().pronunciation().maxScore()).isEqualTo(100);
        assertThat(result.latestSession().criteria().fluency().score()).isNull();
        assertThat(result.latestSession().criteria().grammar().maxScore()).isEqualTo(5);
        assertThat(result.latestSession().criteria().grammar().score()).isEqualTo(3);
        assertThat(result.latestSession().criteria().vocabulary()).isNull();
    }

    @Test
    void failedReadIsNotReportedAsNeverPracticed() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        when(reads.read("owner")).thenThrow(new IllegalStateException("database"));
        assertThatThrownBy(service::summary).isInstanceOf(IllegalStateException.class);
    }
}

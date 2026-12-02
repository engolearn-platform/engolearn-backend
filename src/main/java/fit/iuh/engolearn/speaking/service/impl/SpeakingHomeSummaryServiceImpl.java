package fit.iuh.engolearn.speaking.service.impl;

import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import fit.iuh.engolearn.speaking.dto.response.SpeakingHomeSummaryResponse;
import fit.iuh.engolearn.speaking.dto.response.SpeakingHomeSummaryResponse.*;
import fit.iuh.engolearn.speaking.model.enums.SpeakingCriterionStatus;
import fit.iuh.engolearn.speaking.model.vo.SpeakingCriterionVo;
import fit.iuh.engolearn.speaking.repository.SpeakingHomeSummaryRepository;
import fit.iuh.engolearn.speaking.service.SpeakingHomeSummaryService;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SpeakingHomeSummaryServiceImpl implements SpeakingHomeSummaryService {
    private final CurrentUserProvider users;
    private final SpeakingHomeSummaryRepository reads;

    @Override
    @PreAuthorize("hasRole('USER')")
    public SpeakingHomeSummaryResponse summary() {
        Instant asOf = Instant.now();
        var result = reads.read(users.requireCurrentUserId());
        var session = result.latestSession();
        if (session == null) return new SpeakingHomeSummaryResponse(asOf, "NOT_STARTED", 0, 0, null);
        var assessment = session.getAssessment();
        var criteria = assessment == null
                ? null
                : new Criteria(
                        criterion(assessment.getPronunciation(), 100),
                        criterion(assessment.getFluency(), 100),
                        criterion(assessment.getGrammar(), 5),
                        criterion(assessment.getVocabulary(), 5));
        var latest = new LatestSession(
                session.getId(),
                session.getSnapshot() == null ? null : session.getSnapshot().getTitle(),
                session.getCreatedAt(),
                session.getEndedAt(),
                session.getStatus().name(),
                session.getSpeechDurationMs(),
                session.getAssessmentStatus() == null
                        ? null
                        : session.getAssessmentStatus().name(),
                criteria);
        return new SpeakingHomeSummaryResponse(
                asOf, "AVAILABLE", result.sessionCount(), result.speechDurationMs(), latest);
    }

    private static Criterion criterion(SpeakingCriterionVo value, int maximum) {
        if (value == null) return null;
        return new Criterion(
                value.getStatus().name(),
                value.getStatus() == SpeakingCriterionStatus.ASSESSED ? value.getScore() : null,
                maximum,
                value.getReason());
    }
}

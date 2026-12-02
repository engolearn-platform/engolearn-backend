package fit.iuh.engolearn.assessment.service.impl;

import fit.iuh.engolearn.assessment.dto.response.AssessmentHomeSummaryResponse;
import fit.iuh.engolearn.assessment.mapper.AssessmentMapper;
import fit.iuh.engolearn.assessment.repository.AssessmentHomeSummaryRepository;
import fit.iuh.engolearn.assessment.repository.AssessmentRepository;
import fit.iuh.engolearn.assessment.service.AssessmentAccess;
import fit.iuh.engolearn.assessment.service.AssessmentHomeSummaryService;
import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import java.time.Instant;
import java.util.Arrays;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AssessmentHomeSummaryServiceImpl implements AssessmentHomeSummaryService {
    private final CurrentUserProvider users;
    private final AssessmentHomeSummaryRepository reads;
    private final AssessmentRepository assessments;
    private final AssessmentAccess access;
    private final Environment environment;

    @Override
    @PreAuthorize("hasRole('USER')")
    public AssessmentHomeSummaryResponse summary() {
        String owner = users.requireCurrentUserId();
        Instant asOf = Instant.now();
        var profiles = Arrays.asList(environment.getActiveProfiles());
        boolean development = profiles.contains("dev") && !profiles.contains("prod");
        var attempt = reads.latestReady(owner, development);
        if (attempt == null) return new AssessmentHomeSummaryResponse(asOf, "NO_COMPLETED_ASSESSMENT", null);
        boolean full = attempt.getAnalysisGrants().stream().anyMatch(source -> !assessments.revoked(owner, source));
        if (!full) full = access.currentGrant(owner).isPresent();
        var result = AssessmentMapper.result(attempt, null, full, development);
        int reading = attempt.getPaper().getUnits().stream()
                .filter(unit -> unit.getKind().name().startsWith("READING"))
                .mapToInt(unit -> unit.getQuestions().size())
                .sum();
        int listening = attempt.getPaper().getUnits().stream()
                .filter(unit -> unit.getKind().name().startsWith("LISTENING"))
                .mapToInt(unit -> unit.getQuestions().size())
                .sum();
        var weak = result.skills().stream()
                .filter(skill -> "NEEDS_PRACTICE".equals(skill.band()))
                .toList();
        return new AssessmentHomeSummaryResponse(
                asOf,
                "AVAILABLE",
                new AssessmentHomeSummaryResponse.Result(
                        result.id(),
                        result.submittedAt(),
                        result.level(),
                        result.score(),
                        100,
                        result.readingCorrect(),
                        reading,
                        result.listeningCorrect(),
                        listening,
                        result.fullAnalysis(),
                        attempt.getPaper().isDemonstration(),
                        weak));
    }
}

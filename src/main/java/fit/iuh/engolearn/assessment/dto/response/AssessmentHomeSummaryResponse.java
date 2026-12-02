package fit.iuh.engolearn.assessment.dto.response;

import java.time.Instant;
import java.util.List;

public record AssessmentHomeSummaryResponse(Instant asOf, String state, Result latestResult) {
    public record Result(
            String attemptId,
            Instant submittedAt,
            String level,
            Integer score,
            int maxScore,
            Integer readingCorrect,
            int readingTotal,
            Integer listeningCorrect,
            int listeningTotal,
            boolean fullAnalysis,
            boolean demonstration,
            List<AssessmentSkillResponse> weakSkills) {
        public Result {
            weakSkills = List.copyOf(weakSkills);
        }
    }
}

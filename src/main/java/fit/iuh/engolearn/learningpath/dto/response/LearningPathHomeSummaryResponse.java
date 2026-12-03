package fit.iuh.engolearn.learningpath.dto.response;

import java.time.Instant;
import java.util.List;

public record LearningPathHomeSummaryResponse(
        Instant asOf, String state, Counts counts, CurrentPath currentPath, Suggestion suggestion) {
    public record Counts(long active, long completed, long cancelled) {}

    public record CurrentPath(
            String pathId,
            String level,
            String status,
            List<String> microSkills,
            Integer currentWeekNo,
            Integer totalWeeks,
            Integer assigned,
            Integer answered,
            Integer correct,
            boolean canPractice) {
        public CurrentPath {
            microSkills = List.copyOf(microSkills);
        }
    }

    public record Suggestion(
            String assessmentAttemptId, String recommendationState, String existingPathId, String action) {}
}

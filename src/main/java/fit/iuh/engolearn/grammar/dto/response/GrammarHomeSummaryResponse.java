package fit.iuh.engolearn.grammar.dto.response;

import fit.iuh.engolearn.grammar.model.enums.GrammarLevel;
import java.time.Instant;

public record GrammarHomeSummaryResponse(Instant asOf, String state, Counts counts, CurrentTopic currentTopic) {
    public record Counts(long completedLessons, long inProgressLessons) {}

    public record CurrentTopic(
            String topicId,
            String titleEn,
            String titleVi,
            GrammarLevel level,
            int completedLessons,
            int totalLessons,
            Lesson lesson) {}

    public record Lesson(
            String lessonId,
            String titleEn,
            String titleVi,
            String status,
            Integer lastScore,
            Integer bestScore,
            int maxScore) {}
}

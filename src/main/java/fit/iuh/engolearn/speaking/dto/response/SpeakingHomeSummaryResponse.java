package fit.iuh.engolearn.speaking.dto.response;

import java.time.Instant;

public record SpeakingHomeSummaryResponse(
        Instant asOf, String state, long sessionCount, long speechDurationMs, LatestSession latestSession) {
    public record LatestSession(
            String sessionId,
            String title,
            Instant createdAt,
            Instant endedAt,
            String status,
            long speechDurationMs,
            String assessmentStatus,
            Criteria criteria) {}

    public record Criteria(Criterion pronunciation, Criterion fluency, Criterion grammar, Criterion vocabulary) {}

    public record Criterion(String status, Double score, int maxScore, String reason) {}
}

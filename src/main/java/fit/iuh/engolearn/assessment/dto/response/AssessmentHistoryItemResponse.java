package fit.iuh.engolearn.assessment.dto.response;

import jakarta.validation.constraints.*;
import java.time.Instant;

public record AssessmentHistoryItemResponse(
        String id,
        String status,
        Instant finishedAt,
        String series,
        Integer paperVersion,
        Integer score,
        String level) {}

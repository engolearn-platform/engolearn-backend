package fit.iuh.engolearn.assessment.dto.response;

import fit.iuh.engolearn.quota.contract.dto.AvailabilityResultDto;
import jakarta.validation.constraints.*;
import java.time.Instant;

public record AssessmentPreparationResponse(
        boolean baselineValid,
        Instant eligibleAt,
        boolean cooldownSatisfied,
        AvailabilityResultDto quota,
        String activeAttemptId,
        boolean paperAvailable,
        boolean developmentData,
        String initialLevel,
        String currentLevel,
        String highestLevel) {}

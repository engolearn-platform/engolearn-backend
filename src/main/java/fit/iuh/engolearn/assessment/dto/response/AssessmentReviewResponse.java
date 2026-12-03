package fit.iuh.engolearn.assessment.dto.response;

import jakarta.validation.constraints.*;
import java.util.List;

public record AssessmentReviewResponse(
        AssessmentResultResponse result, List<AssessmentReviewQuestionResponse> questions) {}

package fit.iuh.engolearn.assessment.dto.response;

import jakarta.validation.constraints.*;
import java.util.List;

public record AssessmentQuestionResponse(
        int number, String prompt, List<String> options, Integer selected, String passage) {}

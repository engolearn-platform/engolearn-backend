package fit.iuh.engolearn.assessment.dto.response;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public record AssessmentResultResponse(
        String id,
        String status,
        Instant submittedAt,
        String series,
        int paperVersion,
        Integer correct,
        Integer score,
        Integer readingCorrect,
        Integer listeningCorrect,
        String level,
        String initialLevel,
        String currentLevel,
        String highestLevel,
        List<AssessmentSkillResponse> skills,
        int measuredSkills,
        boolean fullAnalysis,
        boolean developmentData) {}

package fit.iuh.engolearn.learningpath.controller;

import fit.iuh.engolearn.learningpath.dto.response.LearningPathHomeSummaryResponse;
import fit.iuh.engolearn.learningpath.service.LearningPathHomeSummaryService;
import fit.iuh.engolearn.shared.web.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class LearningPathHomeSummaryController {
    private final LearningPathHomeSummaryService service;

    @GetMapping("/api/learning-paths/home-summary")
    public ApiResponse<LearningPathHomeSummaryResponse> summary(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return ApiResponse.ok(service.summary());
    }
}

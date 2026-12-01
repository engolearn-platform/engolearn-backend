package fit.iuh.engolearn.assessment.controller;

import fit.iuh.engolearn.assessment.dto.response.AssessmentHomeSummaryResponse;
import fit.iuh.engolearn.assessment.service.AssessmentHomeSummaryService;
import fit.iuh.engolearn.shared.web.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AssessmentHomeSummaryController {
    private final AssessmentHomeSummaryService service;

    @GetMapping("/api/v1/assessment/home-summary")
    public ApiResponse<AssessmentHomeSummaryResponse> summary(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return ApiResponse.ok(service.summary());
    }
}

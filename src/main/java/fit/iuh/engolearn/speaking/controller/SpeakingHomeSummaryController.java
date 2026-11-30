package fit.iuh.engolearn.speaking.controller;

import fit.iuh.engolearn.shared.web.ApiResponse;
import fit.iuh.engolearn.speaking.dto.response.SpeakingHomeSummaryResponse;
import fit.iuh.engolearn.speaking.service.SpeakingHomeSummaryService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class SpeakingHomeSummaryController {
    private final SpeakingHomeSummaryService service;

    @GetMapping("/api/v1/speaking/home-summary")
    public ApiResponse<SpeakingHomeSummaryResponse> summary(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return ApiResponse.ok(service.summary());
    }
}

package fit.iuh.engolearn.topic.controller;

import fit.iuh.engolearn.shared.web.ApiResponse;
import fit.iuh.engolearn.topic.dto.response.TopicHomeSummaryResponse;
import fit.iuh.engolearn.topic.service.TopicHomeSummaryService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class TopicHomeSummaryController {
    private final TopicHomeSummaryService service;

    @GetMapping("/api/v1/topics/home-summary")
    public ApiResponse<TopicHomeSummaryResponse> summary(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return ApiResponse.ok(service.summary());
    }
}

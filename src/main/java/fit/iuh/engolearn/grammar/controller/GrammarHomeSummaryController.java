package fit.iuh.engolearn.grammar.controller;

import fit.iuh.engolearn.grammar.dto.response.GrammarHomeSummaryResponse;
import fit.iuh.engolearn.grammar.service.GrammarHomeSummaryService;
import fit.iuh.engolearn.shared.web.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class GrammarHomeSummaryController {
    private final GrammarHomeSummaryService service;

    @GetMapping("/api/v1/grammar/home-summary")
    public ApiResponse<GrammarHomeSummaryResponse> summary(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return ApiResponse.ok(service.homeSummary());
    }
}

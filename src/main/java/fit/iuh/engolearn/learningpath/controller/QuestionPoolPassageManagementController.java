package fit.iuh.engolearn.learningpath.controller;

import fit.iuh.engolearn.learningpath.dto.request.CreateQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.dto.request.DeleteQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.dto.request.ListQuestionPoolPassagesRequest;
import fit.iuh.engolearn.learningpath.dto.request.PublishQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.dto.request.RetireQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.dto.request.UpdateQuestionPoolPassageRequest;
import fit.iuh.engolearn.learningpath.dto.response.DeleteQuestionPoolPassageResponse;
import fit.iuh.engolearn.learningpath.dto.response.PublishQuestionPoolPassageResponse;
import fit.iuh.engolearn.learningpath.dto.response.QuestionPoolPassageDetailResponse;
import fit.iuh.engolearn.learningpath.dto.response.QuestionPoolPassageListResponse;
import fit.iuh.engolearn.learningpath.dto.response.QuestionPoolPassageReadinessResponse;
import fit.iuh.engolearn.learningpath.dto.response.QuestionPoolPassageResponse;
import fit.iuh.engolearn.learningpath.dto.response.RetireQuestionPoolPassageResponse;
import fit.iuh.engolearn.learningpath.service.QuestionPoolPassageManagementService;
import fit.iuh.engolearn.learningpath.service.QuestionPoolPassageReadinessService;
import fit.iuh.engolearn.shared.web.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/management/learning-paths/passages")
@RequiredArgsConstructor
public class QuestionPoolPassageManagementController {
    private final QuestionPoolPassageManagementService passages;
    private final QuestionPoolPassageReadinessService readiness;

    @PostMapping(value = "/{passageId}/retire", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<RetireQuestionPoolPassageResponse> retire(
            @PathVariable @NotBlank @Size(max = 100) String passageId,
            @Valid @RequestBody RetireQuestionPoolPassageRequest request) {
        return ApiResponse.ok(passages.retire(passageId, request));
    }

    @PostMapping(value = "/{passageId}/publish", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<PublishQuestionPoolPassageResponse> publish(
            @PathVariable @NotBlank @Size(max = 100) String passageId,
            @Valid @RequestBody PublishQuestionPoolPassageRequest request) {
        return ApiResponse.ok(passages.publish(passageId, request));
    }

    @GetMapping("/{passageId}/readiness")
    public ApiResponse<QuestionPoolPassageReadinessResponse> readiness(
            @PathVariable @NotBlank @Size(max = 100) String passageId, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return ApiResponse.ok(readiness.check(passageId));
    }

    @GetMapping
    public ApiResponse<QuestionPoolPassageListResponse> list(
            @Valid @ModelAttribute ListQuestionPoolPassagesRequest request) {
        return ApiResponse.ok(passages.list(request));
    }

    @GetMapping("/{passageId}")
    public ApiResponse<QuestionPoolPassageDetailResponse> detail(
            @PathVariable @NotBlank @Size(max = 100) String passageId, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return ApiResponse.ok(passages.detail(passageId));
    }

    @DeleteMapping("/{passageId}")
    public ApiResponse<DeleteQuestionPoolPassageResponse> delete(
            @PathVariable @NotBlank @Size(max = 100) String passageId,
            @Valid @ModelAttribute DeleteQuestionPoolPassageRequest request) {
        return ApiResponse.ok(passages.delete(passageId, request.revision()));
    }

    @PatchMapping(value = "/{passageId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<QuestionPoolPassageResponse> update(
            @PathVariable @NotBlank @Size(max = 100) String passageId,
            @Valid @RequestPart("passage") UpdateQuestionPoolPassageRequest request,
            @RequestPart(value = "audio", required = false) MultipartFile audio)
            throws IOException {
        try (var input = audio == null ? null : audio.getInputStream()) {
            return ApiResponse.ok(passages.update(
                    passageId,
                    request,
                    input,
                    audio == null ? null : audio.getOriginalFilename(),
                    audio == null ? null : audio.getContentType(),
                    audio == null ? 0 : audio.getSize()));
        }
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<QuestionPoolPassageResponse> create(
            @Valid @RequestPart("passage") CreateQuestionPoolPassageRequest request,
            @RequestPart(value = "audio", required = false) MultipartFile audio)
            throws IOException {
        try (var input = audio == null ? null : audio.getInputStream()) {
            return ApiResponse.ok(passages.create(
                    request,
                    input,
                    audio == null ? null : audio.getOriginalFilename(),
                    audio == null ? null : audio.getContentType(),
                    audio == null ? 0 : audio.getSize()));
        }
    }
}

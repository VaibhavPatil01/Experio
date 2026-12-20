package com.experio.ai.resume;

import com.experio.ai.quota.AiFeature;
import com.experio.ai.quota.AiQuota;
import com.experio.ai.quota.QuotaStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.util.UUID;

/**
 * Resume analyzer: upload a resume with a target, get a structured review.
 * <p>
 * <b>Asynchronous:</b> an analysis takes 10 - 60 seconds, far too long to hold an HTTP request open
 * (gateways and browsers time out, and a lost connection would lose the result). So POST only accepts
 * the job: {@code 202 Accepted} with a Location; the client polls {@code GET .../{id}} until the status
 * is COMPLETED or FAILED. An identical request (same file, same target) returns the existing analysis
 * with {@code 200 OK} instead and costs nothing.
 */
@RestController
@RequestMapping("/api/{version}/ai/resume")
class ResumeController {

    private final ResumeAnalysisService service;
    private final AiQuota quota;

    ResumeController(ResumeAnalysisService service, AiQuota quota) {
        this.service = service;
        this.quota = quota;
    }

    /** multipart/form-data: {@code file} (PDF or DOCX, max 5 MB) plus the target fields. */
    @PostMapping(path = "/analyses", version = "1", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<ResumeResponses.Analysis> analyze(@AuthenticationPrincipal Jwt jwt,
                                                     @RequestPart("file") MultipartFile file,
                                                     @RequestParam @NotBlank @Size(max = 100) String targetRole,
                                                     @RequestParam(required = false) @Size(max = 100) String targetCompany,
                                                     @RequestParam(required = false) @Size(max = 5000) String jobDescription)
            throws IOException {
        ResumeAnalysisService.Submission submission = service.submit(userId(jwt), file.getOriginalFilename(),
                file.getBytes(), new ResumeAnalysisService.Target(targetRole, targetCompany, jobDescription));
        return respond(submission);
    }

    /** Same resume, another target (or the same target again after a failure), without a new upload. */
    @PostMapping(path = "/analyses/{id}/reanalyze", version = "1")
    ResponseEntity<ResumeResponses.Analysis> reanalyze(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                                       @Valid @RequestBody TargetRequest body) {
        ResumeAnalysisService.Submission submission = service.reanalyze(userId(jwt), id,
                new ResumeAnalysisService.Target(body.targetRole(), body.targetCompany(), body.jobDescription()));
        return respond(submission);
    }

    /** A failed analysis, again with the same target: the "Retry" button. 409 unless it failed. */
    @PostMapping(path = "/analyses/{id}/retry", version = "1")
    ResponseEntity<ResumeResponses.Analysis> retry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return respond(service.retry(userId(jwt), id));
    }

    @GetMapping(path = "/analyses", version = "1")
    ResumeResponses.Page list(@AuthenticationPrincipal Jwt jwt,
                              @RequestParam(required = false) @Min(1) @Max(50) Integer limit,
                              @RequestParam(required = false) @Size(max = 200) String cursor) {
        return service.list(userId(jwt), limit, cursor);
    }

    @GetMapping(path = "/analyses/{id}", version = "1")
    ResumeResponses.Analysis get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResumeResponses.Analysis.from(service.get(userId(jwt), id));
    }

    /** Deletes the analysis together with the stored resume text. */
    @DeleteMapping(path = "/analyses/{id}", version = "1")
    ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.delete(userId(jwt), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping(path = "/quota", version = "1")
    QuotaStatus quota(@AuthenticationPrincipal Jwt jwt) {
        return quota.status(userId(jwt), AiFeature.RESUME);
    }

    private static ResponseEntity<ResumeResponses.Analysis> respond(ResumeAnalysisService.Submission submission) {
        ResumeResponses.Analysis body = ResumeResponses.Analysis.from(submission.analysis());
        if (submission.reused()) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.accepted()
                .location(ServletUriComponentsBuilder.fromCurrentContextPath()
                        .path("/api/v1/ai/resume/analyses/{id}").buildAndExpand(body.id()).toUri())
                .body(body);
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    record TargetRequest(@NotBlank @Size(max = 100) String targetRole,
                         @Size(max = 100) String targetCompany,
                         @Size(max = 5000) String jobDescription) {
    }
}

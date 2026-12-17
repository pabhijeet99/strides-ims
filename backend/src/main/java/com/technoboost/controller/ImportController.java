package com.technoboost.controller;

import com.technoboost.common.PageRequestParams;
import com.technoboost.dto.response.ApiResponse;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.imports.ImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.util.Map;

@Tag(name = "Imports", description = "Excel upload, validation, reconciliation and publication")
@RestController
@RequestMapping("/api/v1/imports")
@RequiredArgsConstructor
public class ImportController {

    private final ImportService imports;

    public record SubmitRequest(String justification) {
    }

    public record IssueStatusRequest(String status, String note) {
    }

    @Operation(summary = "Upload an IQVIA .xlsx extract; validation runs in the background")
    @PreAuthorize(Roles.STEWARD)
    @PostMapping(consumes = "multipart/form-data")
    public ApiResponse<ImportService.BatchSummary> upload(@RequestParam("file") MultipartFile file) {
        return ApiResponse.success("File received; validation started", imports.upload(file));
    }

    @PreAuthorize(Roles.IMPORT_READ)
    @GetMapping
    public ApiResponse<PagedResponse<ImportService.BatchSummary>> list(@RequestParam(required = false) String status,
            @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResponse.success("OK", imports.list(status, q, PageRequestParams.of(page, size, null, "desc")));
    }

    @PreAuthorize(Roles.IMPORT_READ)
    @GetMapping("/{id}")
    public ApiResponse<ImportService.BatchDetail> get(@PathVariable long id) {
        return ApiResponse.success("OK", imports.get(id));
    }

    @PreAuthorize(Roles.IMPORT_READ)
    @GetMapping("/{id}/issues")
    public ApiResponse<PagedResponse<ImportService.IssueRow>> issues(@PathVariable long id,
            @RequestParam(required = false) String severity, @RequestParam(required = false) String rule,
            @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResponse.success("OK", imports.issues(id, severity, rule, q, PageRequestParams.of(page, size, null, "asc")));
    }

    @PreAuthorize(Roles.STEWARD)
    @PatchMapping("/issues/{issueId}")
    public ApiResponse<Void> issueStatus(@PathVariable long issueId, @RequestBody IssueStatusRequest r) {
        imports.updateIssueStatus(issueId, r.status(), r.note());
        return ApiResponse.success("Issue updated");
    }

    @Operation(summary = "Submit a validated batch for publication approval (maker)")
    @PreAuthorize(Roles.STEWARD)
    @PostMapping("/{id}/submit")
    public ApiResponse<Map<String, Object>> submit(@PathVariable long id, @RequestBody SubmitRequest r) {
        long rid = imports.submit(id, r.justification());
        return ApiResponse.success("Submitted for approval", Map.of("approvalRequestId", rid));
    }

    @Operation(summary = "Download the original uploaded file (read-only copy)")
    @PreAuthorize(Roles.GOVERNANCE)
    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable long id) throws Exception {
        var path = imports.storedFile(id);
        if (!Files.exists(path)) throw new com.technoboost.exception.ResourceNotFoundException("Stored file is not available");
        return Downloads.xlsx(imports.get(id).batch().fileName(), Files.readAllBytes(path));
    }
}

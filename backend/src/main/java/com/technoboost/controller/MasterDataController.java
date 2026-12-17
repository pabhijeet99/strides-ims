package com.technoboost.controller;

import com.technoboost.common.PageRequestParams;
import com.technoboost.dto.response.ApiResponse;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.masterdata.MasterDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "Master data", description = "Families, molecules, corporations, manufacturers, channels, forms, products and SKUs")
@RestController
@RequestMapping("/api/v1/master-data")
@PreAuthorize(Roles.ANALYTICS)
@RequiredArgsConstructor
public class MasterDataController {

    private final MasterDataService service;

    public record ChangeRequest(Map<String, Object> values, Long version, String justification) {
    }

    public record DeleteRequest(String justification) {
    }

    @Operation(summary = "Master data types with field metadata and counts")
    @GetMapping
    public ApiResponse<List<Map<String, Object>>> catalogue() {
        return ApiResponse.success("OK", service.catalogue());
    }

    @GetMapping("/{type}")
    public ApiResponse<PagedResponse<Map<String, Object>>> list(@PathVariable String type,
            @RequestParam(required = false) String q, @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort, @RequestParam(required = false) String dir,
            @RequestParam Map<String, String> all) {
        Map<String, String> filters = new HashMap<>(all);
        List.of("q", "active", "page", "size", "sort", "dir").forEach(filters::remove);
        return ApiResponse.success("OK", service.list(type, q, active, filters, PageRequestParams.of(page, size, sort, dir)));
    }

    @GetMapping("/{type}/options")
    public ApiResponse<List<Map<String, Object>>> options(@PathVariable String type, @RequestParam(required = false) String q,
                                                          @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.success("OK", service.options(type, q, limit));
    }

    @GetMapping("/{type}/{id}")
    public ApiResponse<Map<String, Object>> get(@PathVariable String type, @PathVariable long id) {
        return ApiResponse.success("OK", service.get(type, id));
    }

    @Operation(summary = "Request a new record (goes to an approver)")
    @PreAuthorize(Roles.STEWARD)
    @PostMapping("/{type}")
    public ApiResponse<MasterDataService.ChangeResult> create(@PathVariable String type, @RequestBody ChangeRequest r) {
        return ApiResponse.success("Submitted for approval", service.requestCreate(type, r.values(), r.justification()));
    }

    @Operation(summary = "Request a change (goes to an approver); send the version you loaded")
    @PreAuthorize(Roles.STEWARD)
    @PutMapping("/{type}/{id}")
    public ApiResponse<MasterDataService.ChangeResult> update(@PathVariable String type, @PathVariable long id,
                                                              @RequestBody ChangeRequest r) {
        return ApiResponse.success("Submitted for approval",
                service.requestUpdate(type, id, r.values() == null ? Map.of() : r.values(), r.version(), r.justification()));
    }

    @Operation(summary = "Request a soft delete (only for records not used by the published dataset)")
    @PreAuthorize(Roles.STEWARD)
    @DeleteMapping("/{type}/{id}")
    public ApiResponse<MasterDataService.ChangeResult> delete(@PathVariable String type, @PathVariable long id,
                                                              @RequestBody(required = false) DeleteRequest r) {
        return ApiResponse.success("Submitted for approval", service.requestDelete(type, id, r == null ? null : r.justification()));
    }

    @GetMapping("/{type}/export")
    public ResponseEntity<byte[]> export(@PathVariable String type, @RequestParam(required = false) String q,
                                         @RequestParam(required = false) Boolean active) throws Exception {
        return Downloads.xlsx(type + ".xlsx", service.export(type, q, active));
    }

    @Operation(summary = "Bulk upload from the exported template; dryRun=true validates only")
    @PreAuthorize(Roles.STEWARD)
    @PostMapping(value = "/{type}/bulk", consumes = "multipart/form-data")
    public ApiResponse<MasterDataService.BulkPreview> bulk(@PathVariable String type, @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "true") boolean dryRun, @RequestParam(required = false) String justification)
            throws Exception {
        return ApiResponse.success(dryRun ? "Validated" : "Submitted for approval", service.bulkUpload(type, file, dryRun, justification));
    }
}

package com.technoboost.controller;

import com.technoboost.dto.response.ApiResponse;
import com.technoboost.report.ReportService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Reports", description = "Standard reports with on-screen preview and Excel export")
@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize(Roles.ANALYTICS)
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reports;

    @GetMapping
    public ApiResponse<List<ReportService.ReportDef>> catalogue() {
        return ApiResponse.success("OK", reports.catalogue());
    }

    @GetMapping("/{id}")
    public ApiResponse<ReportService.ReportData> preview(@PathVariable String id, @ModelAttribute MarketFilterParams f,
                                                         @RequestParam(defaultValue = "500") int limit) {
        return ApiResponse.success("OK", reports.build(id, f.toFilter(), Math.max(1, Math.min(limit, 2000))));
    }

    @GetMapping("/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable String id, @ModelAttribute MarketFilterParams f) throws Exception {
        return Downloads.xlsx(id + ".xlsx", reports.export(id, f.toFilter()));
    }
}

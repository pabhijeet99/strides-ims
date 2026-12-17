package com.technoboost.controller;

import com.technoboost.ai.AiGateway;
import com.technoboost.ai.AssistantService;
import com.technoboost.ai.InsightService;
import com.technoboost.common.PageRequestParams;
import com.technoboost.dto.response.ApiResponse;
import com.technoboost.dto.response.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "AI", description = "Read-only assistant and reviewable insights (LIVE or clearly labelled DEMO mode)")
@RestController
@RequestMapping("/api/v1/ai")
@PreAuthorize(Roles.ANALYTICS)
@RequiredArgsConstructor
public class AiController {

    private final AiGateway gateway;
    private final AssistantService assistant;
    private final InsightService insights;

    public record AskRequest(String question, MarketFilterParams filter) {
    }

    public record ReviewRequest(boolean accept, String comment) {
    }

    @Operation(summary = "AI mode (LIVE/DEMO), provider and reason")
    @GetMapping("/status")
    public ApiResponse<AiGateway.Status> status() {
        return ApiResponse.success("OK", gateway.status());
    }

    @Operation(summary = "Ask a question about the published data; returns data, sources and a separate interpretation")
    @PostMapping("/ask")
    public ApiResponse<AssistantService.Answer> ask(@RequestBody AskRequest r) {
        return ApiResponse.success("OK", assistant.ask(r.question(), r.filter() == null ? null : r.filter().toFilter()));
    }

    @GetMapping("/history")
    public ApiResponse<PagedResponse<Map<String, Object>>> history(@RequestParam(defaultValue = "false") boolean all,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        boolean admin = com.technoboost.common.CurrentUser.isAdmin();
        return ApiResponse.success("OK", assistant.history(all && admin, PageRequestParams.of(page, size, null, "desc")));
    }

    @GetMapping("/insights")
    public ApiResponse<PagedResponse<Map<String, Object>>> insights(@RequestParam(required = false) String status,
            @RequestParam(required = false) String category, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResponse.success("OK", insights.list(status, category, PageRequestParams.of(page, size, null, "asc")));
    }

    @Operation(summary = "Accept or dismiss an insight (human review)")
    @PreAuthorize(Roles.REVIEWER)
    @PostMapping("/insights/{id}/review")
    public ApiResponse<Map<String, Object>> review(@PathVariable long id, @RequestBody ReviewRequest r) {
        return ApiResponse.success("Reviewed", insights.review(id, r.accept(), r.comment()));
    }

    @PreAuthorize("hasAnyRole('ANALYST','ADMIN')")
    @PostMapping("/insights/regenerate")
    public ApiResponse<Map<String, Object>> regenerate() {
        return ApiResponse.success("Insights regenerated", Map.of("count", insights.regenerate()));
    }
}

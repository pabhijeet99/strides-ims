package com.technoboost.controller;

import com.technoboost.common.CurrentUser;
import com.technoboost.common.PageRequestParams;
import com.technoboost.dto.response.ApiResponse;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.workflow.ApprovalDecisionService;
import com.technoboost.workflow.ApprovalRequestService;
import com.technoboost.workflow.ApprovalRequestService.ApprovalRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "Approvals", description = "Maker-checker requests and e-signature decisions")
@RestController
@RequestMapping("/api/v1/approvals")
@PreAuthorize(Roles.ANY)
@RequiredArgsConstructor
public class ApprovalController {

    private final ApprovalRequestService requests;
    private final ApprovalDecisionService decisions;

    public record DecisionRequest(boolean approve, @NotBlank String password, String comment) {
    }

    @Operation(summary = "List requests; non-approvers only see their own")
    @GetMapping
    public ApiResponse<PagedResponse<ApprovalRequest>> list(@RequestParam(required = false) String status,
            @RequestParam(required = false) String type, @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        boolean approver = CurrentUser.hasRole("ROLE_APPROVER") || CurrentUser.isAdmin();
        return ApiResponse.success("OK", requests.search(status, type, mine || !approver, q,
                PageRequestParams.of(page, size, null, "desc")));
    }

    @GetMapping("/pending-count")
    public ApiResponse<Map<String, Long>> pending() {
        boolean approver = CurrentUser.hasRole("ROLE_APPROVER") || CurrentUser.isAdmin();
        return ApiResponse.success("OK", Map.of("pending", approver ? requests.pendingCount() : 0L));
    }

    @GetMapping("/{id}")
    public ApiResponse<ApprovalRequest> get(@PathVariable long id) {
        ApprovalRequest r = requests.get(id);
        boolean approver = CurrentUser.hasRole("ROLE_APPROVER") || CurrentUser.isAdmin();
        if (!approver && !r.requestedById().equals(CurrentUser.id())) {
            throw new com.technoboost.exception.ForbiddenException("You can only view your own requests");
        }
        return ApiResponse.success("OK", r);
    }

    @Operation(summary = "Approve or reject with electronic signature (password re-entry). The requester cannot decide.")
    @PreAuthorize(Roles.APPROVER)
    @PostMapping("/{id}/decision")
    public ApiResponse<ApprovalRequest> decide(@PathVariable long id, @Valid @RequestBody DecisionRequest r) {
        return ApiResponse.success(r.approve() ? "Approved and applied" : "Rejected",
                decisions.decide(id, r.approve(), r.password(), r.comment()));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Void> cancel(@PathVariable long id) {
        requests.cancel(id);
        return ApiResponse.success("Request cancelled");
    }
}

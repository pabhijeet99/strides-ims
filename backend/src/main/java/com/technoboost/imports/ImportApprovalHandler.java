package com.technoboost.imports;

import com.technoboost.workflow.ApprovalHandler;
import com.technoboost.workflow.ApprovalRequestService;
import com.technoboost.workflow.ApprovalRequestService.ApprovalRequest;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Publishes (or rejects) an import batch when its approval request is decided. */
@Component
public class ImportApprovalHandler implements ApprovalHandler {

    private final ImportService importService;

    public ImportApprovalHandler(@Lazy ImportService importService) {
        this.importService = importService;
    }

    @Override
    public boolean supports(String requestType) {
        return ApprovalRequestService.IMPORT_PUBLISH.equals(requestType);
    }

    @Override
    public void apply(ApprovalRequest request, Long approverId, String approverName) {
        importService.publish(request.entityId(), approverId, approverName);
    }

    @Override
    public void rejected(ApprovalRequest request, String reason) {
        importService.reject(request.entityId(), reason);
    }
}

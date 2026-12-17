package com.technoboost.masterdata;

import com.technoboost.workflow.ApprovalHandler;
import com.technoboost.workflow.ApprovalRequestService.ApprovalRequest;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Applies approved master data changes. */
@Component
public class MasterDataApprovalHandler implements ApprovalHandler {

    private final MasterDataService service;

    public MasterDataApprovalHandler(@Lazy MasterDataService service) {
        this.service = service;
    }

    @Override
    public boolean supports(String requestType) {
        return requestType != null && requestType.startsWith("MASTER_");
    }

    @Override
    public void apply(ApprovalRequest request, Long approverId, String approverName) {
        service.apply(request.requestType(), request.entityType(), request.entityId(), request.payload(), approverName);
    }
}

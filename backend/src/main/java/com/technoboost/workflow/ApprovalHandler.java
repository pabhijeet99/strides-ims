package com.technoboost.workflow;

import com.technoboost.workflow.ApprovalRequestService.ApprovalRequest;

/** Applies (or rejects) the business change behind an approval request. */
public interface ApprovalHandler {

    /** @return true if this handler processes the given request type */
    boolean supports(String requestType);

    /** Called inside the decision transaction when the checker approves. */
    void apply(ApprovalRequest request, Long approverId, String approverName);

    /** Called inside the decision transaction when the checker rejects. */
    default void rejected(ApprovalRequest request, String reason) {
    }
}

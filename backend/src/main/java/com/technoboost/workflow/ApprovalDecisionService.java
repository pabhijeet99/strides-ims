package com.technoboost.workflow;

import com.technoboost.common.CurrentUser;
import com.technoboost.exception.BadRequestException;
import com.technoboost.exception.ForbiddenException;
import com.technoboost.repository.UserRepository;
import com.technoboost.system.HistoryService;
import com.technoboost.system.NotificationService;
import com.technoboost.workflow.ApprovalRequestService.ApprovalRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Checker decision with electronic signature: the approver re-enters their
 * password and the meaning of the signature (Approved / Rejected) is stored
 * with name, date and time. Makers can never approve their own requests.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApprovalDecisionService {

    private final ApprovalRequestService requests;
    private final List<ApprovalHandler> handlers;
    private final NamedParameterJdbcTemplate jdbc;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final HistoryService history;
    private final NotificationService notifications;

    @Transactional
    public ApprovalRequest decide(long id, boolean approve, String password, String comment) {
        ApprovalRequest r = requests.get(id);
        if (!"PENDING".equals(r.status())) throw new BadRequestException("This request has already been decided");
        Long uid = CurrentUser.id();
        if (uid == null) throw new ForbiddenException("Authentication required");
        if (uid.equals(r.requestedById())) {
            throw new ForbiddenException("Maker-checker: you cannot approve or reject your own request");
        }
        String hash = users.findById(uid).orElseThrow(() -> new ForbiddenException("User not found")).getPassword();
        if (password == null || !passwordEncoder.matches(password, hash)) {
            history.record("APPROVAL_REQUEST", id, "SIGNATURE_FAILED", null, null, "Invalid password on e-signature");
            throw new BadRequestException("Electronic signature failed: password is incorrect");
        }
        if (!approve && (comment == null || comment.isBlank())) {
            throw new BadRequestException("A reason is required to reject a request");
        }
        String meaning = approve ? "Approved" : "Rejected";
        ApprovalHandler handler = handlers.stream().filter(h -> h.supports(r.requestType())).findFirst()
                .orElseThrow(() -> new BadRequestException("No handler for request type " + r.requestType()));
        if (approve) {
            handler.apply(r, uid, CurrentUser.displayName());
        } else {
            handler.rejected(r, comment);
        }
        int updated = jdbc.update("""
                UPDATE wf_approval_request SET status = :st, decided_by_id = :uid, decided_by_name = :name, decided_at = :now,
                  decision_comment = :c, signature_meaning = :m, last_modified_date = :now, updated_by = :email, version = version + 1
                WHERE id = :id AND status = 'PENDING' AND version = :v""",
                new MapSqlParameterSource().addValue("st", approve ? "APPROVED" : "REJECTED").addValue("uid", uid)
                        .addValue("name", CurrentUser.displayName()).addValue("now", LocalDateTime.now())
                        .addValue("c", comment).addValue("m", meaning).addValue("email", CurrentUser.email())
                        .addValue("id", id).addValue("v", r.version()));
        if (updated != 1) throw new BadRequestException("The request was changed by someone else; reload and try again");
        history.record("APPROVAL_REQUEST", id, approve ? "APPROVE" : "REJECT", null,
                Map.of("signatureMeaning", meaning, "signedBy", CurrentUser.displayName()), comment);
        notifications.notifyUser(r.requestedById(), "Request " + meaning.toLowerCase() + ": " + r.title(),
                (approve ? "Approved by " : "Rejected by ") + CurrentUser.displayName() + (comment == null || comment.isBlank() ? "" : " — " + comment),
                approve ? "SUCCESS" : "ERROR", "/approvals?id=" + id);
        log.info("Approval request {} {} by {}", id, meaning, CurrentUser.email());
        return requests.get(id);
    }
}

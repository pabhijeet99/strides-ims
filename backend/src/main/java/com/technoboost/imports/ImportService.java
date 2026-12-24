package com.technoboost.imports;

import com.technoboost.common.CurrentUser;
import com.technoboost.common.Json;
import com.technoboost.common.PageRequestParams;
import com.technoboost.common.SqlWhere;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.enums.Role;
import com.technoboost.exception.BadRequestException;
import com.technoboost.exception.ResourceNotFoundException;
import com.technoboost.market.BatchContext;
import com.technoboost.system.HistoryService;
import com.technoboost.system.NotificationService;
import com.technoboost.workflow.ApprovalRequestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Import batch lifecycle: upload → validate → submit → (approve) publish / reject. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImportService {

    private final NamedParameterJdbcTemplate jdbc;
    private final Json json;
    private final ImportProcessor processor;
    private final ApprovalRequestService approvals;
    private final HistoryService history;
    private final NotificationService notifications;
    private final BatchContext batchContext;
    private final ApplicationEventPublisher events;
    private final com.technoboost.market.ProductVariantRegistry variantIds;

    @Value("${app.import.storage-dir:./data/imports}")
    private String storageDir;

    @Value("${app.import.max-file-mb:50}")
    private long maxFileMb;

    public record BatchSummary(Long id, String fileName, Long fileSize, String fileSha256, String sheetName,
                               String periodLabel, String status, int totalRows, int loadedRows, int errorRows,
                               int warningRows, BigDecimal dqScore, String reconciliationStatus, String message,
                               String uploadedByName, LocalDateTime uploadedAt, String approvedByName,
                               LocalDateTime approvedAt, LocalDateTime publishedAt, Long processingMs) {
    }

    public record BatchDetail(BatchSummary batch, Object sourceTotals, Object loadedTotals,
                              List<Map<String, Object>> issueSummary, Long approvalRequestId, boolean duplicateFile) {
    }

    public record IssueRow(Long id, Integer rowNo, String severity, String ruleCode, String fieldName,
                           String fieldValue, String message, String status) {
    }

    /** Stores the upload unchanged, records its SHA-256 and starts asynchronous validation. */
    public BatchSummary upload(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new BadRequestException("Choose a file to upload");
        String name = file.getOriginalFilename() == null ? "upload.xlsx" : Path.of(file.getOriginalFilename()).getFileName().toString();
        if (!name.toLowerCase().endsWith(".xlsx")) throw new BadRequestException("Only .xlsx workbooks are supported");
        if (file.getSize() > maxFileMb * 1024 * 1024) throw new BadRequestException("File is larger than " + maxFileMb + " MB");
        try {
            Path dir = Path.of(storageDir).toAbsolutePath();
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, "upload-", ".xlsx");
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(file.getInputStream(), md)) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            String sha = HexFormat.of().formatHex(md.digest());
            long id = createBatch(name, file.getSize(), sha, CurrentUser.id(), CurrentUser.displayName());
            Path stored = dir.resolve(id + "_" + sha.substring(0, 12) + ".xlsx");
            Files.move(tmp, stored, StandardCopyOption.REPLACE_EXISTING);
            stored.toFile().setReadOnly();
            history.record("IMPORT_BATCH", id, "UPLOAD", null, Map.of("file", name, "sha256", sha, "size", file.getSize()), null);
            processor.processAsync(id, stored, CurrentUser.email(), CurrentUser.id());
            return get(id).batch();
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            throw new BadRequestException("Could not store the uploaded file: " + e.getMessage());
        }
    }

    /** Used by the bootstrap loader: imports a workbook from disk synchronously (file is only read). */
    public long importFromPath(Path source, String actorName) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(Files.newInputStream(source), md)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        String sha = HexFormat.of().formatHex(md.digest());
        long id = createBatch(source.getFileName().toString(), Files.size(source), sha, null, actorName);
        history.recordAs("IMPORT_BATCH", id, "BOOTSTRAP_IMPORT", null,
                Map.of("file", source.getFileName().toString(), "sha256", sha), "Initial load at first start-up", actorName);
        processor.process(id, source, actorName);
        return id;
    }

    private long createBatch(String name, long size, String sha, Long uid, String uname) {
        LocalDateTime now = LocalDateTime.now();
        Long id = jdbc.queryForObject("""
                INSERT INTO imp_batch (file_name, file_size, file_sha256, status, uploaded_by_id, uploaded_by_name,
                  created_by, created_date, version) VALUES (:n, :s, :h, 'VALIDATING', :uid, :uname, :by, :now, 0) RETURNING id""",
                new MapSqlParameterSource().addValue("n", name).addValue("s", size).addValue("h", sha)
                        .addValue("uid", uid).addValue("uname", uname).addValue("by", uname).addValue("now", now), Long.class);
        if (id == null) throw new IllegalStateException("Batch was not created");
        return id;
    }

    public PagedResponse<BatchSummary> list(String status, String q, PageRequestParams p) {
        SqlWhere w = new SqlWhere().add("is_deleted = FALSE").eq("status", "st", status)
                .ilike("file_name || ' ' || COALESCE(uploaded_by_name,'')", "q", q);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM imp_batch" + w.sql(), w.params(), Long.class);
        w.param("lim", p.size()).param("off", p.offset());
        List<BatchSummary> rows = jdbc.query("SELECT * FROM imp_batch" + w.sql() + " ORDER BY id DESC LIMIT :lim OFFSET :off",
                w.params(), (rs, i) -> map(rs));
        long t = total == null ? 0 : total;
        int pages = (int) Math.ceil(t / (double) p.size());
        return new PagedResponse<>(rows, p.page(), p.size(), t, pages, p.page() + 1 >= pages);
    }

    public BatchDetail get(long id) {
        List<Map<String, Object>> raw = jdbc.queryForList("SELECT source_totals, loaded_totals, file_sha256 FROM imp_batch WHERE id = :id",
                Map.of("id", id));
        if (raw.isEmpty()) throw new ResourceNotFoundException("Import batch", "id", id);
        BatchSummary s = jdbc.queryForObject("SELECT * FROM imp_batch WHERE id = :id", Map.of("id", id), (rs, i) -> map(rs));
        List<Map<String, Object>> summary = jdbc.queryForList("""
                SELECT severity, rule_code AS "ruleCode", COUNT(*) AS count, MIN(message) AS example
                FROM imp_issue WHERE batch_id = :id GROUP BY severity, rule_code
                ORDER BY CASE severity WHEN 'ERROR' THEN 0 WHEN 'WARNING' THEN 1 ELSE 2 END, COUNT(*) DESC""", Map.of("id", id));
        List<Long> req = jdbc.queryForList("""
                SELECT id FROM wf_approval_request WHERE entity_type = 'IMPORT_BATCH' AND entity_id = :id ORDER BY id DESC LIMIT 1""",
                Map.of("id", id), Long.class);
        Integer dup = jdbc.queryForObject("SELECT COUNT(*) FROM imp_batch WHERE file_sha256 = :h AND id <> :id",
                Map.of("h", raw.get(0).get("file_sha256"), "id", id), Integer.class);
        return new BatchDetail(s, json.read((String) raw.get(0).get("source_totals")), json.read((String) raw.get(0).get("loaded_totals")),
                summary, req.isEmpty() ? null : req.get(0), dup != null && dup > 0);
    }

    public PagedResponse<IssueRow> issues(long batchId, String severity, String rule, String q, PageRequestParams p) {
        SqlWhere w = new SqlWhere().add("batch_id = :b").param("b", batchId)
                .eq("severity", "sev", severity).eq("rule_code", "rule", rule)
                .ilike("COALESCE(message,'') || ' ' || COALESCE(field_value,'')", "q", q);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM imp_issue" + w.sql(), w.params(), Long.class);
        w.param("lim", p.size()).param("off", p.offset());
        List<IssueRow> rows = jdbc.query("SELECT * FROM imp_issue" + w.sql()
                        + " ORDER BY CASE severity WHEN 'ERROR' THEN 0 WHEN 'WARNING' THEN 1 ELSE 2 END, row_no NULLS FIRST, id LIMIT :lim OFFSET :off",
                w.params(), (rs, i) -> new IssueRow(rs.getLong("id"), (Integer) rs.getObject("row_no"), rs.getString("severity"),
                        rs.getString("rule_code"), rs.getString("field_name"), rs.getString("field_value"),
                        rs.getString("message"), rs.getString("status")));
        long t = total == null ? 0 : total;
        int pages = (int) Math.ceil(t / (double) p.size());
        return new PagedResponse<>(rows, p.page(), p.size(), t, pages, p.page() + 1 >= pages);
    }

    public List<IssueRow> allIssues(long batchId) {
        return issues(batchId, null, null, null, new PageRequestParams(0, 200_000, null, false)).content();
    }

    @Transactional
    public void updateIssueStatus(long issueId, String status, String note) {
        if (!List.of("OPEN", "ACKNOWLEDGED", "RESOLVED").contains(status)) throw new BadRequestException("Invalid status");
        int n = jdbc.update("""
                UPDATE imp_issue SET status = :s, resolution_note = :n, resolved_by = :u, resolved_at = :at WHERE id = :id""",
                new MapSqlParameterSource().addValue("s", status).addValue("n", note).addValue("u", CurrentUser.email())
                        .addValue("at", LocalDateTime.now()).addValue("id", issueId));
        if (n == 0) throw new ResourceNotFoundException("Issue", "id", issueId);
        history.record("IMPORT_ISSUE", issueId, "STATUS_" + status, null, Map.of("status", status), note);
    }

    /** Maker submits a validated, reconciled batch for checker approval. */
    @Transactional
    public long submit(long batchId, String justification) {
        BatchSummary b = get(batchId).batch();
        if (!"VALIDATED".equals(b.status())) throw new BadRequestException("Only validated batches can be submitted (status is " + b.status() + ")");
        if (!"MATCHED".equals(b.reconciliationStatus())) throw new BadRequestException("Reconciliation must match before submission");
        long reqId = approvals.create(ApprovalRequestService.IMPORT_PUBLISH, "IMPORT_BATCH", batchId,
                "Publish market data: " + b.fileName() + " (" + b.periodLabel() + ")",
                Map.of("batchId", batchId, "file", b.fileName(), "period", String.valueOf(b.periodLabel()),
                        "rows", b.loadedRows(), "dqScore", String.valueOf(b.dqScore()), "errors", b.errorRows(), "warnings", b.warningRows()),
                currentSummary(), justification);
        setStatus(batchId, "PENDING_APPROVAL");
        history.record("IMPORT_BATCH", batchId, "SUBMIT", Map.of("status", "VALIDATED"), Map.of("status", "PENDING_APPROVAL"), justification);
        return reqId;
    }

    private Map<String, Object> currentSummary() {
        Long cur = batchContext.currentOrNull();
        if (cur == null) return Map.of("currentDataset", "none");
        BatchSummary c = get(cur).batch();
        return Map.of("currentBatchId", cur, "file", c.fileName(), "period", String.valueOf(c.periodLabel()), "rows", c.loadedRows());
    }

    /** Called by the approval handler (or bootstrap). Supersedes the previous dataset. */
    @Transactional
    public void publish(long batchId, Long approverId, String approverName) {
        BatchSummary b = get(batchId).batch();
        if (!List.of("PENDING_APPROVAL", "VALIDATED").contains(b.status())) {
            throw new BadRequestException("Batch " + batchId + " cannot be published from status " + b.status());
        }
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("UPDATE imp_batch SET status = 'SUPERSEDED', last_modified_date = :now WHERE status = 'PUBLISHED'", Map.of("now", now));
        jdbc.update("""
                UPDATE imp_batch SET status = 'PUBLISHED', approved_by_id = :uid, approved_by_name = :name, approved_at = :now,
                  published_at = :now, last_modified_date = :now, version = version + 1 WHERE id = :id""",
                new MapSqlParameterSource().addValue("uid", approverId).addValue("name", approverName)
                        .addValue("now", now).addValue("id", batchId));
        history.recordAs("IMPORT_BATCH", batchId, "PUBLISH", Map.of("status", b.status()), Map.of("status", "PUBLISHED"),
                null, approverName);
        // New products and variants get ids; existing ones keep theirs.
        int[] added = variantIds.register(batchId);
        log.info("Batch {} published: {} new product ids, {} new variant ids", batchId, added[0], added[1]);
        batchContext.evict();
        notifications.notifyRole(Role.ROLE_ANALYST, "New market dataset published",
                b.fileName() + " (" + b.periodLabel() + ") is now the current dataset", "SUCCESS", "/");
        notifications.notifyRole(Role.ROLE_EXECUTIVE, "New market dataset published",
                b.fileName() + " (" + b.periodLabel() + ") is now the current dataset", "SUCCESS", "/");
        events.publishEvent(new BatchPublishedEvent(batchId));
    }

    @Transactional
    public void reject(long batchId, String reason) {
        setStatus(batchId, "REJECTED");
        history.record("IMPORT_BATCH", batchId, "REJECT", null, Map.of("status", "REJECTED"), reason);
    }

    private void setStatus(long batchId, String status) {
        jdbc.update("UPDATE imp_batch SET status = :s, last_modified_date = :now, updated_by = :u, version = version + 1 WHERE id = :id",
                Map.of("s", status, "now", LocalDateTime.now(), "u", CurrentUser.email(), "id", batchId));
    }

    public Path storedFile(long batchId) {
        BatchSummary b = get(batchId).batch();
        return Path.of(storageDir).toAbsolutePath().resolve(batchId + "_" + b.fileSha256().substring(0, 12) + ".xlsx");
    }

    private BatchSummary map(ResultSet rs) throws SQLException {
        return new BatchSummary(rs.getLong("id"), rs.getString("file_name"), rs.getLong("file_size"), rs.getString("file_sha256"),
                rs.getString("sheet_name"), rs.getString("period_label"), rs.getString("status"), rs.getInt("total_rows"),
                rs.getInt("loaded_rows"), rs.getInt("error_rows"), rs.getInt("warning_rows"), rs.getBigDecimal("dq_score"),
                rs.getString("reconciliation_status"), rs.getString("message"), rs.getString("uploaded_by_name"),
                rs.getTimestamp("created_date") == null ? null : rs.getTimestamp("created_date").toLocalDateTime(),
                rs.getString("approved_by_name"),
                rs.getTimestamp("approved_at") == null ? null : rs.getTimestamp("approved_at").toLocalDateTime(),
                rs.getTimestamp("published_at") == null ? null : rs.getTimestamp("published_at").toLocalDateTime(),
                (Long) rs.getObject("processing_ms"));
    }

    public record BatchPublishedEvent(long batchId) {
    }
}

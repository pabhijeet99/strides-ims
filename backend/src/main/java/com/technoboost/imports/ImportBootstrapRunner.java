package com.technoboost.imports;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Dev/demo convenience: when the database has no import batch at all, load the
 * configured workbook through the normal validation pipeline and publish it as
 * the system account. The auto-publish is recorded in the record history.
 */
@Slf4j
@Component
@Profile("dev")
@Order(20)
@RequiredArgsConstructor
public class ImportBootstrapRunner implements CommandLineRunner {

    public static final String SYSTEM_ACTOR = "system (bootstrap auto-publish)";

    private final JdbcTemplate jdbc;
    private final ImportService importService;

    @Value("${app.import.bootstrap-file:}")
    private String bootstrapFile;

    @Override
    public void run(String... args) {
        if (bootstrapFile == null || bootstrapFile.isBlank()) return;
        Integer batches = jdbc.queryForObject("SELECT COUNT(*) FROM imp_batch", Integer.class);
        if (batches != null && batches > 0) return;
        Path path = Path.of(bootstrapFile).toAbsolutePath().normalize();
        if (!Files.isReadable(path)) {
            log.warn("Bootstrap workbook not found at {} - start with an empty dataset", path);
            return;
        }
        try {
            log.info("Bootstrapping market data from {}", path);
            long id = importService.importFromPath(path, SYSTEM_ACTOR);
            String status = jdbc.queryForObject("SELECT status FROM imp_batch WHERE id = ?", String.class, id);
            if ("VALIDATED".equals(status)) {
                importService.publish(id, null, SYSTEM_ACTOR);
                log.info("Bootstrap batch {} published", id);
            } else {
                log.warn("Bootstrap batch {} ended with status {}", id, status);
            }
        } catch (Exception e) {
            log.error("Bootstrap import failed", e);
        }
    }
}

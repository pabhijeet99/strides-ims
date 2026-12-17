package com.technoboost.imports;

import com.technoboost.enums.Role;
import com.technoboost.system.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/** Runs the import engine off the request thread and notifies the uploader when done. */
@Component
@RequiredArgsConstructor
public class ImportProcessor {

    private final ImportEngine engine;
    private final NotificationService notifications;

    @Async("importExecutor")
    public void processAsync(long batchId, Path file, String actorEmail, Long actorId) {
        ImportEngine.Result r = engine.run(batchId, file, actorEmail);
        boolean ok = "VALIDATED".equals(r.status());
        notifications.notifyUser(actorId, ok ? "Import validated" : "Import failed",
                r.message(), ok ? "SUCCESS" : "ERROR", "/imports/" + batchId);
        if (ok) {
            notifications.notifyRole(Role.ROLE_DATA_STEWARD, "Import ready for submission",
                    "Batch " + batchId + ": " + r.message(), "INFO", "/imports/" + batchId);
        }
    }

    public ImportEngine.Result process(long batchId, Path file, String actor) {
        return engine.run(batchId, file, actor);
    }
}

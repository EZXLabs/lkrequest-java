package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Global log callback end-to-end: after installing a TRACE callback, send one request to verify the Java handler
 * actually receives native logs, and that any further install — callback or file — is rejected.
 *
 * <p>Log initialization is a one-time global operation, so this is the only test in the whole suite that touches
 * {@link LkLog}; it needs to trigger native logs and therefore runs under network gating.
 */
class LogCallbackTest {

    /**
     * Install callback -&gt; send request -&gt; logs should be received; installing again — in either mode —
     * throws IllegalStateException, since the native side only ever installs one global subscriber.
     */
    @Test
    void installCapturesLogsThenRejectsSecondInstall(@TempDir Path tempDir) {
        NativeSupport.assumeNetwork();

        ConcurrentLinkedQueue<String> logs = new ConcurrentLinkedQueue<>();
        AtomicBoolean recording = new AtomicBoolean(true);
        LkLog.initCallback(LogLevel.TRACE, (level, target, message) -> {
            if (recording.get()) {
                logs.add(level + " " + target + " " + message);
            }
        });
        try {
            try (Client client = Client.createDefault();
                 Session session = client.newSession();
                 Response resp = session.get("https://example.com/").send()) {
                resp.status();
            }
            assertFalse(logs.isEmpty(), "After installing the callback and issuing a request, at least one native log should be received");
            assertThrows(IllegalStateException.class,
                    () -> LkLog.initCallback(LogLevel.INFO, (l, t, m) -> {
                    }));

            // Cross-mode: the file initializer is refused too, and bails out before touching the filesystem
            Path logFile = tempDir.resolve("lkrequest.log");
            assertThrows(IllegalStateException.class, () -> LkLog.initFile(LogLevel.INFO, logFile.toString()));
            assertFalse(Files.exists(logFile), "initFile must reject before creating the log file");
        } finally {
            recording.set(false);
        }
    }
}

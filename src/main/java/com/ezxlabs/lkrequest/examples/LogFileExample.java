package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.LkException;
import com.ezxlabs.lkrequest.LkLog;
import com.ezxlabs.lkrequest.LogLevel;
import com.ezxlabs.lkrequest.Response;
import com.ezxlabs.lkrequest.Session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * File logging example: lets the native side write its (Rust tracing) logs straight to a file,
 * with no Java callback in the path.
 *
 * <p>Three key points (see {@link LkLog}):
 * <ul>
 *   <li><b>Global and one-time, across both modes</b>: {@link LkLog#initFile} and
 *       {@link LkLog#initCallback} compete for the same global native subscriber, so only the
 *       first call takes effect and the second throws IllegalStateException. Pick one per process.</li>
 *   <li><b>Install early</b>: it must be installed before creating a {@link Client} / sending
 *       requests, otherwise early logs are lost.</li>
 *   <li><b>The file is appended, not truncated</b>: reruns keep piling onto the same file, and the
 *       parent directory has to exist beforehand.</li>
 * </ul>
 *
 * <p>Writes to {@code lkrequest-example.log} under the system temp directory. See
 * {@link RequestGetExample} for how to run.
 */
public final class LogFileExample {

    private LogFileExample() {
    }

    /** Entry point: install file logging, drive some native work, then read the file back to prove it landed. */
    public static void main(String[] args) throws IOException {
        Path logFile = Paths.get(System.getProperty("java.io.tmpdir"), "lkrequest-example.log");

        long sizeBefore = Files.exists(logFile) ? Files.size(logFile) : 0;
        LkLog.initFile(LogLevel.DEBUG, logFile.toString());
        System.out.println("Native logs now going to " + logFile);

        // Building the client and session already emits native logs, so the file is populated even
        // when the request itself cannot reach the network.
        try (Client client = Client.create("chrome_149");
             Session session = client.newSession()) {
            try (Response resp = session.get("https://example.com/").send()) {
                System.out.println("Request done, status:" + resp.status());
            } catch (LkException e) {
                System.out.println("Request failed (" + e.errorCode() + "), logs were still written");
            }
        }

        List<String> lines = Files.readAllLines(logFile);
        System.out.println("Log file grew by " + (Files.size(logFile) - sizeBefore)
                + " bytes, now " + lines.size() + " lines");
        lines.stream().skip(Math.max(0, lines.size() - 3)).forEach(line -> System.out.println("  " + line));
    }
}

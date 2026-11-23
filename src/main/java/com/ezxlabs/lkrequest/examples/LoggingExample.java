package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.LkLog;
import com.ezxlabs.lkrequest.LogLevel;
import com.ezxlabs.lkrequest.Response;
import com.ezxlabs.lkrequest.Session;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.ConsoleHandler;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Logging example: bridges native (Rust tracing) logs to {@link java.util.logging} through a global callback.
 *
 * <p>Three key points (see {@link LkLog}):
 * <ul>
 *   <li><b>Global and one-time</b>: {@link LkLog#initCallback} may be called only once per process; calling it again throws IllegalStateException.</li>
 *   <li><b>Install early</b>: it must be installed before creating a {@link Client} / sending requests, otherwise early logs are lost.</li>
 *   <li><b>The handler must be fast, thread-safe, and must not throw</b>: it is invoked on the native runtime thread, and exceptions are swallowed.</li>
 * </ul>
 *
 * <p>See {@link RequestGetExample} for how to run.
 */
public final class LoggingExample {

    /** Counts how many logs are actually received, making it easy to confirm the callback really works. */
    private static final AtomicInteger LOG_COUNT = new AtomicInteger();

    private LoggingExample() {
    }

    /** Entry point: first configure JUL output, then install the log callback, and finally send a request to make logs flow. */
    public static void main(String[] args) {
        configureJulConsole();

        // Install the global callback: receive all levels from TRACE up, bridging to java.util.logging
        LkLog.initCallback(LogLevel.DEBUG, LoggingExample::bridgeToJul);

        try (Client client = Client.create("chrome_149");
             Session session = client.newSession();
             Response resp = session.get("https://example.com/").send()) {
            System.out.println("Request done, status:" + resp.status());
        }
        System.out.println("Received " + LOG_COUNT.get() + " native logs in total");
    }

    /** Callback implementation: forwards one native log to java.util.logging by level, and counts it. */
    private static void bridgeToJul(LogLevel level, String target, String message) {
        LOG_COUNT.incrementAndGet();
        Logger.getLogger("lkrequest." + target).log(toJul(level), message);
    }

    /** Level mapping from LogLevel to java.util.logging.Level. */
    private static Level toJul(LogLevel level) {
        return switch (level) {
            case TRACE -> Level.FINEST;
            case DEBUG -> Level.FINE;
            case INFO -> Level.INFO;
            case WARN -> Level.WARNING;
            case ERROR -> Level.SEVERE;
        };
    }

    /** Make the lkrequest logger tree print FINE/FINEST to the console as well (JUL shows only INFO and above by default). */
    private static void configureJulConsole() {
        Logger root = Logger.getLogger("lkrequest");
        root.setLevel(Level.ALL);
        ConsoleHandler handler = new ConsoleHandler();
        handler.setLevel(Level.ALL);
        root.addHandler(handler);
        root.setUseParentHandlers(false); // avoid duplicate printing through the parent handlers
    }
}

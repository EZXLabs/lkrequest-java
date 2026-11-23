package com.ezxlabs.lkrequest;

/**
 * Log callback handler: receives a single log record from native.
 *
 * <p>Implementations are invoked on a native runtime thread, so they must <b>return quickly and be
 * thread-safe</b>, and <b>must not throw</b> (exceptions cannot cross the native boundary and will
 * be swallowed).
 */
@FunctionalInterface
public interface LogHandler {

    /**
     * Handles a single log record.
     *
     * @param level   the log level
     * @param target  the log source (typically the Rust module path)
     * @param message the log body
     */
    void onLog(LogLevel level, String target, String message);
}

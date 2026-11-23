package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.ffi.lk_log_callback_t;
import com.ezxlabs.lkrequest.internal.Ffi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Global logging: either forwards native (tracing) logs to a Java handler via a callback
 * ({@link #initCallback}), or lets the native side write them straight to a file ({@link #initFile}).
 *
 * <p>Process-wide and <b>globally one-shot across both modes</b>: the native side installs a single
 * global tracing subscriber, so whichever method wins is fixed for the life of the process and the
 * other one can no longer take effect. A repeat call — of either method — therefore throws
 * {@link IllegalStateException} rather than silently doing nothing. If native logging was already
 * initialized by some other means, the installation is silently ignored by the native side.
 */
public final class LkLog {

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);

    // Strong reference to keep the handler alive against GC (the upcall stub already binds it; we hold another ref for clarity)
    private static volatile LogHandler handler;

    private LkLog() {
    }

    /**
     * Installs the global log callback, receiving only logs at level &gt;= {@code minLevel}. Can be set only once globally.
     *
     * @throws IllegalStateException global logging already installed (by either mode)
     */
    public static void initCallback(LogLevel minLevel, LogHandler logHandler) {
        Objects.requireNonNull(minLevel, "minLevel");
        Objects.requireNonNull(logHandler, "logHandler");
        LkRequest.init();
        if (!INSTALLED.compareAndSet(false, true)) {
            throw new IllegalStateException("global logging already installed, cannot be set again");
        }
        try {
            handler = logHandler;
            // The stub must live until process exit (global logger); allocate it in the global arena, never reclaimed
            MemorySegment stub = lk_log_callback_t.allocate(LkLog::dispatch, Arena.global());
            int st = LkFfi.lk_log_init_callback(stub, MemorySegment.NULL, minLevel.code());
            Ffi.checkNoErr(st, "lk_log_init_callback");
        } catch (RuntimeException | Error e) {
            handler = null;
            INSTALLED.set(false);
            throw e;
        }
    }

    /**
     * Points global logging at a file, keeping only entries at level &gt;= {@code minLevel}. The file is
     * created when absent and appended to otherwise, and is written by the native side without ANSI
     * escapes. Can be set only once globally.
     *
     * @param filePath path to the log file; the parent directory must already exist
     * @throws IllegalStateException global logging already installed (by either mode)
     * @throws LkException           the level is unknown or the file cannot be opened
     */
    public static void initFile(LogLevel minLevel, String filePath) {
        Objects.requireNonNull(minLevel, "minLevel");
        Objects.requireNonNull(filePath, "filePath");
        if (filePath.isBlank()) {
            throw new IllegalArgumentException("filePath must not be blank");
        }
        LkRequest.init();
        if (!INSTALLED.compareAndSet(false, true)) {
            throw new IllegalStateException("global logging already installed, cannot be set again");
        }
        try (Arena arena = Arena.ofConfined()) {
            int st = LkFfi.lk_log_init(
                    Ffi.cString(arena, minLevel.levelName()),
                    Ffi.cString(arena, filePath));
            Ffi.checkNoErr(st, "lk_log_init");
        } catch (RuntimeException | Error e) {
            INSTALLED.set(false);
            throw e;
        }
    }

    /** native → Java callback entry: decodes the C strings then forwards to the handler; never lets an exception escape into native (which would abort the process). */
    private static void dispatch(MemorySegment context, int level, MemorySegment target, MemorySegment message) {
        try {
            LogHandler h = handler;
            if (h == null) {
                return;
            }
            String t = Ffi.cStringOrNull(target);
            String m = Ffi.cStringOrNull(message);
            h.onLog(LogLevel.fromCode(level), t == null ? "" : t, m == null ? "" : m);
        } catch (Throwable ignored) {
            // No exception in the callback may cross the native boundary, so we can only swallow it
        }
    }
}

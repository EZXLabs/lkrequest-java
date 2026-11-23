package com.ezxlabs.lkrequest;

import java.util.Locale;

/** Log level, mapping one-to-one to the integer levels used by the native callback. */
public enum LogLevel {

    TRACE(0),
    DEBUG(1),
    INFO(2),
    WARN(3),
    ERROR(4);

    private final int code;

    LogLevel(int code) {
        this.code = code;
    }

    /** The corresponding native integer level. */
    int code() {
        return code;
    }

    /**
     * The level name understood by the string-based native initializer ({@code lk_log_init}),
     * which matches case-insensitively against {@code trace|debug|info|warn|error}. The enum
     * constant names are chosen to line up with that set, so renaming one breaks this mapping.
     */
    String levelName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Maps a native integer level back to the enum; unknown values fall back to {@link #INFO}. */
    static LogLevel fromCode(int code) {
        return switch (code) {
            case 0 -> TRACE;
            case 1 -> DEBUG;
            case 2 -> INFO;
            case 3 -> WARN;
            case 4 -> ERROR;
            default -> INFO;
        };
    }
}

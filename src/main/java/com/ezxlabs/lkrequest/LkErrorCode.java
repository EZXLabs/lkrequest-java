package com.ezxlabs.lkrequest;

/**
 * Error category, corresponding to the native {@code lk_error_code_t}.
 *
 * <p>The raw integer value is retained in {@link LkException#errorCodeValue()}; this enum is used for
 * switch-based branching. An unknown value (a newer code introduced by a more recent native library)
 * is mapped to {@link #UNKNOWN}.
 */
public enum LkErrorCode {
    UNKNOWN(1),
    INVALID_ARGUMENT(2),
    INTERNAL_PANIC(3),
    STREAM_CLOSED(4),
    INVALID_HANDLE(5),
    BUSY(6),
    RESOURCE_LIMIT_EXCEEDED(7),
    INVALID_CONFIG(8),
    NOT_FOUND(9),
    DECOMPRESSION_FAILED(10),
    TLS(11),
    HTTP(12),
    H2(13),
    IO(14),
    PROXY(15),
    CONNECTION(16),
    TIMEOUT(17),
    TOO_MANY_REDIRECTS(18),
    POOL(19),
    URL_PARSE(20),
    STATUS(21),
    QUIC(22),
    H3(23);

    private final int code;

    LkErrorCode(int code) {
        this.code = code;
    }

    /** The corresponding native integer value. */
    public int code() {
        return code;
    }

    /** Maps a native integer value to an enum; returns {@link #UNKNOWN} when unrecognized. */
    public static LkErrorCode fromCode(int code) {
        for (LkErrorCode value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return UNKNOWN;
    }
}

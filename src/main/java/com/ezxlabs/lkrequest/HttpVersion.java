package com.ezxlabs.lkrequest;

/**
 * HTTP protocol version, corresponding to the native {@code lk_http_version_t} / {@code lk_negotiated_http_version_t}.
 *
 * <p>Unknown values are mapped to {@link #UNKNOWN}.
 */
public enum HttpVersion {
    UNKNOWN(0),
    HTTP_1_0(10),
    HTTP_1_1(11),
    HTTP_2(20),
    HTTP_3(30);

    private final int code;

    HttpVersion(int code) {
        this.code = code;
    }

    /** The corresponding integer value on the native side. */
    public int code() {
        return code;
    }

    /** Maps a native integer value to the enum; returns {@link #UNKNOWN} when unrecognized. */
    public static HttpVersion fromCode(int code) {
        for (HttpVersion value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return UNKNOWN;
    }
}

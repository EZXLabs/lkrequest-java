package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** Proxy/session rotation strategy for the connection pool. */
public enum RotationStrategy {

    /** Round-robin in order. */
    ROUND_ROBIN(LkFfi.LK_ROTATION_ROUND_ROBIN()),

    /** Random selection. */
    RANDOM(LkFfi.LK_ROTATION_RANDOM());

    private final int code;

    RotationStrategy(int code) {
        this.code = code;
    }

    /** The corresponding native enum value. */
    int code() {
        return code;
    }
}

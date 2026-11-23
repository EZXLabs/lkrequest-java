package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** Fingerprint randomization mode (used by {@link ClientBuilder#randomize}). */
public enum RandomizeMode {

    /** Randomization disabled. */
    OFF(LkFfi.LK_RANDOMIZE_OFF()),

    /** Randomize extension order only. */
    EXTENSION_ORDER(LkFfi.LK_RANDOMIZE_EXTENSION_ORDER()),

    /** Recombine (reorder among equivalent variants). */
    RECOMBINE(LkFfi.LK_RANDOMIZE_RECOMBINE()),

    /** Full randomization. */
    FULL(LkFfi.LK_RANDOMIZE_FULL());

    private final int code;

    RandomizeMode(int code) {
        this.code = code;
    }

    /** The corresponding native enum value. */
    int code() {
        return code;
    }
}

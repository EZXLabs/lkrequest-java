package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** Per-request preferred HTTP negotiation strategy (used by {@link Request#preferredHttpVersion}). */
public enum PreferredHttpVersion {

    /** Automatic negotiation (default). */
    AUTO(LkFfi.LK_PREFERRED_HTTP_VERSION_AUTO()),

    /** HTTP/1 only. */
    HTTP1_ONLY(LkFfi.LK_PREFERRED_HTTP_VERSION_HTTP1_ONLY()),

    /** HTTP/2 only. */
    HTTP2_ONLY(LkFfi.LK_PREFERRED_HTTP_VERSION_HTTP2_ONLY()),

    /** HTTP/3 only. */
    HTTP3_ONLY(LkFfi.LK_PREFERRED_HTTP_VERSION_HTTP3_ONLY()),

    /** Prefer HTTP/3, falling back to HTTP/2 or HTTP/1 on failure. */
    HTTP3_WITH_FALLBACK(LkFfi.LK_PREFERRED_HTTP_VERSION_HTTP3_WITH_FALLBACK());

    private final int code;

    PreferredHttpVersion(int code) {
        this.code = code;
    }

    /** The corresponding native enum value. */
    int code() {
        return code;
    }
}

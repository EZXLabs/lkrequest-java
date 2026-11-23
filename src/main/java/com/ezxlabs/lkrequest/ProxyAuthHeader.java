package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** Which request header carries HTTP-based proxy credentials (see {@link ProxyConfig#authHeader}). */
public enum ProxyAuthHeader {

    /** {@code Proxy-Authorization} (default). */
    PROXY_AUTHORIZATION(LkFfi.LK_PROXY_AUTH_HEADER_PROXY_AUTHORIZATION()),

    /** {@code Authorization}, as read by masque-go and RFC 9484 §11 style deployments. */
    AUTHORIZATION(LkFfi.LK_PROXY_AUTH_HEADER_AUTHORIZATION());

    private final int code;

    ProxyAuthHeader(int code) {
        this.code = code;
    }

    /** The corresponding native enum value. */
    int code() {
        return code;
    }
}

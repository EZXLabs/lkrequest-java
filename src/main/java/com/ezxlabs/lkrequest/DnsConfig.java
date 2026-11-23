package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** DNS resolver configuration presets (used by {@link ClientBuilder#dns}). */
public enum DnsConfig {

    /** System default resolver. */
    SYSTEM(LkFfi.LK_DNS_SYSTEM()),

    /** Google DNS (UDP/TCP). */
    GOOGLE(LkFfi.LK_DNS_GOOGLE()),

    /**
     * Google DNS over HTTPS.
     *
     * <p><b>Requires a native library built with the {@code doh} feature, which the bundled libraries are not.</b>
     * Without it the native side cannot represent this value and silently resolves through a different resolver.
     * Prefer {@link ClientBuilder#dnsCustom} or {@link ClientBuilder#dnsResolver}.
     */
    GOOGLE_HTTPS(LkFfi.LK_DNS_GOOGLE_HTTPS()),

    /** Cloudflare DNS (UDP/TCP). */
    CLOUDFLARE(LkFfi.LK_DNS_CLOUDFLARE()),

    /**
     * Cloudflare DNS over HTTPS.
     *
     * <p><b>Requires a native library built with the {@code doh} feature, which the bundled libraries are not.</b>
     * Without it the native side cannot represent this value and silently resolves through a different resolver.
     * Prefer {@link ClientBuilder#dnsCustom} or {@link ClientBuilder#dnsResolver}.
     */
    CLOUDFLARE_HTTPS(LkFfi.LK_DNS_CLOUDFLARE_HTTPS()),

    /** Quad9 DNS (UDP/TCP). */
    QUAD9(LkFfi.LK_DNS_QUAD9()),

    /**
     * Quad9 DNS over HTTPS.
     *
     * <p><b>Requires a native library built with the {@code doh} feature, which the bundled libraries are not.</b>
     * Without it the native side cannot represent this value and silently resolves through a different resolver.
     * Prefer {@link ClientBuilder#dnsCustom} or {@link ClientBuilder#dnsResolver}.
     */
    QUAD9_HTTPS(LkFfi.LK_DNS_QUAD9_HTTPS());

    private final int code;

    DnsConfig(int code) {
        this.code = code;
    }

    /** Corresponding native enum value. */
    int code() {
        return code;
    }
}

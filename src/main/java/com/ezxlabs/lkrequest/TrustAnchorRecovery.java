package com.ezxlabs.lkrequest;

/**
 * Whether a request may reconnect when its TLS handshake fails after the server listed the trust anchors it can serve
 * (used by {@link ClientBuilder#trustAnchorPolicy}).
 */
public enum TrustAnchorRecovery {

    /** Never reconnects (the default). */
    DISABLED("disabled"),

    /**
     * Lets a request make one new connection when its handshake fails on an unknown issuer, or on the server closing
     * or alerting, after the server listed the trust anchor IDs it can serve. The new connection asks for the first of
     * them this client trusts; if it fails too, the request fails and is not retried.
     */
    ONCE("once");

    private final String wire;

    TrustAnchorRecovery(String wire) {
        this.wire = wire;
    }

    /** The value native's policy JSON uses. */
    String wire() {
        return wire;
    }
}

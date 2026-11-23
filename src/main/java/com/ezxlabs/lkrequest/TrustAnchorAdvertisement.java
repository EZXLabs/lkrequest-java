package com.ezxlabs.lkrequest;

/**
 * Which trust anchor IDs a client advertises in the TLS {@code trust_anchors} extension of Trust Anchor Identifiers
 * (used by {@link ClientBuilder#trustAnchorPolicy}).
 */
public enum TrustAnchorAdvertisement {

    /** The IDs the preset's TLS fingerprint lists, in its order, as the preset sends them by itself (the default). */
    PROFILE("profile"),

    /**
     * Instead, the sorted IDs bound to roots the client trusts: the bundled IDs of the built-in roots and those added
     * with {@link ClientBuilder#addTrustAnchorBinding}. The ClientHello then no longer carries the browser's list.
     */
    TRUSTED("trusted");

    private final String wire;

    TrustAnchorAdvertisement(String wire) {
        this.wire = wire;
    }

    /** The value native's policy JSON uses. */
    String wire() {
        return wire;
    }
}

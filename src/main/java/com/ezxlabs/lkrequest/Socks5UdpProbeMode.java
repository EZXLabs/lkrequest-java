package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** SOCKS5 UDP probe mode. */
public enum Socks5UdpProbeMode {

    /** Perform only the UDP ASSOCIATE handshake. */
    ASSOCIATE_ONLY(LkFfi.LK_SOCKS5_UDP_PROBE_ASSOCIATE_ONLY()),

    /** Additionally perform one DNS round-trip query through the relay. */
    DNS_ROUND_TRIP(LkFfi.LK_SOCKS5_UDP_PROBE_DNS_ROUND_TRIP());

    private final int code;

    Socks5UdpProbeMode(int code) {
        this.code = code;
    }

    /** The corresponding native enum value. */
    int code() {
        return code;
    }
}

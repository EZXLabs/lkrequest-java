package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** Phase reached by the SOCKS5 UDP probe. */
public enum Socks5UdpProbePhase {

    /** The peer is not SOCKS5. */
    NOT_SOCKS5(LkFfi.LK_SOCKS5_UDP_PROBE_PHASE_NOT_SOCKS5()),

    /** UDP ASSOCIATE completed. */
    UDP_ASSOCIATE(LkFfi.LK_SOCKS5_UDP_PROBE_PHASE_UDP_ASSOCIATE()),

    /** UDP round trip completed. */
    UDP_ROUND_TRIP(LkFfi.LK_SOCKS5_UDP_PROBE_PHASE_UDP_ROUND_TRIP());

    private final int code;

    Socks5UdpProbePhase(int code) {
        this.code = code;
    }

    /** The corresponding native enum value. */
    int code() {
        return code;
    }

    /** Maps a native integer value back to an enum constant; unknown values fall back to {@link #NOT_SOCKS5}. */
    static Socks5UdpProbePhase fromCode(int code) {
        for (Socks5UdpProbePhase value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return NOT_SOCKS5;
    }
}

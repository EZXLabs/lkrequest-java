package com.ezxlabs.lkrequest;

/**
 * Connection phase in which an error occurred, corresponding to the native {@code lk_phase_t}.
 *
 * <p>Used to distinguish different failure locations under the same error code (for example, a QUIC
 * error may occur during the handshake or the fallback phase). Unknown values are mapped to
 * {@link #NONE}.
 */
public enum LkPhase {
    NONE(0),
    DNS_RESOLUTION(1),
    TCP_CONNECT(2),
    PROXY_TUNNEL(3),
    TLS_HANDSHAKE(4),
    H2_NEGOTIATION(5),
    H2C_UPGRADE(6),
    HTTP_REQUEST(7),
    QUIC_HANDSHAKE(8),
    H3_NEGOTIATION(9),
    QUIC_FALLBACK(10);

    private final int code;

    LkPhase(int code) {
        this.code = code;
    }

    /** The integer value corresponding to the native side. */
    public int code() {
        return code;
    }

    /** Maps a native integer value to the enum; returns {@link #NONE} if unrecognized. */
    public static LkPhase fromCode(int code) {
        for (LkPhase value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return NONE;
    }
}

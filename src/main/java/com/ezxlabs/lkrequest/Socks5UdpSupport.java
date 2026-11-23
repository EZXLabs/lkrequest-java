package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** Probe outcome describing the degree of SOCKS5 UDP support. */
public enum Socks5UdpSupport {

    /** The peer is not a SOCKS5 server. */
    NOT_SOCKS5(LkFfi.LK_SOCKS5_UDP_SUPPORT_NOT_SOCKS5()),

    /** UDP ASSOCIATE succeeded. */
    ASSOCIATE_OK(LkFfi.LK_SOCKS5_UDP_SUPPORT_ASSOCIATE_OK()),

    /** UDP relay forwarding succeeded. */
    RELAY_OK(LkFfi.LK_SOCKS5_UDP_SUPPORT_RELAY_OK()),

    /** UDP is explicitly unsupported. */
    UNSUPPORTED(LkFfi.LK_SOCKS5_UDP_SUPPORT_UNSUPPORTED()),

    /** Probe failed (connection error, timeout, etc.). */
    FAILED(LkFfi.LK_SOCKS5_UDP_SUPPORT_FAILED());

    private final int code;

    Socks5UdpSupport(int code) {
        this.code = code;
    }

    /** The corresponding native enum value. */
    int code() {
        return code;
    }

    /** Maps a native integer value back to an enum constant; unknown values fall back to {@link #FAILED}. */
    static Socks5UdpSupport fromCode(int code) {
        for (Socks5UdpSupport value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return FAILED;
    }
}

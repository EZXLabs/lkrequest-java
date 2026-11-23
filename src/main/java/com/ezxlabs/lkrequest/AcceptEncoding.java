package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;

/** Default {@code Accept-Encoding} compression algorithm bit flags (used by {@link SessionBuilder#defaultAcceptEncoding}). */
public enum AcceptEncoding {

    GZIP(LkFfi.LK_ACCEPT_ENCODING_GZIP()),
    BR(LkFfi.LK_ACCEPT_ENCODING_BR()),
    DEFLATE(LkFfi.LK_ACCEPT_ENCODING_DEFLATE()),
    ZSTD(LkFfi.LK_ACCEPT_ENCODING_ZSTD());

    private final int bit;

    AcceptEncoding(int bit) {
        this.bit = bit;
    }

    /** Merges a set of algorithms into the native {@code uint8} bit mask. */
    static byte bits(AcceptEncoding... encodings) {
        int bits = 0;
        for (AcceptEncoding e : encodings) {
            bits |= e.bit;
        }
        return (byte) bits;
    }
}

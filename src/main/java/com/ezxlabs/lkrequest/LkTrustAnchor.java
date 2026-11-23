package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;

/**
 * Trust Anchor Identifiers helper: {@link #identity(byte[])} names a root certificate the way
 * {@link ClientBuilder#addTrustAnchorBinding} and {@link TrustAnchorInfo#verifiedAnchor()} do.
 */
public final class LkTrustAnchor {

    /** An identity is a SHA-256 digest in hexadecimal, and native also writes the terminating NUL. */
    private static final int IDENTITY_BUFFER_SIZE = 65;

    private LkTrustAnchor() {
    }

    /**
     * The identity the library gives the root certificate {@code certificateDer} (DER encoded): a SHA-256 digest over
     * its subject, public key and name constraints, as 64 lowercase hexadecimal characters. Computing it adds no
     * trust. Throws {@link LkException} when {@code certificateDer} is not a certificate.
     */
    public static String identity(byte[] certificateDer) {
        Objects.requireNonNull(certificateDer, "certificateDer");
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment der = Ffi.bytes(arena, certificateDer);
            MemorySegment out = arena.allocate(IDENTITY_BUFFER_SIZE);
            Ffi.checkNoErr(LkFfi.lk_trust_anchor_identity_from_der(der, der.byteSize(), out, out.byteSize()),
                    "lk_trust_anchor_identity_from_der");
            return out.getString(0);
        }
    }
}

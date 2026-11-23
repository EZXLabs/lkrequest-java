package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.Objects;

/**
 * Settings for the outer connection to a MASQUE ({@code masque://}, RFC 9298 CONNECT-UDP) proxy. Experimental.
 *
 * <p>Requires a native library built with the {@code masque} feature; the bundled libraries are not, so the
 * constructor throws there. {@link LkRequest#featureSupported} has no {@code "masque"} entry — constructing this
 * class is the only probe.
 *
 * <p>The defaults verify the proxy against the system trust store, take the certificate name from the proxy URL,
 * retire a tunnel idle for 120s and carry at most 256 tunnels per outer connection; a public-CA proxy needs no
 * setter. These settings apply only to the hop to the proxy and never inherit the origin's TLS settings on
 * {@link ClientBuilder}. Consumers ({@link ClientBuilder#masque}, {@link ProxyPoolBuilder#masqueTunnelProbe},
 * {@link SessionPoolBuilder#masqueTunnelProbe}) copy the settings, so one instance may feed several and must still
 * be closed by the caller.
 */
public final class MasqueConfig extends NativeHandle {

    /**
     * Creates MASQUE outer-connection settings at their defaults.
     *
     * @throws LkException if the native library was built without the {@code masque} feature
     */
    public MasqueConfig() {
        this(newHandle());
    }

    private MasqueConfig(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_masque_config_free(handle));
    }

    /** Allocates the native settings handle; the only failure is a library built without the {@code masque} feature. */
    private static MemorySegment newHandle() {
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = Ffi.ptrSlot(arena);
            Ffi.checkNoErr(LkFfi.lk_masque_config_new(out),
                    "lk_masque_config_new (this native library was built without the masque feature)");
            return Ffi.readPtr(out);
        }
    }

    /**
     * Trusts every certificate in a PEM bundle on the hop to the proxy (non-certificate sections are skipped).
     *
     * @throws LkException if a section is malformed or the bundle holds no certificate; nothing is added then
     */
    public MasqueConfig addCaCertsPem(byte[] pem) {
        Objects.requireNonNull(pem, "pem");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment d = Ffi.bytes(arena, pem);
            Ffi.checkNoErr(LkFfi.lk_masque_config_add_ca_certs_pem(handle(), d, d.byteSize(), MemorySegment.NULL),
                    "lk_masque_config_add_ca_certs_pem (malformed PEM or no certificate in it)");
        }
        return this;
    }

    /** Trusts one DER certificate on the hop to the proxy; invalid DER only surfaces on the first request or probe. */
    public MasqueConfig addCaCertDer(byte[] der) {
        Objects.requireNonNull(der, "der");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment d = Ffi.bytes(arena, der);
            Ffi.checkNoErr(LkFfi.lk_masque_config_add_ca_cert_der(handle(), d, d.byteSize()),
                    "lk_masque_config_add_ca_cert_der");
        }
        return this;
    }

    /** Whether the system trust store vouches for the proxy (default {@code true}); disable for a private-CA proxy. */
    public MasqueConfig useNativeCerts(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_masque_config_set_use_native_certs(handle(), enabled),
                "lk_masque_config_set_use_native_certs");
        return this;
    }

    /**
     * Overrides the SNI and the certificate name checked on the hop to the proxy, e.g. when it is addressed by IP;
     * {@code null} or empty restores the default (the proxy URL's host).
     */
    public MasqueConfig serverName(String name) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = name == null ? MemorySegment.NULL : Ffi.utf8(arena, name);
            Ffi.checkNoErr(LkFfi.lk_masque_config_set_server_name(handle(), n, n.byteSize()),
                    "lk_masque_config_set_server_name");
        }
        return this;
    }

    /** Retires a tunnel idle for this long (default 120s); {@link Duration#ZERO} disables idle reclamation. */
    public MasqueConfig tunnelIdleTimeout(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        Ffi.checkNoErr(LkFfi.lk_masque_config_set_tunnel_idle_timeout(handle(), timeout.toMillis()),
                "lk_masque_config_set_tunnel_idle_timeout");
        return this;
    }

    /** Caps the tunnels one outer connection carries, shedding the least recently active (default 256; 0 = no cap). */
    public MasqueConfig maxIdleTunnels(long max) {
        Ffi.checkNoErr(LkFfi.lk_masque_config_set_max_idle_tunnels(handle(), max),
                "lk_masque_config_set_max_idle_tunnels");
        return this;
    }

    /**
     * Whether to verify the proxy's certificate (default {@code true}). Disabling it is <b>insecure</b>: anything
     * answering on the proxy's address sees every CONNECT-UDP target. Prefer {@link #addCaCertsPem} for a private CA.
     */
    public MasqueConfig verify(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_masque_config_set_verify(handle(), enabled), "lk_masque_config_set_verify");
        return this;
    }

    /** Package-private access: the raw native pointer (throws {@link IllegalStateException} if already closed). */
    MemorySegment ptr() {
        return handle();
    }
}

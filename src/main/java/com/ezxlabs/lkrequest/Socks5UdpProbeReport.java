package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Optional;

/**
 * SOCKS5 UDP probe report: describes the peer's level of UDP support, the phase reached, the elapsed time,
 * the relay address, and so on. Call {@link #close()} to release it when done.
 */
public final class Socks5UdpProbeReport extends NativeHandle {

    Socks5UdpProbeReport(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_socks5_udp_probe_report_free(handle));
    }

    /** The support-level verdict. */
    public Socks5UdpSupport support() {
        return Socks5UdpSupport.fromCode(LkFfi.lk_socks5_udp_probe_report_support(handle()));
    }

    /** The phase the probe reached. */
    public Socks5UdpProbePhase phase() {
        return Socks5UdpProbePhase.fromCode(LkFfi.lk_socks5_udp_probe_report_phase(handle()));
    }

    /** Probe elapsed time (milliseconds). */
    public long elapsedMs() {
        return LkFfi.lk_socks5_udp_probe_report_elapsed_ms(handle());
    }

    /** The probed proxy URL. */
    public String proxy() {
        return required(LkFfi::lk_socks5_udp_probe_report_proxy, "lk_socks5_udp_probe_report_proxy");
    }

    /** Relay address (on a successful ASSOCIATE); empty if none. */
    public Optional<String> relayAddr() {
        return optional(LkFfi::lk_socks5_udp_probe_report_relay_addr);
    }

    /** Failure reason; empty on success. */
    public Optional<String> error() {
        return optional(LkFfi::lk_socks5_udp_probe_report_error);
    }

    /** The full report as JSON. */
    public String json() {
        return required(LkFfi::lk_socks5_udp_probe_report_json, "lk_socks5_udp_probe_report_json");
    }

    private String required(StrGetter fn, String op) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            Ffi.checkNoErr(fn.apply(handle(), outPtr, outLen), op);
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    private Optional<String> optional(StrGetter fn) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            if (fn.apply(handle(), outPtr, outLen) != Ffi.LK_OK) {
                return Optional.empty();
            }
            String s = Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
            return s.isEmpty() ? Optional.empty() : Optional.of(s);
        }
    }

    @FunctionalInterface
    private interface StrGetter {
        int apply(MemorySegment report, MemorySegment outPtr, MemorySegment outLen);
    }
}

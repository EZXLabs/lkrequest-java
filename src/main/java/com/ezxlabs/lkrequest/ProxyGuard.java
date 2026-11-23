package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * Proxy pool lease: holds a proxy borrowed from {@link ProxyPool}. Use {@link #url()} to obtain its URL to configure the request proxy.
 *
 * <p>Must be released with {@link #close()} when done. The string returned by {@link #url()} is an immediate copy of the borrowed value and can be safely retained.
 */
public final class ProxyGuard extends NativeHandle {

    ProxyGuard(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_proxy_guard_free(handle));
    }

    /** The URL of this lease's proxy. */
    public String url() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            int st = LkFfi.lk_proxy_guard_url(handle(), outPtr, outLen);
            Ffi.checkNoErr(st, "lk_proxy_guard_url");
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** Mark this lease's proxy as bad (circuit break). */
    public void markBad() {
        int st = LkFfi.lk_proxy_guard_mark_bad(handle());
        Ffi.checkNoErr(st, "lk_proxy_guard_mark_bad");
    }

    /** Package-private access: the raw native pointer. */
    MemorySegment ptr() {
        return handle();
    }
}

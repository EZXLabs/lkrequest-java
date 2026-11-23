package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;

/**
 * Session pool lease: holds one session borrowed from a {@link SessionPool}, used to send requests
 * via {@link #requestNew(String, String)}.
 *
 * <p>When done, you must {@link #close()} to return the session to the pool (forgetting to return it
 * will gradually exhaust the pool's capacity). This guard and the {@link Request} instances it creates
 * have independent lifecycles: the guard may be closed first, and any request already created can still
 * be sent normally.
 */
public final class SessionPoolGuard extends NativeHandle {

    SessionPoolGuard(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_session_pool_guard_free(handle));
    }

    /** Creates a new request using this lease's session; the returned {@link Request} has a lifecycle independent of this guard. */
    public Request requestNew(String method, String url) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(url, "url");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment m = Ffi.utf8(arena, method);
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment outReq = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_pool_guard_request_new(
                    handle(), m, m.byteSize(), u, u.byteSize(), outReq, outErr);
            Ffi.check(st, outErr);
            return Request.fromHandle(Ffi.readPtr(outReq));
        }
    }

    /** Package-private access: the raw native pointer. */
    MemorySegment ptr() {
        return handle();
    }
}

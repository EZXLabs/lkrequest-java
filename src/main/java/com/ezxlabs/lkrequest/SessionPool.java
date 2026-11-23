package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Session pool: reuses a set of sessions (optionally bound to proxy rotation), handing out
 * {@link SessionPoolGuard leases} on demand.
 *
 * <p>Created by {@link SessionPoolBuilder#build()}; long-lived and safe to share across threads.
 * Release with {@link #close()} when done. The provider's upcall lifetime is driven by its own
 * destroy callback (see {@code ProxyProviderBinding}); the pool need not get involved.
 */
public final class SessionPool extends NativeHandle {

    /** Pool statistics snapshot: {@code idle} is the current number of idle sessions, {@code max} is the pool capacity limit. */
    public record Stats(long idle, long max) {
    }

    SessionPool(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_session_pool_free(handle));
    }

    /**
     * Blockingly acquires a session lease; must be returned via {@link SessionPoolGuard#close() close} when done.
     *
     * <p>On a full pool this waits for another lease to be returned. A pool with proxies or a provider never hands
     * out a session without a proxy: it also waits while none is usable, and never returns once every proxy has been
     * permanently removed. Use {@link #acquireAsync()} and cancel the future if you cannot wait.
     */
    public SessionPoolGuard acquire() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outGuard = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_pool_acquire(handle(), outGuard, outErr);
            Ffi.check(st, outErr);
            return new SessionPoolGuard(Ffi.readPtr(outGuard));
        }
    }

    /**
     * Asynchronously acquires a session lease, returning a future immediately without blocking the
     * calling thread. Calling {@link CompletableFuture#cancel(boolean) cancel} on the returned future
     * propagates to native to abort the acquisition.
     */
    public CompletableFuture<SessionPoolGuard> acquireAsync() {
        Op op;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outOp = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_pool_acquire_async(handle(), outOp, outErr);
            Ffi.check(st, outErr);
            op = new Op(Ffi.readPtr(outOp));
        }
        return op.toFuture(SessionPool::takeGuard);
    }

    /** OK-branch result extraction: takes the session lease out of the op and wraps it as a {@link SessionPoolGuard}. */
    private static SessionPoolGuard takeGuard(Op op) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outGuard = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_op_take_session_pool_guard(op.ptr(), outGuard, outErr);
            Ffi.check(st, outErr);
            return new SessionPoolGuard(Ffi.readPtr(outGuard));
        }
    }

    /**
     * Marks {@code badGuard} as bad (see {@link #markBad}) and acquires another lease; {@code badGuard} is not consumed
     * and must still be closed by the caller. With a fixed proxy list the new lease may use the same proxy until it
     * reaches the {@link SessionPoolBuilder#badProxyConfig} threshold.
     *
     * <p>{@code badGuard} holds its slot until it is closed, so on a full pool this waits for another lease to be
     * returned. To avoid that, close {@code badGuard} and call {@link #acquire()} instead.
     */
    public SessionPoolGuard acquireFresh(SessionPoolGuard badGuard) {
        Objects.requireNonNull(badGuard, "badGuard");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outGuard = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_pool_acquire_fresh(handle(), badGuard.ptr(), outGuard, outErr);
            Ffi.check(st, outErr);
            return new SessionPoolGuard(Ffi.readPtr(outGuard));
        }
    }

    /**
     * Marks the session backing a lease as bad: when {@code guard} is closed the session is discarded instead of
     * returning to the idle pool, and with a fixed proxy list its proxy also counts one failure toward the
     * {@link SessionPoolBuilder#badProxyConfig} threshold. {@code guard} is not consumed and must still be closed by
     * the caller.
     */
    public void markBad(SessionPoolGuard guard) {
        Objects.requireNonNull(guard, "guard");
        int st = LkFfi.lk_session_pool_mark_bad(handle(), guard.ptr());
        Ffi.checkNoErr(st, "lk_session_pool_mark_bad");
    }

    /** Reads pool statistics. */
    public Stats stats() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outIdle = Ffi.lenSlot(arena);
            MemorySegment outMax = Ffi.lenSlot(arena);
            int st = LkFfi.lk_session_pool_stats(handle(), outIdle, outMax);
            Ffi.checkNoErr(st, "lk_session_pool_stats");
            return new Stats(Ffi.readLen(outIdle), Ffi.readLen(outMax));
        }
    }
}

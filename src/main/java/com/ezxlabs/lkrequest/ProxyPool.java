package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Proxy pool: maintains a set of proxies, rotates them by policy, and lends out a
 * {@link ProxyGuard lease} on demand (from which you read the proxy URL).
 *
 * <p>Created by {@link ProxyPoolBuilder#build()}; long-lived and safe to share across threads.
 * Release it with {@link #close()} when done. The provider's upcall lifecycle is driven by its
 * own destroy callback (see {@code ProxyProviderBinding}); the pool need not intervene.
 */
public final class ProxyPool extends NativeHandle {

    ProxyPool(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_proxy_pool_free(handle));
    }

    /**
     * Blockingly lends out a proxy lease; you must {@link ProxyGuard#close() close} it when done.
     *
     * <p>A pool with proxies or a provider never hands out a lease without a proxy: while none is usable this waits
     * for one to leave cooldown or for the provider to return one, and once every proxy has been permanently removed
     * it never returns. Use {@link #acquireAsync()} and cancel the future if you cannot wait.
     */
    public ProxyGuard acquire() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outGuard = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_proxy_pool_acquire(handle(), outGuard, outErr);
            Ffi.check(st, outErr);
            return new ProxyGuard(Ffi.readPtr(outGuard));
        }
    }

    /**
     * Asynchronously lends out a proxy lease, returning a future immediately without blocking the
     * calling thread. Calling {@link CompletableFuture#cancel(boolean) cancel} on the returned
     * future propagates to native and aborts the acquisition.
     */
    public CompletableFuture<ProxyGuard> acquireAsync() {
        Op op;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outOp = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_proxy_pool_acquire_async(handle(), outOp, outErr);
            Ffi.check(st, outErr);
            op = new Op(Ffi.readPtr(outOp));
        }
        return op.toFuture(ProxyPool::takeGuard);
    }

    /** OK-branch result extraction: take the proxy lease out of the op and wrap it as a {@link ProxyGuard}. */
    private static ProxyGuard takeGuard(Op op) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outGuard = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_op_take_proxy_guard(op.ptr(), outGuard, outErr);
            Ffi.check(st, outErr);
            return new ProxyGuard(Ffi.readPtr(outGuard));
        }
    }

    /** Marks {@code badGuard} as bad and lends out a fresh lease; {@code badGuard} is not consumed and must still be closed by you. */
    public ProxyGuard acquireFresh(ProxyGuard badGuard) {
        Objects.requireNonNull(badGuard, "badGuard");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outGuard = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_proxy_pool_acquire_fresh(handle(), badGuard.ptr(), outGuard, outErr);
            Ffi.check(st, outErr);
            return new ProxyGuard(Ffi.readPtr(outGuard));
        }
    }

    /**
     * Marks a proxy as bad by its identity string (no guard needs to be held).
     *
     * <p>The identity is not the proxy URL: get it from {@link ProxyConfig#identity()} — for a proxy added by URL,
     * {@code ProxyConfig.parse(url).identity()} yields the key the pool tracks it under. An unknown identity (such as
     * a URL) is silently ignored. Each call counts as one failure: the proxy leaves rotation once it reaches the
     * threshold set with {@link ProxyPoolBuilder#badProxyConfig} (3 by default). The mark is recorded asynchronously,
     * so it may not be visible to an {@code acquire()} issued immediately afterwards.
     */
    public void markBad(String identity) {
        Objects.requireNonNull(identity, "identity");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment id = Ffi.utf8(arena, identity);
            int st = LkFfi.lk_proxy_pool_mark_bad(handle(), id, id.byteSize());
            Ffi.checkNoErr(st, "lk_proxy_pool_mark_bad");
        }
    }

    /** Maximum concurrency (bounded by the number of proxies and the configuration). */
    public long maxConcurrent() {
        return LkFfi.lk_proxy_pool_max_concurrent(handle());
    }
}

package com.ezxlabs.lkrequest.internal;

import com.ezxlabs.lkrequest.ProxyProvider;
import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.ffi.lk_proxy_provider_t;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.ref.Cleaner;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Marshals a Java {@link ProxyProvider} into a native {@code lk_proxy_provider_t} struct + upcall stub.
 *
 * <p><b>Lifetime is driven by the native destroy callback</b>: when a pool/builder releases the
 * provider it holds, Rust's {@code FfiProxyProvider::drop} invokes destroy—the authoritative signal
 * that "native will make no further callbacks". Until then this binding is pinned by a strong
 * reference in the static {@link #REGISTRY} to keep the stub from being reclaimed early by the GC;
 * on destroy it is unregistered, after which the Cleaner closes the arena and frees the stub.
 *
 * <p><b>Why the arena cannot be closed right after {@code lk_*_pool_free} returns</b>: the pool's
 * background maintenance task is detached, and free only sets the shutdown flag—the task may still be
 * calling {@code is_dynamic}/{@code next_proxy} and only exits at its next tick at the latest, so
 * freeing the stub early causes a use-after-free. <b>Nor can the arena be closed synchronously inside
 * the destroy callback</b>—that would free the stub trampoline currently executing; hence the close is
 * uniformly delegated to the Cleaner, GC-triggered after unregistration.
 */
public final class ProxyProviderBinding {

    private static final Cleaner CLEANER = Cleaner.create();
    // Pins every binding "handed to native, not yet destroyed" to keep its arena/stub from being reclaimed early
    private static final ConcurrentHashMap<Long, ProxyProviderBinding> REGISTRY = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    private final long id;
    private final MemorySegment struct;

    private ProxyProviderBinding(ProxyProvider provider) {
        long bindingId = NEXT_ID.getAndIncrement();
        Arena a = Arena.ofShared();
        Marshaller m = new Marshaller(provider, bindingId);
        MemorySegment s = lk_proxy_provider_t.allocate(a);
        lk_proxy_provider_t.context(s, MemorySegment.NULL);
        lk_proxy_provider_t.next_proxy(s, lk_proxy_provider_t.next_proxy.allocate(m::nextProxy, a));
        lk_proxy_provider_t.len(s, lk_proxy_provider_t.len.allocate(m::len, a));
        lk_proxy_provider_t.is_dynamic(s, lk_proxy_provider_t.is_dynamic.allocate(m::isDynamic, a));
        lk_proxy_provider_t.destroy(s, lk_proxy_provider_t.destroy.allocate(m::onDestroy, a));
        this.id = bindingId;
        this.struct = s;
        // The cleanup action references only the arena, never this object, to avoid a Cleaner cycle (which would never be reclaimed)
        CLEANER.register(this, new ArenaCloser(a));
        REGISTRY.put(bindingId, this);
    }

    /** Creates the binding and pins it into REGISTRY; once returned it can be handed to native, and is auto-unregistered on destroy. */
    public static ProxyProviderBinding install(ProxyProvider provider) {
        return new ProxyProviderBinding(provider);
    }

    /** Native struct pointer, passed to {@code lk_*_set_provider} (copied by value; native no longer references this memory after the call). */
    public MemorySegment struct() {
        return struct;
    }

    /** Manual unregistration when native never took ownership (e.g. set_provider failed); the arena is still reclaimed by the Cleaner. */
    public void release() {
        REGISTRY.remove(id);
    }

    /** A cleanup action holding only the arena—does not reference {@link ProxyProviderBinding}, to avoid a Cleaner cycle. */
    private record ArenaCloser(Arena arena) implements Runnable {
        @Override
        public void run() {
            arena.close();
        }
    }

    /** The actual carrier of the upcalls: references only the user provider and id, held by the stub in the arena (does not reference the binding). */
    private static final class Marshaller {

        private final ProxyProvider provider;
        private final long id;
        // next_proxy returns a borrowed string (native copies it out synchronously before the callback returns). Allocate it
        // in an auto arena and retain the most recent one, ensuring it stays valid after the callback returns and while native
        // copies it; earlier ones are reclaimed by the GC, keeping memory bounded.
        private volatile MemorySegment lastUrl;

        Marshaller(ProxyProvider provider, long id) {
            this.provider = provider;
            this.id = id;
        }

        /** {@code lk_status_t next_proxy(ctx, char** out_ptr, size_t* out_len)} */
        int nextProxy(MemorySegment context, MemorySegment outPtr, MemorySegment outLen) {
            try {
                String url = provider.nextProxy();
                if (url == null) {
                    return LkFfi.LK_ERR();
                }
                byte[] bytes = url.getBytes(StandardCharsets.UTF_8);
                MemorySegment buf = Arena.ofAuto().allocate(Math.max(1, bytes.length));
                MemorySegment.copy(bytes, 0, buf, ValueLayout.JAVA_BYTE, 0, bytes.length);
                lastUrl = buf;
                outPtr.reinterpret(ValueLayout.ADDRESS.byteSize()).set(ValueLayout.ADDRESS, 0, buf);
                outLen.reinterpret(ValueLayout.JAVA_LONG.byteSize()).set(ValueLayout.JAVA_LONG, 0, (long) bytes.length);
                return LkFfi.LK_OK();
            } catch (Throwable t) {
                return LkFfi.LK_ERR();
            }
        }

        /** {@code size_t len(ctx)} */
        long len(MemorySegment context) {
            try {
                return provider.size();
            } catch (Throwable t) {
                return 0;
            }
        }

        /** {@code bool is_dynamic(ctx)} */
        boolean isDynamic(MemorySegment context) {
            try {
                return provider.isDynamic();
            } catch (Throwable t) {
                return false;
            }
        }

        /** {@code void destroy(ctx)}: native has fully let go, so remove the pin; the arena is closed later by the Cleaner. */
        void onDestroy(MemorySegment context) {
            REGISTRY.remove(id);
        }
    }
}

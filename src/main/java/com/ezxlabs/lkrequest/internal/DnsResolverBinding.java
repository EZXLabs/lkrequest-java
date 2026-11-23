package com.ezxlabs.lkrequest.internal;

import com.ezxlabs.lkrequest.DnsResolver;
import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.ffi.lk_dns_resolver_t;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.ref.Cleaner;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Marshals a Java {@link DnsResolver} into a native {@code lk_dns_resolver_t} struct + upcall stub.
 *
 * <p>Lifecycle and ownership match {@code ProxyProviderBinding}: driven by the native {@code destroy}
 * callback—destroy is only invoked once every {@code Arc<FfiDnsResolver>} the client holds (including
 * the copies captured by connection tasks) has been dropped, which is the authoritative "no more
 * callbacks after this" signal. Until then the static {@link #REGISTRY} pins it against GC, it is
 * unregistered on destroy, and the arena is closed afterwards by the Cleaner. <b>It is not closed
 * immediately after free, nor synchronously inside the destroy callback</b>, for the same reason as the
 * proxy provider.
 */
public final class DnsResolverBinding {

    private static final Cleaner CLEANER = Cleaner.create();
    private static final ConcurrentHashMap<Long, DnsResolverBinding> REGISTRY = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    private final long id;
    private final MemorySegment struct;

    private DnsResolverBinding(DnsResolver resolver) {
        long bindingId = NEXT_ID.getAndIncrement();
        Arena a = Arena.ofShared();
        Marshaller m = new Marshaller(resolver, bindingId);
        MemorySegment s = lk_dns_resolver_t.allocate(a);
        lk_dns_resolver_t.context(s, MemorySegment.NULL);
        lk_dns_resolver_t.resolve(s, lk_dns_resolver_t.resolve.allocate(m::resolve, a));
        lk_dns_resolver_t.lookup_https(s, lk_dns_resolver_t.lookup_https.allocate(m::lookupHttps, a));
        lk_dns_resolver_t.destroy(s, lk_dns_resolver_t.destroy.allocate(m::onDestroy, a));
        this.id = bindingId;
        this.struct = s;
        CLEANER.register(this, new ArenaCloser(a));
        REGISTRY.put(bindingId, this);
    }

    /** Creates the binding and pins it into REGISTRY; once returned it can be handed to native, which unregisters it automatically on destroy. */
    public static DnsResolverBinding install(DnsResolver resolver) {
        return new DnsResolverBinding(resolver);
    }

    /** Native struct pointer, passed to {@code lk_client_builder_set_dns_resolver}. */
    public MemorySegment struct() {
        return struct;
    }

    /** Manually unregisters when native did not take ownership (e.g. set failed); the arena is still reclaimed by the Cleaner. */
    public void release() {
        REGISTRY.remove(id);
    }

    private record ArenaCloser(Arena arena) implements Runnable {
        @Override
        public void run() {
            arena.close();
        }
    }

    private static final class Marshaller {

        private final DnsResolver resolver;
        private final long id;
        // resolve / lookup_https both return borrowed strings; retain the most recent of each so they stay valid while native copies them synchronously
        private volatile MemorySegment lastResolve;
        private volatile MemorySegment lastHttps;

        Marshaller(DnsResolver resolver, long id) {
            this.resolver = resolver;
            this.id = id;
        }

        /** {@code lk_status_t resolve(ctx, host, host_len, port, char** out_json, size_t* out_len)} */
        int resolve(MemorySegment context, MemorySegment hostPtr, long hostLen, short port,
                    MemorySegment outJsonPtr, MemorySegment outJsonLen) {
            try {
                String host = Ffi.utf8String(hostPtr, hostLen);
                List<String> addrs = resolver.resolve(host, port & 0xFFFF);
                if (addrs == null || addrs.isEmpty()) {
                    return LkFfi.LK_ERR();
                }
                byte[] json = toJsonArray(addrs).getBytes(StandardCharsets.UTF_8);
                lastResolve = writeBorrowed(json, outJsonPtr, outJsonLen);
                return LkFfi.LK_OK();
            } catch (Throwable t) {
                return LkFfi.LK_ERR();
            }
        }

        /** {@code lk_status_t lookup_https(ctx, host, host_len, char** out_json, size_t* out_len)} */
        int lookupHttps(MemorySegment context, MemorySegment hostPtr, long hostLen,
                        MemorySegment outJsonPtr, MemorySegment outJsonLen) {
            try {
                String host = Ffi.utf8String(hostPtr, hostLen);
                String json = resolver.lookupHttps(host);
                if (json == null || json.isEmpty()) {
                    // No HTTPS record: clear the out params → native treats it as Ok(None)
                    outJsonPtr.reinterpret(ValueLayout.ADDRESS.byteSize())
                            .set(ValueLayout.ADDRESS, 0, MemorySegment.NULL);
                    outJsonLen.reinterpret(ValueLayout.JAVA_LONG.byteSize())
                            .set(ValueLayout.JAVA_LONG, 0, 0L);
                    return LkFfi.LK_OK();
                }
                lastHttps = writeBorrowed(json.getBytes(StandardCharsets.UTF_8), outJsonPtr, outJsonLen);
                return LkFfi.LK_OK();
            } catch (Throwable t) {
                return LkFfi.LK_ERR();
            }
        }

        /** {@code void destroy(ctx)}: unregisters the pin; the arena is closed later by the Cleaner. */
        void onDestroy(MemorySegment context) {
            REGISTRY.remove(id);
        }

        /** Writes the bytes into an auto-arena buffer and fills the out params, returning the buffer segment so the caller can retain a reference. */
        private static MemorySegment writeBorrowed(byte[] data, MemorySegment outPtr, MemorySegment outLen) {
            MemorySegment buf = Arena.ofAuto().allocate(Math.max(1, data.length));
            MemorySegment.copy(data, 0, buf, ValueLayout.JAVA_BYTE, 0, data.length);
            outPtr.reinterpret(ValueLayout.ADDRESS.byteSize()).set(ValueLayout.ADDRESS, 0, buf);
            outLen.reinterpret(ValueLayout.JAVA_LONG.byteSize()).set(ValueLayout.JAVA_LONG, 0, (long) data.length);
            return buf;
        }

        /** Joins the address list into a JSON array string, escaping {@code "} and {@code \}. */
        private static String toJsonArray(List<String> items) {
            StringBuilder sb = new StringBuilder(items.size() * 24 + 2).append('[');
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append('"');
                String s = items.get(i);
                for (int c = 0; c < s.length(); c++) {
                    char ch = s.charAt(c);
                    if (ch == '"' || ch == '\\') {
                        sb.append('\\');
                    }
                    sb.append(ch);
                }
                sb.append('"');
            }
            return sb.append(']').toString();
        }
    }
}

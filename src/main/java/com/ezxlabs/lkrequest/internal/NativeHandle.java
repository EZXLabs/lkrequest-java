package com.ezxlabs.lkrequest.internal;

import java.lang.foreign.MemorySegment;
import java.lang.ref.Cleaner;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lifecycle base class for all native handles (Client/Session/Request/Response, etc.).
 *
 * <p>Dual-safety release strategy, matching the Go binding's {@code Close + SetFinalizer}:
 * <ul>
 *   <li>implements {@link AutoCloseable} for explicit release via try-with-resources;</li>
 *   <li>registers a {@link Cleaner} as a fallback, so the GC triggers release when the caller forgets to close, avoiding leaks.</li>
 * </ul>
 * {@link #close()} is idempotent; accessing {@link #handle()} after release throws an exception, preventing use-after-free.
 */
public abstract class NativeHandle implements AutoCloseable {

    private static final Cleaner CLEANER = Cleaner.create();

    private final MemorySegment handle;
    private final Cleaner.Cleanable cleanable;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /**
     * @param handle native pointer (must not be NULL)
     * @param freeAction the release action; be sure to capture only local values such as {@code handle}, <b>never {@code this}</b>,
     *                   otherwise the Cleaner can never reclaim the object
     */
    protected NativeHandle(MemorySegment handle, Runnable freeAction) {
        if (handle == null || handle.address() == 0) {
            throw new IllegalArgumentException("native handle is a null pointer");
        }
        this.handle = handle;
        this.cleanable = CLEANER.register(this, freeAction);
    }

    /** Returns the raw pointer; throws {@link IllegalStateException} if the handle is already closed. */
    protected final MemorySegment handle() {
        if (closed.get()) {
            throw new IllegalStateException(getClass().getSimpleName() + " is already closed");
        }
        return handle;
    }

    /** Whether it is already closed. */
    public final boolean isClosed() {
        return closed.get();
    }

    /** Releases native resources, idempotent. Safe on repeated calls or GC fallback. */
    @Override
    public final void close() {
        if (closed.compareAndSet(false, true)) {
            cleanable.clean();
        }
    }
}

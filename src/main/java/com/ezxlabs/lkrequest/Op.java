package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Internal: wrapper around the async operation handle {@code lk_op_t}.
 *
 * <p>{@code lk_*_async} submits an operation to the internal tokio runtime and returns this handle. Via {@link #toFuture},
 * a single virtual thread blocks to wait ({@code lk_op_wait}), takes the result ({@code lk_op_take_*}), converts failures
 * to exceptions, and hands the result to a {@link CompletableFuture}; cancelling the future propagates as {@code lk_op_cancel}.
 * The lifecycle is managed uniformly by {@link NativeHandle} ({@code lk_op_free} is idempotent).
 */
final class Op extends NativeHandle {

    /** @param handle native operation handle (non-NULL) */
    Op(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_op_free(handle));
    }

    /** Package-private access: the raw native pointer (throws {@link IllegalStateException} if the handle is already closed). */
    MemorySegment ptr() {
        return handle();
    }

    /**
     * Starts a virtual thread that blocks until this op completes, uses {@code taker} to extract the result and complete the
     * returned future, and frees the op at the end regardless of success or failure.
     *
     * <p>Calling {@link CompletableFuture#cancel(boolean) cancel} on the returned future propagates the cancellation to native
     * (aborting the underlying operation).
     *
     * @param taker function that extracts the result from the op on the OK branch (e.g. a {@code lk_op_take_*} wrapper);
     *              result-less operations may return {@code null}
     */
    <T> CompletableFuture<T> toFuture(Function<Op, T> taker) {
        CompletableFuture<T> future = new CompletableFuture<>();
        // Cancellation propagation: when the future is cancelled, forward the cancel to the native op; mutually exclusive with awaitAndComplete's close via the same lock
        future.whenComplete((result, err) -> {
            if (future.isCancelled()) {
                synchronized (this) {
                    if (!isClosed()) {
                        LkFfi.lk_op_cancel(handle());
                    }
                }
            }
        });
        Thread.ofVirtual().name("lkrequest-await").start(() -> awaitAndComplete(taker, future));
        return future;
    }

    /** In a virtual thread, blocks until the op completes, uses {@code taker} to take the result and complete the future based on the state, and frees the op at the end regardless of success or failure. */
    private <T> void awaitAndComplete(Function<Op, T> taker, CompletableFuture<T> future) {
        try {
            int state = LkFfi.lk_op_wait(handle(), 0);
            if (state == LkFfi.LK_OP_COMPLETED_OK()) {
                T result = taker.apply(this);
                // complete returns false when the future was already cancelled; must free the result handle to avoid a leak
                if (!future.complete(result) && result instanceof AutoCloseable closeable) {
                    try {
                        closeable.close();
                    } catch (Exception ignored) {
                        // Fallback cleanup; ignore close exceptions
                    }
                }
            } else if (state == LkFfi.LK_OP_COMPLETED_ERR()) {
                try (Arena arena = Arena.ofConfined()) {
                    MemorySegment outErr = Ffi.ptrSlot(arena);
                    LkFfi.lk_op_take_error(handle(), outErr);
                    future.completeExceptionally(Ffi.takeError(outErr));
                }
            } else if (state == LkFfi.LK_OP_CANCELLED()) {
                future.cancel(false);
            } else {
                future.completeExceptionally(
                        new IllegalStateException("Async operation returned unexpected state: " + state));
            }
        } catch (Throwable t) {
            future.completeExceptionally(t);
        } finally {
            synchronized (this) {
                close();
            }
        }
    }
}

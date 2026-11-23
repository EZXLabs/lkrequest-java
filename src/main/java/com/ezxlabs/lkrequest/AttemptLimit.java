package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.ffi.lk_attempt_limit_view_t;
import com.ezxlabs.lkrequest.internal.Ffi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.Optional;

/**
 * One attempt limit as a client, session or request sees it: the value set at that level, and the limit in force
 * there once inheritance is taken into account.
 *
 * <p>There are two limits, each set on {@link ClientBuilder}, {@link SessionBuilder} or {@link Request} and counted
 * per request. {@code extraHttpAttemptLimit} caps how many times a request may be sent again while it recovers from a
 * failure; {@code connectAttemptLimit} caps how many TCP and QUIC connections it may start. Neither is set by default,
 * and neither enables a retry or adds a deadline. A level that sets none inherits its parent's limit; it may tighten
 * what it inherits but not relax it. Requests sharing a client or session each get their own allowance.
 *
 * @param configured the limit set at this level; empty when this level inherits
 * @param effective  the limit in force at this level; empty when no level sets one
 * @param scope      the level the effective limit comes from; empty when no level sets one. A level that sets the same
 *                   value as its parent leaves the scope with the parent.
 */
public record AttemptLimit(Optional<Long> configured, Optional<Long> effective, Optional<Scope> scope) {

    /** Rejects {@code null} for every component, so absence is always spelled {@link Optional#empty()}. */
    public AttemptLimit {
        Objects.requireNonNull(configured, "configured");
        Objects.requireNonNull(effective, "effective");
        Objects.requireNonNull(scope, "scope");
    }

    /** A level that can set an attempt limit. */
    public enum Scope {
        /** The client, set on {@link ClientBuilder}. */
        CLIENT("client"),
        /** The session, set on {@link SessionBuilder}. */
        SESSION("session"),
        /** The request itself. */
        REQUEST("request"),
        /** A level reported by a newer native library that this binding does not know. */
        UNKNOWN(null);

        private final String wire;

        Scope(String wire) {
            this.wire = wire;
        }

        /** Maps a native {@code lk_attempt_limit_scope_t}; {@code LK_ATTEMPT_LIMIT_UNSET} (no limit) maps to empty. */
        static Optional<Scope> fromCode(int code) {
            if (code == LkFfi.LK_ATTEMPT_LIMIT_UNSET()) {
                return Optional.empty();
            }
            if (code == LkFfi.LK_ATTEMPT_LIMIT_CLIENT()) {
                return Optional.of(CLIENT);
            }
            if (code == LkFfi.LK_ATTEMPT_LIMIT_SESSION()) {
                return Optional.of(SESSION);
            }
            if (code == LkFfi.LK_ATTEMPT_LIMIT_REQUEST()) {
                return Optional.of(REQUEST);
            }
            return Optional.of(UNKNOWN);
        }

        /** Maps a scope name from an attempt summary ({@code client}, {@code session}, {@code request}). */
        static Scope fromWire(String wire) {
            for (Scope scope : values()) {
                if (wire.equals(scope.wire)) {
                    return scope;
                }
            }
            return UNKNOWN;
        }
    }

    /** Reads one limit through a native {@code lk_*_get_*_attempt_limit} function. */
    static AttemptLimit read(Getter getter, MemorySegment handle) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment view = lk_attempt_limit_view_t.allocate(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            Ffi.check(getter.apply(handle, view, outErr), outErr);
            return fromView(view);
        }
    }

    /**
     * Sets one limit through a native {@code lk_*_set_*_attempt_limit} function. Native rejects a limit above the
     * inherited one with {@link LkErrorCode#INVALID_CONFIG} and keeps the previous setting.
     *
     * @throws IllegalArgumentException if {@code limit} is negative (native limits are unsigned)
     */
    static void set(Setter setter, MemorySegment handle, long limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("attempt limit must not be negative: " + limit);
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outErr = Ffi.ptrSlot(arena);
            Ffi.check(setter.apply(handle, limit, outErr), outErr);
        }
    }

    /** Removes a level's limit through a native {@code lk_*_clear_*_attempt_limit} function. */
    static void clear(Clearer clearer, MemorySegment handle) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outErr = Ffi.ptrSlot(arena);
            Ffi.check(clearer.apply(handle, outErr), outErr);
        }
    }

    /** Converts a filled {@code lk_attempt_limit_view_t}; its values only count when flagged present. */
    private static AttemptLimit fromView(MemorySegment view) {
        Optional<Long> configured = lk_attempt_limit_view_t.configured_present(view)
                ? Optional.of(lk_attempt_limit_view_t.configured(view)) : Optional.empty();
        Optional<Long> effective = lk_attempt_limit_view_t.effective_present(view)
                ? Optional.of(lk_attempt_limit_view_t.effective(view)) : Optional.empty();
        return new AttemptLimit(configured, effective, Scope.fromCode(lk_attempt_limit_view_t.scope(view)));
    }

    /** Native getter shape: {@code (handle, out_limit, out_err) -> lk_status_t}. */
    @FunctionalInterface
    interface Getter {
        int apply(MemorySegment handle, MemorySegment outLimit, MemorySegment outErr);
    }

    /** Native setter shape: {@code (handle, limit, out_err) -> lk_status_t}. */
    @FunctionalInterface
    interface Setter {
        int apply(MemorySegment handle, long limit, MemorySegment outErr);
    }

    /** Native clearer shape: {@code (handle, out_err) -> lk_status_t}. */
    @FunctionalInterface
    interface Clearer {
        int apply(MemorySegment handle, MemorySegment outErr);
    }
}

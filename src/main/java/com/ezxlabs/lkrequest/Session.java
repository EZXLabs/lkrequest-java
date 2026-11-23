package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A session that carries request-level shared state such as the cookie store, redirect policy, and
 * connection reuse; it is safe to use across threads.
 *
 * <p>Created via {@link Client#newSession()}; requests are built through methods like
 * {@link #request(String, String)}. The native session internally holds a reference to the client,
 * so it is safe to close the {@code Client} before the {@code Session}.
 */
public final class Session extends NativeHandle {

    /**
     * Serializes every cookie call on this handle. Native cookie getters return buffers owned by the handle, which
     * the next identical query or any cookie setter/removal/clear frees; holding this lock until the copy is done
     * keeps a concurrent call from freeing a buffer mid-read. {@link #duplicate()} handles have their own buffers.
     */
    private final ReentrantLock cookieLock = new ReentrantLock();

    private Session(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_session_free(handle));
    }

    static Session create(Client client) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outSession = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_session_new(client.ptr(), outSession, outErr);
            Ffi.check(status, outErr);
            return new Session(Ffi.readPtr(outSession));
        }
    }

    /** Package-private factory: wraps a raw handle produced by the builder into a Session. */
    static Session fromHandle(MemorySegment handle) {
        return new Session(handle);
    }

    /** Builds a request with a custom method. */
    public Request request(String method, String url) {
        return Request.create(this, method, url);
    }

    public Request get(String url) {
        return request("GET", url);
    }

    public Request post(String url) {
        return request("POST", url);
    }

    public Request put(String url) {
        return request("PUT", url);
    }

    public Request delete(String url) {
        return request("DELETE", url);
    }

    public Request head(String url) {
        return request("HEAD", url);
    }

    public Request patch(String url) {
        return request("PATCH", url);
    }

    // ---------------- Connection pool ----------------

    /** Connection pool stats: {@code h2}/{@code h1} are the idle connection counts per protocol, {@code total} is the current total connection count, {@code max} is the upper limit ({@code -1}, i.e. native {@code SIZE_MAX}, means unlimited — the default unless {@link SessionBuilder#maxConnections} or {@link ClientBuilder#maxConnectionsPerSession} sets a cap), and {@code atCapacity} indicates whether the limit has been reached. */
    public record ConnPoolStats(long h2, long h1, long total, long max, boolean atCapacity) {
    }

    /** Reads the connection pool stats. */
    public ConnPoolStats connectionPoolStats() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outH2 = Ffi.lenSlot(arena);
            MemorySegment outH1 = Ffi.lenSlot(arena);
            MemorySegment outTotal = Ffi.lenSlot(arena);
            MemorySegment outMax = Ffi.lenSlot(arena);
            MemorySegment outAtCap = arena.allocate(ValueLayout.JAVA_BOOLEAN);
            int st = LkFfi.lk_session_connection_pool_stats(
                    handle(), outH2, outH1, outTotal, outMax, outAtCap);
            Ffi.checkNoErr(st, "lk_session_connection_pool_stats");
            return new ConnPoolStats(Ffi.readLen(outH2), Ffi.readLen(outH1), Ffi.readLen(outTotal),
                    Ffi.readLen(outMax), outAtCap.get(ValueLayout.JAVA_BOOLEAN, 0));
        }
    }

    /** Clears the idle connections in the connection pool. */
    public void clearConnectionPool() {
        int st = LkFfi.lk_session_connection_pool_clear(handle());
        Ffi.checkNoErr(st, "lk_session_connection_pool_clear");
    }

    /** Warms up the connection to {@code url}: establishes it ahead of time and puts it into the pool so later requests can reuse it directly. */
    public void preconnect(String url) {
        Objects.requireNonNull(url, "url");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_preconnect(handle(), u, u.byteSize(), outErr);
            Ffi.check(st, outErr);
        }
    }

    /**
     * Asynchronously warms up the connection to {@code url}, returning a future immediately (no value)
     * without blocking the calling thread. Calling {@link CompletableFuture#cancel(boolean) cancel} on
     * the returned future propagates to native to abort the warm-up.
     */
    public CompletableFuture<Void> preconnectAsync(String url) {
        Objects.requireNonNull(url, "url");
        Op op;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment outOp = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_preconnect_async(handle(), u, u.byteSize(), outOp, outErr);
            Ffi.check(st, outErr);
            op = new Op(Ffi.readPtr(outOp));
        }
        // Warm-up has no result to retrieve; OK completes the future with null
        return op.toFuture(o -> null);
    }

    // ---------------- Attempt limits ----------------

    /** The extra HTTP attempt limit as set on this session and as in force for its requests, inheritance included. */
    public AttemptLimit extraHttpAttemptLimit() {
        return AttemptLimit.read(LkFfi::lk_session_get_extra_http_attempt_limit, handle());
    }

    /** The connect attempt limit as set on this session and as in force for its requests, inheritance included. */
    public AttemptLimit connectAttemptLimit() {
        return AttemptLimit.read(LkFfi::lk_session_get_connect_attempt_limit, handle());
    }

    // ---------------- Cookie ----------------

    /** Sets a cookie for {@code url}. */
    public void setCookie(String url, String name, String value) {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        cookieLock.lock();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment n = Ffi.utf8(arena, name);
            MemorySegment v = Ffi.utf8(arena, value);
            int st = LkFfi.lk_session_set_cookie(
                    handle(), u, u.byteSize(), n, n.byteSize(), v, v.byteSize());
            Ffi.checkNoErr(st, "lk_session_set_cookie");
        } finally {
            cookieLock.unlock();
        }
    }

    /**
     * Sets a cookie for {@code url} with attributes (path/domain/secure/httpOnly). An empty {@code domain} makes a
     * host-only cookie and an empty {@code path} uses the default path derived from {@code url}.
     */
    public void setCookie(String url, String name, String value, String path, String domain,
                          boolean secure, boolean httpOnly) {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(domain, "domain");
        cookieLock.lock();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment n = Ffi.utf8(arena, name);
            MemorySegment v = Ffi.utf8(arena, value);
            MemorySegment p = Ffi.utf8(arena, path);
            MemorySegment d = Ffi.utf8(arena, domain);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_set_cookie_with_attrs(handle(), u, u.byteSize(), n, n.byteSize(),
                    v, v.byteSize(), p, p.byteSize(), d, d.byteSize(), secure, httpOnly, outErr);
            Ffi.check(st, outErr);
        } finally {
            cookieLock.unlock();
        }
    }

    /** Gets the value of the cookie named {@code name} under {@code url}; returns {@link Optional#empty()} if it does not exist. */
    public Optional<String> getCookie(String url, String name) {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(name, "name");
        cookieLock.lock();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment n = Ffi.utf8(arena, name);
            MemorySegment outValPtr = Ffi.ptrSlot(arena);
            MemorySegment outValLen = Ffi.lenSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_get_cookie(
                    handle(), u, u.byteSize(), n, n.byteSize(), outValPtr, outValLen, outErr);
            if (st == Ffi.LK_OK) {
                return Optional.of(Ffi.utf8String(Ffi.readPtr(outValPtr), Ffi.readLen(outValLen)));
            }
            LkException ex = Ffi.takeError(outErr);
            if (ex.errorCode() == LkErrorCode.NOT_FOUND) {
                return Optional.empty();
            }
            throw ex;
        } finally {
            cookieLock.unlock();
        }
    }

    /**
     * Gets the unexpired cookies that would be sent to {@code url}, with their attributes: longest path first, then
     * oldest first. Cookies sharing a name stay separate entries. A {@code url} that matches nothing or is not a valid
     * URL yields an empty list.
     */
    public List<CookieInfo> getCookiesWithAttrs(String url) {
        Objects.requireNonNull(url, "url");
        String json;
        cookieLock.lock();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment outJson = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_get_cookies_with_attrs_json(
                    handle(), u, u.byteSize(), outJson, outLen, outErr);
            Ffi.check(st, outErr);
            json = Ffi.utf8String(Ffi.readPtr(outJson), Ffi.readLen(outLen));
        } finally {
            cookieLock.unlock();
        }
        return CookieInfo.listFromJson(json); // the lock only guards the borrowed native buffer
    }

    /**
     * Gets every unexpired cookie in this session across all domains and paths, including {@code Secure} and
     * {@code HttpOnly} ones, oldest first.
     */
    public List<CookieInfo> getAllCookies() {
        String json;
        cookieLock.lock();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outJson = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_get_all_cookies_json(handle(), outJson, outLen, outErr);
            Ffi.check(st, outErr);
            json = Ffi.utf8String(Ffi.readPtr(outJson), Ffi.readLen(outLen));
        } finally {
            cookieLock.unlock();
        }
        return CookieInfo.listFromJson(json);
    }

    /** Removes the cookie named {@code name} under {@code url}. */
    public void removeCookie(String url, String name) {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(name, "name");
        cookieLock.lock();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment n = Ffi.utf8(arena, name);
            int st = LkFfi.lk_session_remove_cookie(handle(), u, u.byteSize(), n, n.byteSize());
            Ffi.checkNoErr(st, "lk_session_remove_cookie");
        } finally {
            cookieLock.unlock();
        }
    }

    /** Clears all cookies of this session. */
    public void clearCookies() {
        cookieLock.lock();
        try {
            int st = LkFfi.lk_session_clear_cookies(handle());
            Ffi.checkNoErr(st, "lk_session_clear_cookies");
        } finally {
            cookieLock.unlock();
        }
    }

    /**
     * Clones an independent session handle: it shares the same underlying state (including the cookie
     * store and configuration) but has an independent lifecycle, each released by its own
     * {@link #close()}. Note that both handles see the <b>same cookies</b>.
     */
    public Session duplicate() {
        MemorySegment h = LkFfi.lk_session_clone(handle());
        if (h == null || h.address() == 0) {
            throw new LkException("lk_session_clone returned a null pointer",
                    LkErrorCode.UNKNOWN.code(), LkPhase.NONE.code(), false, -1, null);
        }
        return new Session(h);
    }

    /** Package-private access: the raw native pointer. */
    MemorySegment ptr() {
        return handle();
    }
}

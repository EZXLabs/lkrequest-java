package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.Request;
import com.ezxlabs.lkrequest.Response;
import com.ezxlabs.lkrequest.SessionPool;
import com.ezxlabs.lkrequest.SessionPoolBuilder;
import com.ezxlabs.lkrequest.SessionPoolGuard;

import java.time.Duration;

/**
 * Session pool example: demonstrates the "borrow a session -> send a request -> return it" reuse pattern,
 * and how it differs from a session's internal connection pool.
 *
 * <p><b>Note the distinction</b>: the {@link SessionPool} here pools <b>Session objects</b> (each session has
 * its own cookies/connection pool/optionally bound proxy), and the {@code idle}/{@code max} in
 * {@link SessionPool#stats()} count the <b>number of sessions</b>;
 * whereas the connection pool in {@code Session.connectionPoolStats()} counts the <b>TCP/TLS connections</b>
 * inside a single session -- the two are not the same thing.
 *
 * <p>Core API: {@link SessionPool#acquire()} takes a lease, {@link SessionPoolGuard#requestNew(String, String)}
 * sends a request, {@link SessionPool#acquireFresh(SessionPoolGuard)} marks the current session bad and swaps in
 * a fresh one. See {@link RequestGetExample} for how to run it.
 */
public final class SessionPoolExample {

    /** Probe URL. */
    private static final String URL = "https://example.com/";

    private SessionPoolExample() {
    }

    /** Program entry point: builds a session pool and demonstrates three usages -- borrow/return, requests outliving the guard, and mark-bad-and-swap. */
    public static void main(String[] args) {
        try (Client client = Client.create("chrome_149");
             // Session pool: at most 2 sessions, reclaimed after 5 minutes idle
             SessionPool pool = new SessionPoolBuilder(client)
                     .maxSessions(2)
                     .idleTimeout(Duration.ofMinutes(5))
                     .build()) {
            System.out.println("initial: " + fmt(pool));
            borrowAndRequest(pool, 1);
            borrowAndRequest(pool, 2);
            requestOutlivesGuard(pool);
            markBadAndFresh(pool);

            System.out.println("final: " + fmt(pool));
        }
    }

    /** Borrow a session -> send a request -> return it, printing pool stats before and after (watch the idle session count rise and fall). */
    private static void borrowAndRequest(SessionPool pool, int round) {
        System.out.println("== borrow #" + round + " ==");
        try (SessionPoolGuard guard = pool.acquire()) {
            System.out.println("  after borrow: " + fmt(pool));
            try (Response resp = guard.requestNew("GET", URL).send()) {
                System.out.println("  request status: " + resp.status());
            }
        } // guard.close() returns the session to the pool
        System.out.println("  after return: " + fmt(pool));
    }

    /** Demonstrates that a request's lifecycle is independent of the guard: the guard closes and returns the session first, yet the already-built request can still be sent normally. */
    private static void requestOutlivesGuard(SessionPool pool) {
        System.out.println("== request independent of guard ==");
        Request req;
        try (SessionPoolGuard guard = pool.acquire()) {
            req = guard.requestNew("GET", URL); // only create it, don't send yet
        } // session already returned to the pool
        try (Response resp = req.send()) {       // sent after the return, still valid
            System.out.println("  sent after returning session: " + resp.status());
        }
    }

    /** Mark the current session bad and swap in a fresh one: acquireFresh does not consume bad, which is still closed by try-with-resources. */
    private static void markBadAndFresh(SessionPool pool) {
        System.out.println("== mark bad and swap ==");
        try (SessionPoolGuard bad = pool.acquire();
             SessionPoolGuard fresh = pool.acquireFresh(bad)) {
            try (Response resp = fresh.requestNew("GET", URL).send()) {
                System.out.println("  request on fresh session: " + resp.status());
            }
        }
    }

    /** Format pool stats: idle = number of idle sessions / max = pool capacity. */
    private static String fmt(SessionPool pool) {
        SessionPool.Stats s = pool.stats();
        return "idle=" + s.idle() + ", max=" + s.max() + " (unit: sessions)";
    }
}

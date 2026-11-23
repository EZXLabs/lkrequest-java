package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** Cookie: session-store local round-trip (native-only) + request/response cookies (network). */
class CookieTest {

    private static final String URL = "https://example.com/";

    /** Session cookie local round-trip: set -> get -> remove -> clear. */
    @Test
    void sessionCookieRoundTrip() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            session.setCookie(URL, "sid", "abc123");
            assertEquals(Optional.of("abc123"), session.getCookie(URL, "sid"));

            session.removeCookie(URL, "sid");
            assertEquals(Optional.empty(), session.getCookie(URL, "sid"));

            session.setCookie(URL, "a", "1");
            session.setCookie(URL, "b", "2");
            session.clearCookies();
            assertEquals(Optional.empty(), session.getCookie(URL, "a"));
            assertEquals(Optional.empty(), session.getCookie(URL, "b"));
        }
    }

    /** Fetching a non-existent cookie returns empty. */
    @Test
    void getAbsentCookieReturnsEmpty() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            assertEquals(Optional.empty(), session.getCookie(URL, "nope"));
        }
    }

    /** Setting with attributes does not throw, and the value can be read back. */
    @Test
    void setCookieWithAttrs() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            session.setCookie(URL, "k", "v", "/", "example.com", true, true);
            assertEquals(Optional.of("v"), session.getCookie(URL, "k"));
        }
    }

    /**
     * Cookie calls on one shared session from many threads: every read must return a value that was written. Native
     * cookie getters hand out buffers that a concurrent setter/removal/clear or a repeated query frees, so without
     * {@code Session}'s cookie lock readers see freed memory (garbage values, or JSON that fails to parse). The
     * attribute readers join in when the library exports them.
     */
    @Test
    void cookieCallsShareSafely() throws InterruptedException {
        NativeSupport.assumeNativeLoaded();
        Pattern value = Pattern.compile("v\\d+x{2000}");
        boolean attrs = NativeSupport.hasSymbol("lk_session_get_all_cookies_json");
        ConcurrentLinkedQueue<String> failures = new ConcurrentLinkedQueue<>();
        long deadline = System.nanoTime() + 300_000_000L;
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            List<Thread> threads = new ArrayList<>();
            for (int t = 0; t < 4; t++) {
                int id = t;
                threads.add(start(failures, () -> {
                    for (int i = 0; System.nanoTime() < deadline; i++) {
                        switch (i % 8) {
                            case 6 -> session.removeCookie(URL, "k");
                            case 7 -> session.clearCookies();
                            default -> session.setCookie(URL, "k", "v" + (id * 1_000_000 + i) + "x".repeat(2000));
                        }
                    }
                }));
                threads.add(start(failures, () -> {
                    while (System.nanoTime() < deadline && failures.isEmpty()) {
                        session.getCookie(URL, "k").filter(v -> !value.matcher(v).matches())
                                .ifPresent(v -> failures.add("getCookie has " + v.length() + " chars"));
                        if (attrs) {
                            Stream.concat(session.getAllCookies().stream(), session.getCookiesWithAttrs(URL).stream())
                                    .filter(c -> !value.matcher(c.value()).matches())
                                    .forEach(c -> failures.add("cookie attribute reader=" + c));
                        }
                    }
                }));
            }
            for (Thread thread : threads) {
                thread.join();
            }
        }
        if (!failures.isEmpty()) {
            fail(failures.size() + " bad reads, first: " + failures.peek());
        }
    }

    /**
     * Many threads issuing the same cookie read at the same instant, round after round. Every call replaces the
     * buffer the previous call returned, and callers released together queue on the native cache lock and leave it
     * back to back, so without {@code Session}'s cookie lock one thread frees the buffer another is still copying.
     * (Readers that merely loop rarely collide: the native critical section is tiny.)
     */
    @Test
    void simultaneousReadsShareSafely() throws InterruptedException {
        NativeSupport.assumeNativeLoaded();
        boolean attrs = NativeSupport.hasSymbol("lk_session_get_all_cookies_json");
        int threads = 8;
        int rounds = 3000;
        ConcurrentLinkedQueue<String> failures = new ConcurrentLinkedQueue<>();
        CyclicBarrier barrier = new CyclicBarrier(threads);
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            // A jar big enough that building the answer takes a while
            for (int i = 0; i < 40; i++) {
                session.setCookie(URL, "pad" + i, "x".repeat(80));
            }
            // A long value, so a reader spends real time copying it out of native memory
            String fixed = "f".repeat(3000);
            session.setCookie(URL, "k", fixed);
            List<CookieInfo> expected = attrs ? session.getAllCookies() : List.of();
            List<Thread> workers = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                boolean readAll = attrs && t % 2 == 0;
                workers.add(start(failures, () -> {
                    for (int round = 0; round < rounds; round++) {
                        try {
                            barrier.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException | BrokenBarrierException | TimeoutException e) {
                            failures.add("barrier: " + e);
                            return;
                        }
                        // A bad read must not skip the next barrier, or the other threads would wait for it
                        try {
                            if (readAll) {
                                List<CookieInfo> got = session.getAllCookies();
                                if (!got.equals(expected)) {
                                    failures.add("getAllCookies returned " + got.size() + " cookies, expected "
                                            + expected.size());
                                }
                            } else {
                                Optional<String> got = session.getCookie(URL, "k");
                                if (!got.equals(Optional.of(fixed))) {
                                    failures.add("getCookie has " + got.map(String::length) + " chars");
                                }
                            }
                        } catch (RuntimeException e) {
                            failures.add(e.toString());
                        }
                    }
                }));
            }
            for (Thread worker : workers) {
                worker.join();
            }
        }
        if (!failures.isEmpty()) {
            fail(failures.size() + " bad reads, first: " + failures.peek());
        }
    }

    /** Starts a platform thread that records an exception in {@code failures} instead of only printing it. */
    private static Thread start(Queue<String> failures, Runnable body) {
        return Thread.ofPlatform().start(() -> {
            try {
                body.run();
            } catch (RuntimeException e) {
                failures.add(e.toString());
            }
        });
    }

    /** Request-level cookie: sent to postman-echo, the echoed body contains the cookie value that was set. */
    @Test
    void requestCookieSentToServer() {
        NativeSupport.assumeNetwork();
        try (Client client = Client.createDefault();
             Session session = client.newSession();
             Response resp = session.get("https://postman-echo.com/get")
                     .cookie("token", "xyz789")
                     .send()) {
            assertEquals(200, resp.status());
            assertTrue(resp.text().contains("xyz789"), () -> "resp=" + resp.text());
        }
    }

    /** Response-level cookie: hitting an endpoint that issues Set-Cookie, cookies() is readable and the session captures that cookie. */
    @Test
    void responseCapturesSetCookie() {
        NativeSupport.assumeNetwork();
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            try (Response resp = session.get("https://postman-echo.com/cookies/set?foo=bar").send()) {
                assertNotNull(resp.cookies());
            }
            assertEquals(Optional.of("bar"), session.getCookie("https://postman-echo.com/", "foo"));
        }
    }
}

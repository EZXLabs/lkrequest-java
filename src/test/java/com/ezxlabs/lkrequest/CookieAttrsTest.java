package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.CookieInfo.SameSite;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Session#getCookiesWithAttrs} / {@link Session#getAllCookies}, ported from upstream's FFI cookie attribute
 * tests, plus the JSON mapping behind them. The native tests are offline and skip on libraries that predate the
 * readers; the mapping tests are pure logic.
 */
class CookieAttrsTest {

    private static final String READER = "lk_session_get_all_cookies_json";

    /** Scope, order and attributes of cookies set on the session. */
    @Test
    void readersPreserveScopeAndOrder() {
        NativeSupport.assumeSymbol(READER);
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            assertEquals(List.of(), session.getAllCookies());
            // An empty domain sets a host-only cookie
            session.setCookie("https://a.example.test/", "dup", "root", "/", "", false, true);
            session.setCookie("https://a.example.test/api", "dup", "api", "/api", "example.test", true, true);
            session.setCookie("https://b.other.test/", "dup", "other", "/", "", false, true);

            List<CookieInfo> all = session.getAllCookies();
            assertEquals(3, all.size(), () -> "all=" + all);
            CookieInfo root = all.get(0);
            CookieInfo api = all.get(1);
            assertEquals(new CookieInfo("dup", "root", Optional.of("a.example.test"), true, "/", false, true,
                    Optional.empty(), Optional.empty()), root);
            assertEquals(new CookieInfo("dup", "api", Optional.of("example.test"), false, "/api", true, true,
                    Optional.empty(), Optional.empty()), api);
            assertEquals("other", all.get(2).value());
            assertFalse(root.isPersistent());

            String url = "https://a.example.test/api/users";
            assertEquals(List.of(api, root), session.getCookiesWithAttrs(url));
            assertEquals(List.of(root), session.getCookiesWithAttrs("http://a.example.test/api/users"));
            assertEquals(List.of(api), session.getCookiesWithAttrs("https://sub.a.example.test/api"));
            assertEquals(List.of(root), session.getCookiesWithAttrs("https://a.example.test/apix"));
            assertEquals(List.of(), session.getCookiesWithAttrs("https://unrelated.test/"));
            assertEquals(List.of(), session.getCookiesWithAttrs("not-a-url"));

            session.setCookie(url, "new", "value");
            assertEquals(4, session.getAllCookies().size());
            session.clearCookies();
            assertEquals(List.of(), session.getAllCookies());
            assertEquals(List.of(), session.getCookiesWithAttrs(url));
        }
    }

    /** An empty path falls back to the default path derived from the URL. */
    @Test
    void emptyPathUsesDefaultPath() {
        NativeSupport.assumeSymbol(READER);
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            session.setCookie("https://a.example.test/dir/page", "p", "v", "", "", false, false);
            List<CookieInfo> all = session.getAllCookies();
            assertEquals(1, all.size(), () -> "all=" + all);
            assertEquals("/dir", all.getFirst().path());
            assertTrue(all.getFirst().hostOnly());
        }
    }

    /** Cookies received from a local server keep Max-Age expiry, HttpOnly and SameSite; expired ones are dropped. */
    @Test
    void readersReportExpiryAndSameSiteFromResponses() throws IOException {
        NativeSupport.assumeSymbol(READER);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/set-cookie-attrs", exchange -> {
            exchange.getResponseHeaders().add("Set-Cookie", "ttl=live; Path=/; Max-Age=3600; HttpOnly; SameSite=Lax");
            exchange.getResponseHeaders().add("Set-Cookie", "session=present; Path=/; SameSite=Strict");
            exchange.getResponseHeaders().add("Set-Cookie", "expired=gone; Path=/; Max-Age=0");
            byte[] body = "cookies".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/set-cookie-attrs";
            long before = Instant.now().getEpochSecond();
            try (Response resp = session.get(url).send()) {
                assertEquals(200, resp.status());
            }
            long after = Instant.now().getEpochSecond();

            List<CookieInfo> all = session.getAllCookies();
            assertEquals(all, session.getCookiesWithAttrs(url));
            assertEquals(2, all.size(), () -> "all=" + all);

            CookieInfo ttl = named(all, "ttl");
            assertEquals(Optional.of(SameSite.LAX), ttl.sameSite());
            assertTrue(ttl.httpOnly());
            assertTrue(ttl.isPersistent());
            long expires = ttl.expires().orElseThrow().getEpochSecond();
            assertTrue(expires >= before + 3600 && expires <= after + 3600, () -> "expires=" + expires);

            CookieInfo sessionCookie = named(all, "session");
            assertEquals(Optional.of(SameSite.STRICT), sessionCookie.sameSite());
            assertEquals(Optional.empty(), sessionCookie.expires());
            assertEquals(Optional.of("127.0.0.1"), sessionCookie.domain());
            assertTrue(sessionCookie.hostOnly());
        } finally {
            server.stop(0);
        }
    }

    /**
     * An empty Max-Age is ignored, so an earlier Max-Age or Expires decides, and cookies that end up expired are not
     * stored (ported from upstream 0.2.4's FFI round trip).
     */
    @Test
    void emptyMaxAgeIsIgnored() throws IOException {
        NativeSupport.assumeLibraryAtLeast("0.2.4");
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/cookie-empty-max-age", exchange -> {
            exchange.getResponseHeaders().add("Set-Cookie",
                    "expired=gone; Path=/; Max-Age=; Expires=Thu, 01 Jan 1970 00:00:00 GMT");
            exchange.getResponseHeaders().add("Set-Cookie",
                    "valid=live; Path=/; Max-Age=3600; Max-Age=; Expires=Thu, 01 Jan 1970 00:00:00 GMT");
            exchange.getResponseHeaders().add("Set-Cookie", "session=live; Path=/; Max-Age=; Max-Age=");
            exchange.getResponseHeaders().add("Set-Cookie", "deleted=gone; Path=/; Max-Age=0; Max-Age=");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.createContext("/cookie-echo", exchange -> {
            byte[] body = String.join("; ", exchange.getRequestHeaders().getOrDefault("Cookie", List.of()))
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            try (Response resp = session.get(base + "/cookie-empty-max-age").send()) {
                assertEquals(200, resp.status());
            }
            try (Response resp = session.get(base + "/cookie-echo").send()) {
                assertEquals("valid=live; session=live", resp.text());
            }

            String url = base + "/";
            assertEquals(Optional.empty(), session.getCookie(url, "expired"));
            assertEquals(Optional.empty(), session.getCookie(url, "deleted"));
            assertEquals(Optional.of("live"), session.getCookie(url, "valid"));
            assertEquals(Optional.of("live"), session.getCookie(url, "session"));

            List<CookieInfo> all = session.getAllCookies();
            assertEquals(2, all.size(), () -> "all=" + all);
            assertTrue(named(all, "valid").isPersistent());
            CookieInfo sessionCookie = named(all, "session");
            assertTrue(sessionCookie.hostOnly());
            assertFalse(sessionCookie.isPersistent());
        } finally {
            server.stop(0);
        }
    }

    /** Escapes, nulls, expiry, every SameSite spelling and ignored unknown fields decode as expected (pure logic). */
    @Test
    void decodesNativeJson() {
        String json = """
                [{"name":"a\\"b","value":"caf\\u00e9\\n","domain":null,"host_only":false,"path":"/",\
                "secure":true,"http_only":false,"same_site":"None","expires_unix":1700000000,"future":{"x":[1]}},
                 {"name":"s","value":"","domain":"x.test","host_only":true,"path":"/p",\
                "secure":false,"http_only":true,"same_site":"Strict","expires_unix":null}]
                """;
        assertEquals(List.of(
                new CookieInfo("a\"b", "café\n", Optional.empty(), false, "/", true, false,
                        Optional.of(SameSite.NONE), Optional.of(Instant.ofEpochSecond(1_700_000_000L))),
                new CookieInfo("s", "", Optional.of("x.test"), true, "/p", false, true,
                        Optional.of(SameSite.STRICT), Optional.empty())),
                CookieInfo.listFromJson(json));
        assertEquals(List.of(), CookieInfo.listFromJson("[]"));
        assertEquals(Optional.of(SameSite.LAX),
                CookieInfo.listFromJson("[" + VALID.replace("\"same_site\":null", "\"same_site\":\"lax\"") + "]")
                        .getFirst().sameSite(), "the native spelling is matched case-insensitively");
    }

    /** SameSite keeps the spelling used in Set-Cookie. */
    @Test
    void sameSiteWireNames() {
        assertEquals(List.of("Strict", "Lax", "None"),
                List.of(SameSite.STRICT.wire(), SameSite.LAX.wire(), SameSite.NONE.wire()));
    }

    /** Malformed or unexpected documents are rejected instead of yielding partial data (pure logic). */
    @Test
    void rejectsUnexpectedJson() {
        // The template itself must be valid, or every rejection below would pass vacuously
        assertEquals(1, CookieInfo.listFromJson("[" + VALID + "]").size());

        for (String bad : List.of(
                "", "[{\"name\":", "[] x", "{}", "null", "[1]",
                "[" + VALID.replace("\"name\":\"n\"", "\"name\":1") + "]",
                "[" + VALID.replace("\"path\":\"/\",", "") + "]",
                "[" + VALID.replace("\"host_only\":true", "\"host_only\":\"yes\"") + "]",
                "[" + VALID.replace("\"same_site\":null", "\"same_site\":\"Bogus\"") + "]",
                "[" + VALID.replace("\"expires_unix\":null", "\"expires_unix\":\"soon\"") + "]",
                "[" + VALID.replace("\"expires_unix\":null", "\"expires_unix\":1.5") + "]")) {
            assertThrows(IllegalStateException.class, () -> CookieInfo.listFromJson(bad), bad);
        }
        assertThrows(NullPointerException.class, () -> new CookieInfo("n", "v", null, true, "/", false, false,
                Optional.empty(), Optional.empty()));
    }

    /** A valid entry; the rejection test breaks it one field at a time. */
    private static final String VALID = "{\"name\":\"n\",\"value\":\"v\",\"domain\":\"d\",\"host_only\":true,"
            + "\"path\":\"/\",\"secure\":false,\"http_only\":false,\"same_site\":null,\"expires_unix\":null}";

    /** Finds the only cookie named {@code name}. */
    private static CookieInfo named(List<CookieInfo> cookies, String name) {
        List<CookieInfo> found = cookies.stream().filter(c -> c.name().equals(name)).toList();
        assertEquals(1, found.size(), () -> name + " in " + cookies);
        return found.getFirst();
    }
}

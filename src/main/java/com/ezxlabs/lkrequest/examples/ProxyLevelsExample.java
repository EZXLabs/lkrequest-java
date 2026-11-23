package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.LkException;
import com.ezxlabs.lkrequest.Request;
import com.ezxlabs.lkrequest.Response;
import com.ezxlabs.lkrequest.Session;
import com.ezxlabs.lkrequest.SessionBuilder;

/**
 * Proxy example: demonstrates the three levels of proxy configuration and how they override one another.
 *
 * <ul>
 *   <li><b>Client level</b>: {@link com.ezxlabs.lkrequest.ClientBuilder#fallbackProxyToDirect(boolean)}
 *       — not a proxy URL, but a behavior switch for "whether to fall back to a direct connection when the proxy is unavailable".</li>
 *   <li><b>Session level</b>: {@link SessionBuilder#proxy(String)} — every request in this session uses this proxy by default.</li>
 *   <li><b>Request level</b>: {@link Request#proxy(String)} — overrides the session proxy, effective only for this single request.</li>
 * </ul>
 *
 * <p>Requests hit httpbin.org/ip, which echoes back the egress IP, making it easy to verify whether the proxy is actually in effect.
 * Before running, replace the placeholder proxy addresses below with your real proxy; see {@link RequestGetExample} for how to run it.
 */
public final class ProxyLevelsExample {

    /** Placeholder: session-level proxy, replace with your real proxy. */
    private static final String SESSION_PROXY = "http://127.0.0.1:7897";
    /** Placeholder: request-level proxy, used to demonstrate overriding the session proxy. */
    private static final String REQUEST_PROXY = "http://127.0.0.1:10808";
    /** Endpoint that echoes back the egress IP. */
    private static final String IP_ECHO = "https://httpbin.org/ip";

    private ProxyLevelsExample() {
    }

    /** Program entry point: demonstrates the three scenarios of session-level, request-level override, and direct connection. */
    public static void main(String[] args) {
        // Client-level switch: when enabled, an unavailable proxy falls back to a direct connection. Note — once enabled you can't tell "went through proxy" from "fell back to direct",
        // so this example keeps it off, letting proxy failures throw errors faithfully, making it easy to observe whether each level takes effect.
        try (Client client = Client.builder()
                .preset("chrome_149")
                // .fallbackProxyToDirect(true)   // enable in production if you want fault tolerance
                .build()) {

            // 1) Session level: every request in the proxied session uses SESSION_PROXY by default
            try (Session proxied = new SessionBuilder(client).proxy(SESSION_PROXY).build()) {
                System.out.println("== Session-level proxy: uses " + SESSION_PROXY + " by default ==");
                sendAndPrintOrigin(proxied.get(IP_ECHO));

                // 2) Request level: this single request on the same session switches to REQUEST_PROXY, overriding the session proxy
                System.out.println("== Request-level override: this time switches to " + REQUEST_PROXY + " ==");
                sendAndPrintOrigin(proxied.get(IP_ECHO).proxy(REQUEST_PROXY));
            }

            // 3) Direct-connection baseline: a session with no proxy connects directly, for comparison against the egress IPs above
            try (Session direct = client.newSession()) {
                System.out.println("== Direct connection (no proxy) ==");
                sendAndPrintOrigin(direct.get(IP_ECHO));
            }
        }
    }

    /** Sends the request and prints the egress IP; errors such as an unavailable proxy are reported gracefully as {@link LkException}, without interrupting the subsequent demos. */
    private static void sendAndPrintOrigin(Request request) {
        try (Response resp = request.send()) {
            System.out.println("  Status: " + resp.status() + "  Egress IP: " + resp.text().strip());
        } catch (LkException e) {
            System.out.println("  Request failed: [" + e.errorCode() + "] " + e.getMessage());
        }
    }
}

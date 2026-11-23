package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** ClientBuilder / SessionBuilder tests. */
class BuilderTest {

    /** ClientBuilder: builds successfully after chaining several config options. */
    @Test
    void clientBuilderConfigChainBuilds() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = new ClientBuilder()
                .preset("chrome_148")
                .verify(true)
                .useNativeCerts(true)
                .maxHeaderCount(100)
                .maxResponseBodySize(10_000_000)
                .timeoutTotal(Duration.ofSeconds(30))
                .timeoutTcpConnect(Duration.ofSeconds(10))
                .dns(DnsConfig.SYSTEM)
                .randomize(RandomizeMode.OFF, 0)
                .addDefaultHeader("X-Test", "1")
                .addHeaderOrder("x-test")
                .fallbackProxyToDirect(true)
                .build()) {
            assertNotNull(client);
        }
    }

    /** A client built via the Client.builder() convenience entry point can send requests. */
    @Test
    void clientBuilderProducesWorkingClient() {
        NativeSupport.assumeNetwork();
        try (Client client = Client.builder()
                .preset("chrome_148")
                .timeoutTotal(Duration.ofSeconds(30))
                .build();
             Session session = client.newSession();
             Response resp = session.get("https://www.baidu.com/").send()) {
            assertEquals(200, resp.status());
        }
    }

    /** SessionBuilder: builds successfully after chained configuration. */
    @Test
    void sessionBuilderConfigChainBuilds() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = Client.createDefault();
             Session session = new SessionBuilder(client)
                     .maxRedirects(5)
                     .idleTimeout(Duration.ofSeconds(60))
                     .maxConnections(8)
                     .retryFixed(2, Duration.ofMillis(200))
                     .defaultAcceptEncoding(AcceptEncoding.GZIP, AcceptEncoding.BR)
                     .addHeaderOrder("accept")
                     .build()) {
            assertNotNull(session);
        }
    }

    /** A session built by SessionBuilder can send requests. */
    @Test
    void sessionBuilderProducesWorkingSession() {
        NativeSupport.assumeNetwork();
        try (Client client = Client.createDefault();
             Session session = new SessionBuilder(client).maxRedirects(5).build();
             Response resp = session.get("https://www.baidu.com/").send()) {
            assertEquals(200, resp.status());
        }
    }
}

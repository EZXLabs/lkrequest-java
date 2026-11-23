package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Phase timings and connection details of one request, from {@link Response#diagnostics()},
 * {@link StreamingResponse#diagnostics()} or {@link LkException#diagnostics()}.
 *
 * <p>Every component can be empty: a phase that did not run has no timing (a reused connection skips DNS, TCP and
 * TLS; plain HTTP has no TLS; only HTTP/3 has a QUIC handshake), and a request that failed early stops recording.
 *
 * @param dns         time spent resolving the host name
 * @param tcp         time spent establishing the TCP connection
 * @param tls         time spent on the TLS handshake
 * @param quic        time spent on the QUIC handshake, for HTTP/3
 * @param ttfb        time to the first response byte
 * @param total       wall-clock time of the whole request
 * @param remoteAddr  the {@code ip:port} the request connected to
 * @param protocol    the negotiated application protocol, for example {@code h2}, {@code http/1.1} or {@code h3}
 * @param cipherSuite the negotiated TLS cipher suite as native reports it, for example {@code 0x1301}
 * @param trustAnchor the Trust Anchor Identifiers negotiation of the TLS connection the request opened; empty when it
 *                    reused a connection, used plain HTTP or failed before the TLS handshake
 */
public record RequestDiagnostics(Optional<Duration> dns, Optional<Duration> tcp, Optional<Duration> tls,
                                 Optional<Duration> quic, Optional<Duration> ttfb, Optional<Duration> total,
                                 Optional<String> remoteAddr, Optional<String> protocol,
                                 Optional<String> cipherSuite, Optional<TrustAnchorInfo> trustAnchor) {

    /** Rejects {@code null} for every component, so absence is always spelled {@link Optional#empty()}. */
    public RequestDiagnostics {
        Objects.requireNonNull(dns, "dns");
        Objects.requireNonNull(tcp, "tcp");
        Objects.requireNonNull(tls, "tls");
        Objects.requireNonNull(quic, "quic");
        Objects.requireNonNull(ttfb, "ttfb");
        Objects.requireNonNull(total, "total");
        Objects.requireNonNull(remoteAddr, "remoteAddr");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(cipherSuite, "cipherSuite");
        Objects.requireNonNull(trustAnchor, "trustAnchor");
    }

    /** Decodes the diagnostics JSON object; {@code {}}, which native uses for "nothing recorded", maps to all-empty. */
    static RequestDiagnostics fromJson(String json) {
        JsonNode object = Json.parseObject(json);
        return new RequestDiagnostics(
                Json.optLong(object, "dns_ms").map(Duration::ofMillis),
                Json.optLong(object, "tcp_ms").map(Duration::ofMillis),
                Json.optLong(object, "tls_ms").map(Duration::ofMillis),
                Json.optLong(object, "quic_ms").map(Duration::ofMillis),
                Json.optLong(object, "ttfb_ms").map(Duration::ofMillis),
                Json.optLong(object, "total_ms").map(Duration::ofMillis),
                Json.optText(object, "remote_addr"),
                Json.optText(object, "protocol"),
                Json.optText(object, "cipher_suite"),
                Json.optObject(object, "trust_anchor").map(TrustAnchorInfo::fromJson));
    }
}

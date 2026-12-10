# Changelog

All important changes to this project will be documented in this file.

## lkrequest-java 0.1.1

Bundles the lkrequest 0.3.1 native library (C ABI version 1).

### Features

- **TLS Profile Extraction**: `LkPreset.extractTlsProfile(name, clientHello)` turns one captured ClientHello, the handshake message or its complete TLS records, into an editable TLS profile without network I/O. The returned `TlsProfileExtraction` holds the profile for `ClientBuilder.tlsProfileJson(...)`, the fields as captured, and `requiresReview()` notes on what one capture cannot establish, such as extension shuffling, padding and ECH. The profile sends the captured extensions in their captured order on every connection. `LkRequest.featureSupported("tls-profile-extraction")` reports the capability. Strict ClientHello mirroring is not part of the C ABI.
- **Chrome 159 Preset**: `chrome_159` (Windows Chrome 159.0.8154.59) has the same TLS, HTTP/2 and QUIC fingerprint as `chrome_158`. The default preset remains `chrome_155`.

### Fixes

- **HTTP/2 HPACK Indexing**: Pseudo-headers follow Chromium's HPACK indexing. An exact match uses an indexed field, `:authority` is inserted on a miss, and other pseudo-header misses are sent as literals without indexing.
- **Dependency Advisories**: The native library upgrades cookie to 0.18.3, url to 2.5.9, hpke to 0.15.2 and serde_json to 1.0.157 to address RustSec findings.

## lkrequest-java 0.1.0

Java bindings for the `lkrequest` Rust HTTP client, using Java's Foreign Function & Memory
API (FFM, JEP 454). Maven coordinates: `com.ezxlabs:lkrequest:0.1.0`; Java packages:
`com.ezxlabs.lkrequest`; Java module: `com.ezxlabs.lkrequest`.

### Features

- **Java FFM Bindings**: Native downcalls and upcalls without a JNI shim, with builders, typed errors and automatic handle management.
- **Browser Fingerprint Presets**: TLS, HTTP/2 and QUIC fingerprints selected by name, including Chrome presets through `chrome_158`, Firefox 133/147/156 and Safari 18/26. The default is `chrome_155`; enumerate available presets with `LkPreset.names()` and inspect them with `LkPreset.detailJson(name)`.
- **HTTP/2 Fingerprint Control**: SETTINGS order, pseudo-header order, WINDOW_UPDATE, browser-specific HEADERS priorities and DATA framing. `Request.h2PriorityWeight(weight)` overrides a request's legacy priority weight in the range 0 to 255.
- **HTTP/3 and QUIC**: Chrome QUIC/H3 profiles, Alt-Svc discovery, QUIC/TCP racing and HTTP/2 fallback. Session and request-level protocol preferences are supported, with the negotiated version available through `Response.negotiatedVersion()`.
- **HTTP/1.1 Header Casing**: `ClientBuilder.http1TitleCaseHeaders(false)` selects lowercase header names instead of the default Title-Case; `Host` remains capitalized.
- **Fingerprint Randomization**: TLS extension-order jitter and cross-layer synthetic fingerprints through `RandomizeMode.EXTENSION_ORDER`, `RECOMBINE` and `FULL`.
- **Custom Profiles and Bundles**: `LkPreset.exportJson(name)` writes a preset as a complete, reloadable profile bundle, which `ClientBuilder.presetJson(...)` and `presetFile(...)` load back, edited or not; a rejected bundle throws `LkException` whose `presetError()` gives a stable code and the JSON path. `tlsProfileJson(...)`, `h2ProfileJson(...)` and `quicTlsProfileJson(...)` replace a single layer, and `useTcpTlsProfileForQuic()` gives QUIC the TCP TLS profile. Edited fields do not by themselves make traffic match a real browser.
- **Synchronous and Asynchronous Requests**: `send()` and `sendAsync()`, with `CompletableFuture` cancellation propagated to the native request. Asynchronous operations share a virtual-thread wait mechanism.
- **Streaming Responses**: Synchronous and asynchronous streaming sends and chunk reads, with `abort()` for cancellation. Natural EOF returns `null`; reading after abort or close throws `STREAM_CLOSED`.
- **Sessions and Connection Pools**: Cookie jars, connection reuse, HTTP/2 multiplexing, preconnection, configurable limits, redirects and fixed or exponential retry policies.
- **Timeouts**: DNS, TCP, TLS, QUIC and response-header deadlines, a total deadline of 120 seconds by default that covers reading the body, streaming bodies included, and an optional read-idle timeout for each body read. Every deadline can be turned off, the total one for long-lived streams for instance.
- **Attempt Limits and Summaries**: `connectAttemptLimit(...)` and `extraHttpAttemptLimit(...)` cap how many connections a request may start and how often it may be resent, set per client, session or request; a level inherits its parent's limit and may only tighten it. `Request.attemptSummary(true)` records an `AttemptSummary`, read from the response, stream or exception: submissions, redirects, connections started and why a recovery was refused. Neither enables a retry or sets a deadline.
- **Proxy and Session Pools**: Proxy rotation, dynamic `ProxyProvider` callbacks, health checks, cooldown, bad-proxy marking, synchronous and asynchronous acquisition, and connection statistics.
- **Structured Proxy Configuration**: HTTP CONNECT, SOCKS5 and SOCKS5H proxies, with URL credentials or `ProxyConfig` for username/password and static HTTP authentication schemes. Credentials can use `Proxy-Authorization` or `Authorization`; `identity()` supplies the pool's cooldown key.
- **Experimental MASQUE Configuration**: `MasqueConfig` configures RFC 9298 CONNECT-UDP proxies, including outer-connection trust, server name and tunnel lifecycle. Requires a separately built native library with the `masque` feature.
- **DNS and SOCKS5 UDP Probing**: Built-in resolvers, custom resolver addresses, Java `DnsResolver` callbacks and synchronous or asynchronous SOCKS5 UDP ASSOCIATE probes.
- **Typed Cookie Readers**: `Session.getCookiesWithAttrs(url)` and `getAllCookies()` return `CookieInfo` records with domain, path, host-only, Secure, HttpOnly, SameSite and expiry information. Cookie access on a shared session is serialized until borrowed native data has been copied.
- **Request Bodies and Headers**: Byte, text, JSON, form and multipart bodies; bearer and basic authentication; configurable header and cookie order; gzip, Brotli, deflate and zstd decompression.
- **TLS Configuration**: Custom CA certificates, system certificate stores, ECH configuration, TLS key logging, TLS and QUIC session cache control (`tlsSessionCache`, `tlsSessionCacheTtl`) and JA4T-style TCP fingerprint configuration.
- **Trust Anchor Identifiers**: `trustAnchorPolicy(...)`, `addTrustAnchorBinding(...)` and `LkTrustAnchor.identity(...)` configure TLS trust-anchor advertisement, optional one-time recovery and root identities. `TrustAnchorInfo` reports the negotiation through request diagnostics; assigning an identifier does not add trust.
- **Typed Diagnostics and Errors**: `Response.diagnostics()`, `StreamingResponse.diagnostics()` and `LkException.diagnostics()` expose phase timings, the QUIC handshake included, connection details and trust-anchor negotiation through `RequestDiagnostics`. Errors include a code, phase, retryability and optional HTTP status.
- **Logging and Metrics**: Process-wide native log callbacks or file logging through `LkLog`, with a shared one-time initialization guard. `LkMetrics.snapshot()` exposes native counters when telemetry is compiled in.
- **Bundled Native Loading**: Explicit library-path override, platform-matched classpath extraction or system-library fallback. Handles implement `AutoCloseable`, have idempotent `close()` and a Cleaner fallback.

### Reliability and Security

- **Private Native Cache**: Extracted libraries use an owner-controlled cache, validate ownership and content before reuse, and fall back to a private directory when a predictable cache path is unsafe.
- **Proxy Routing Safety**: Pools configured with proxies or a provider wait for a usable proxy instead of silently connecting directly. A returned session can satisfy a waiting acquisition; sessions marked bad are retired.
- **Redirect and Retry Safety**: Cross-origin redirects filter sensitive default headers, redirect timeouts cover the full chain, and retries respect request replay safety and keep the original total deadline. A cancelled or completed request cannot be submitted again through a redirect, a recovery or a TCP/QUIC race.
- **Protocol Hardening**: The native engine includes TLS handshake record reassembly, ECH/HRR and PSK binder handling, HTTP/2 frame and stream validation, QPACK dynamic-table decoding and QUIC fallback connection reuse. HTTP/2 receive windows follow the local window, so Firefox-profile downloads do not stall after 128 KiB; P-521, TLS 1.2 session-ID resumption and Safari's 3DES suites are supported; a fatal TLS alert after the handshake fails an HTTP/1.1 request with `TLS`; and malformed DNS responses cannot force large allocations.
- **Request Data Handling**: Cookie ordering follows path length and creation time, empty `Max-Age` values are ignored, multipart names are escaped, and stacked content encodings and both deflate formats are supported.

### Requirements and Limitations

- **Java**: Requires JDK 22 or later and `--enable-native-access=ALL-UNNAMED` (`com.ezxlabs.lkrequest` instead on the module path). Development and tests use JDK 25.
- **Jackson**: `jackson-databind` 2.18.2 is a runtime dependency; any 2.x from 2.10 on works (2.10 through 2.21 tested), so an application's own Jackson version can take its place. Jackson types do not appear in the public API; small stable documents map to records, while large fingerprint profile documents remain JSON strings.
- **Optional Native Features**: Bundled libraries include `quic-h3` and `synthetic-fp`, but not `masque`, `doh` or `telemetry`. MASQUE configuration requires a custom library; metrics report zeros without telemetry. DoH presets need a `doh` library; with bundled libraries, use system DNS, `dnsCustom(...)` or a custom `DnsResolver`.
- **Feature Probes**: `LkRequest.featureSupported("quic-h3")` detects HTTP/3 support. There are no probe names for `synthetic-fp`, `masque`, `doh` or `telemetry`; a `false` result for those names does not establish which features were compiled in.
- **Resends and Fallback Are Opt-In**: A request whose pooled connection closes before it is answered fails instead of being sent again, and a failed HTTP/2 request does not fall back to HTTP/1.1; enable them with `retryOnConnectionClose(true)` and `fallbackH2ToH1(true)`. Session retry policies are separate. HTTP/2 forbids connection-specific headers such as `Connection`: the native engine sends them as given and logs a warning, and a strict server rejects such a request.
- **Pool Waiting**: A proxy-backed pool may wait indefinitely if no usable proxy remains. Use asynchronous acquisition with cancellation or a timeout when callers need bounded waits.
- **Blocking Thread Stack**: Synchronous native calls need about 360 KB of thread stack on macOS arm64. JVM defaults are sufficient; very small stacks such as `-Xss256k` can crash the process. Native asynchronous operations run on native runtime threads.
- **Platforms**: Bundled binaries cover macOS arm64, Linux x86_64 and Windows x86_64. Linux binaries target GLIBC 2.36 compatibility; other platforms require an external native library.
- **Certificate Trust**: Certificate verification uses the native engine's bundled Mozilla roots, with optional custom roots or the system store. Trust-anchor hints alone do not authenticate a server.

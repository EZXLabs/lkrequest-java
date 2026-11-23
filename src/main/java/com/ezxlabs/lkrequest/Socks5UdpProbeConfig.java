package com.ezxlabs.lkrequest;

import java.time.Duration;
import java.util.Objects;

/**
 * SOCKS5 UDP probe configuration.
 *
 * <p>{@link Socks5UdpProbeMode#ASSOCIATE_ONLY} only needs {@code mode} + {@code timeout};
 * {@link Socks5UdpProbeMode#DNS_ROUND_TRIP} additionally needs {@code dnsServerAddr}/{@code dnsServerHost}/{@code dnsQuery}.
 * The {@link #associateOnly} / {@link #dnsRoundTrip} factories are the more intuitive way to build one.
 */
public record Socks5UdpProbeConfig(Socks5UdpProbeMode mode, Duration timeout,
                                   String dnsServerAddr, String dnsServerHost, String dnsQuery) {

    public Socks5UdpProbeConfig {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(timeout, "timeout");
    }

    /** Probe using only the UDP ASSOCIATE handshake. */
    public static Socks5UdpProbeConfig associateOnly(Duration timeout) {
        return new Socks5UdpProbeConfig(Socks5UdpProbeMode.ASSOCIATE_ONLY, timeout, null, null, null);
    }

    /** DNS round-trip probe: query {@code dnsQuery} against {@code dnsServerAddr} (SNI/host is {@code dnsServerHost}) through the relay. */
    public static Socks5UdpProbeConfig dnsRoundTrip(Duration timeout, String dnsServerAddr,
                                                    String dnsServerHost, String dnsQuery) {
        return new Socks5UdpProbeConfig(Socks5UdpProbeMode.DNS_ROUND_TRIP, timeout,
                Objects.requireNonNull(dnsServerAddr, "dnsServerAddr"),
                Objects.requireNonNull(dnsServerHost, "dnsServerHost"),
                Objects.requireNonNull(dnsQuery, "dnsQuery"));
    }
}

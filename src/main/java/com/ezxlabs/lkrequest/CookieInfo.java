package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A cookie from a {@link Session}'s store together with its attributes, as returned by
 * {@link Session#getCookiesWithAttrs(String)} and {@link Session#getAllCookies()}.
 *
 * @param name     cookie name
 * @param value    cookie value
 * @param domain   the domain the cookie is scoped to; empty if it has none
 * @param hostOnly {@code true} when the {@code Set-Cookie} carried no {@code Domain} attribute, so the cookie matches
 *                 {@code domain} exactly; {@code false} when subdomains match too
 * @param path     the effective path: the {@code Path} attribute, or the default path derived from the request URL
 * @param secure   sent over HTTPS only
 * @param httpOnly hidden from client-side scripts
 * @param sameSite the {@code SameSite} attribute; empty if the cookie carries none
 * @param expires  when the cookie expires (second precision); empty for a session cookie
 */
public record CookieInfo(String name, String value, Optional<String> domain, boolean hostOnly, String path,
                         boolean secure, boolean httpOnly, Optional<SameSite> sameSite, Optional<Instant> expires) {

    /** The {@code SameSite} cookie attribute. */
    public enum SameSite {
        /** Sent only in a first-party context. */
        STRICT("Strict"),
        /** Also sent on top-level cross-site navigations. */
        LAX("Lax"),
        /** Sent in all contexts (requires {@code Secure} in browsers). */
        NONE("None");

        private final String wire;

        SameSite(String wire) {
            this.wire = wire;
        }

        /** The attribute value as written in {@code Set-Cookie}: {@code Strict}, {@code Lax} or {@code None}. */
        public String wire() {
            return wire;
        }

        /** Maps the spelling native uses; any other value means the library is newer than this binding. */
        static SameSite fromWire(String wire) {
            for (SameSite s : values()) {
                if (s.wire.equalsIgnoreCase(wire)) {
                    return s;
                }
            }
            throw Json.invalid("unknown SameSite value '" + wire + "'");
        }
    }

    /** Rejects {@code null} for every component, so absence is always spelled {@link Optional#empty()}. */
    public CookieInfo {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(sameSite, "sameSite");
        Objects.requireNonNull(expires, "expires");
    }

    /** {@code true} when the cookie has an expiry, so it outlives the session. */
    public boolean isPersistent() {
        return expires.isPresent();
    }

    /** Decodes the JSON array returned by the native cookie attribute readers. */
    static List<CookieInfo> listFromJson(String json) {
        JsonNode array = Json.parseArray(json);
        List<CookieInfo> cookies = new ArrayList<>(array.size());
        for (JsonNode entry : array) {
            cookies.add(new CookieInfo(
                    Json.text(entry, "name"),
                    Json.text(entry, "value"),
                    Json.optText(entry, "domain"),
                    Json.bool(entry, "host_only"),
                    Json.text(entry, "path"),
                    Json.bool(entry, "secure"),
                    Json.bool(entry, "http_only"),
                    Json.optText(entry, "same_site").map(SameSite::fromWire),
                    Json.optLong(entry, "expires_unix").map(Instant::ofEpochSecond)));
        }
        return List.copyOf(cookies);
    }
}

package com.ezxlabs.lkrequest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * <a href="https://example.com/">...</a> site fingerprint emulation verification
 *
 * <ul>
 *   <li>Tier 1 (core): {@code ja4 / ja3n_hash / akamai_hash} must be exactly equal — decides whether the test passes;</li>
 *   <li>Tier 2 (auxiliary): when Tier 1 fails (or {@code -Dlkrequest.fp.full=true}), prints diff localization;</li>
 *   <li>Tier 3 (ignored): random fields (random / session_id / ja3_hash / ja4_o / ja4_ro / key_share, etc.).</li>
 * </ul>
 *
 * <p>Automatically skipped when there is no baseline file or the network is disabled, so a regular {@code mvn test} is unaffected.
 */
class FingerprintCheckBrowserleaksTest {
    private static final String BASELINE_PROP = "lkrequest.fp.baseline";
    private static final String FULL_PROP = "lkrequest.fp.full";

    // Real fingerprint capture
    private static final String DEFAULT_BASELINE = "fixtures/browserleaks_chrome_mac_149.json";
    /** Target URL for the candidate live capture. */
    private static final String BROWSERLEAKS_URL = "https://example.com/";
    /** Directory where captured candidates are written to disk (for later review). */
    private static final String OUTPUT_DIR = "fixtures/browserleaks";

    /** Tier 1 core fields. */
    private static final String[] TIER1_KEYS = {"ja4", "ja3n_hash", "akamai_hash"};

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ──────────────── Main flow (mirrors the Rust main) ────────────────

    @Test
    void fingerprintMatchesBaseline() throws Exception {
        NativeSupport.assumeNetwork();
        Path baselinePath = Path.of(System.getProperty(BASELINE_PROP, DEFAULT_BASELINE));
        Assumptions.assumeTrue(Files.exists(baselinePath), () ->
                "baseline file does not exist, skipping (place a real browser-captured JSON at this path, or specify it with -D"
                        + BASELINE_PROP + "=<path>): " + baselinePath.toAbsolutePath());
        boolean full = Boolean.getBoolean(FULL_PROP);

        System.out.println("=".repeat(60));
        System.out.println("baseline  (baseline, local): " + baselinePath);
        System.out.println("candidate (under test, live capture): " + BROWSERLEAKS_URL);
        System.out.println("=".repeat(60));

        JsonNode baseline = MAPPER.readTree(Files.readAllBytes(baselinePath));
        JsonNode candidate = captureCandidate();

        System.out.println("\n[UA info]");
        System.out.println("  baseline  : " + strField(baseline, "user_agent"));
        System.out.println("  candidate : " + strField(candidate, "user_agent"));

        System.out.println("\n[Tier 1 core fingerprint] (all must be ✅)");
        List<Map.Entry<String, Boolean>> tier1 = compareTier1(baseline, candidate);
        boolean allPass = tier1.stream().allMatch(Map.Entry::getValue);

        // In full mode Tier 2 always runs regardless of the Tier 1 result; otherwise it runs only when Tier 1 fails
        if (allPass && !full) {
            System.out.println("\n🎉 All Tier 1 checks passed, emulation succeeded");
            return;
        }

        if (allPass) {
            System.out.println("\n🎉 All Tier 1 checks passed (--full mode continues to audit Tier 2)");
            System.out.println("\n[Tier 2 full-dimension audit]");
        } else {
            System.out.println("\n⚠️  Tier 1 has differences, entering Tier 2 localization...");
            System.out.println("\n[Tier 2 diff localization]");
        }
        compareTier2(baseline, candidate);

        if (allPass) {
            System.out.println("\n🎉 Tier 1 passed (Tier 2 results are for reference only and do not affect the verdict)");
            return;
        }

        List<String> failed = tier1.stream().filter(e -> !e.getValue())
                .map(Map.Entry::getKey).toList();
        fail("Verification failed, items not passed: " + failed);
    }

    // ──────────────── candidate capture (same approach as chrome_149) ────────────────

    private static JsonNode captureCandidate() throws Exception {
        try (Client client = Client.builder()
                .preset("chrome_149")
                .addDefaultHeader("sec-ch-ua", "\"Google Chrome\";v=\"149\", \"Chromium\";v=\"149\", \"Not)A;Brand\";v=\"24\"")
                .addDefaultHeader("sec-ch-ua-mobile", "?0")
                .addDefaultHeader("sec-ch-ua-platform", "\"macOS\"")
                .addDefaultHeader("upgrade-insecure-requests", "1")
                .addDefaultHeader("user-agent",
                        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36")
                .addDefaultHeader("accept",
                        "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7")
                .addDefaultHeader("sec-fetch-site", "none")
                .addDefaultHeader("sec-fetch-mode", "navigate")
                .addDefaultHeader("sec-fetch-user", "?1")
                .addDefaultHeader("sec-fetch-dest", "document")
                .addDefaultHeader("accept-encoding", "gzip, deflate, br, zstd")
                .addDefaultHeader("accept-language", "zh-CN,zh;q=0.9,en;q=0.8,zh-TW;q=0.7")
                .addDefaultHeader("priority", "u=0, i")
                .build();
             Session session = client.newSession();
             Response resp = session.get(BROWSERLEAKS_URL).send()) {
            assertEquals(200, resp.status());
            JsonNode body = MAPPER.readTree(resp.body());

            Path dir = Path.of(OUTPUT_DIR);
            Files.createDirectories(dir);
            Path output = dir.resolve(Instant.now().toEpochMilli() + ".json");
            Files.writeString(output, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(body));
            System.out.println("📄 candidate saved to: " + output);
            return body;
        }
    }

    // ──────────────── Common utilities ────────────────

    /** Extracts a string field; returns an empty string if absent. */
    private static String strField(JsonNode v, String key) {
        return v.path(key).asText("");
    }

    /** In browserleaks the name of a GREASE entry is always "GREASE"; also handles string-typed entries. */
    private static boolean isGrease(JsonNode item) {
        JsonNode name = item.get("name");
        if (name != null && name.isTextual()) {
            return name.asText().equalsIgnoreCase("GREASE");
        }
        if (item.isTextual()) {
            return item.asText().toUpperCase().contains("GREASE");
        }
        return false;
    }

    /** Extracts all names from list[{id,name}] (GREASE already filtered out). */
    private static List<String> namesOf(JsonNode items) {
        List<String> out = new ArrayList<>();
        if (items != null && items.isArray()) {
            for (JsonNode x : items) {
                if (!isGrease(x)) {
                    out.add(strField(x, "name"));
                }
            }
        }
        return out;
    }

    /** Formats a string list as {@code ['a', 'b', 'c']}. */
    private static String fmtList(List<String> items) {
        return items.stream().map(s -> "'" + s + "'").collect(Collectors.joining(", ", "[", "]"));
    }

    // ──────────────── TLS field extraction ────────────────

    private static JsonNode tlsExtensions(JsonNode data) {
        return data.path("tls").path("extensions");
    }

    private static List<String> getExtensionNames(JsonNode data) {
        return namesOf(tlsExtensions(data));
    }

    private static JsonNode getExtensionByName(JsonNode data, String name) {
        JsonNode exts = tlsExtensions(data);
        if (exts.isArray()) {
            for (JsonNode ext : exts) {
                if (name.equals(ext.path("name").asText(""))) {
                    return ext;
                }
            }
        }
        return null;
    }

    private static List<String> getCipherNames(JsonNode data) {
        return namesOf(data.path("tls").path("cipher_suites"));
    }

    private static List<String> extDataNames(JsonNode ext, String subKey) {
        if (ext == null) {
            return List.of();
        }
        return namesOf(ext.path("data").path(subKey));
    }

    // ──────────────── HTTP/2 field extraction ────────────────

    private static JsonNode getH2Frame(JsonNode data, String frameName) {
        JsonNode http2 = data.path("http2");
        if (http2.isArray()) {
            for (JsonNode f : http2) {
                if (frameName.equals(f.path("name").asText(""))) {
                    return f;
                }
            }
        }
        return null;
    }

    /** HTTP/2 SETTINGS frame parameters (order-sensitive, normalized to "NAME = VALUE"). */
    private static List<String> getH2Settings(JsonNode data) {
        JsonNode frame = getH2Frame(data, "SETTINGS");
        List<String> out = new ArrayList<>();
        if (frame == null) {
            return out;
        }
        JsonNode settings = frame.path("settings");
        if (settings.isArray()) {
            for (JsonNode s : settings) {
                out.add(strField(s, "name") + " = " + valueToString(s.get("value")));
            }
        }
        return out;
    }

    /** Renders a JSON value as a "bare" string (strings without quotes, others via their JSON representation). */
    private static String valueToString(JsonNode v) {
        if (v == null || v.isMissingNode() || v.isNull()) {
            return "";
        }
        return v.isTextual() ? v.asText() : v.toString();
    }

    private static Long getH2WindowUpdate(JsonNode data) {
        JsonNode frame = getH2Frame(data, "WINDOW_UPDATE");
        if (frame == null) {
            return null;
        }
        JsonNode inc = frame.get("window_size_increment");
        return (inc != null && inc.isNumber()) ? inc.asLong() : null;
    }

    /** Header object of the HEADERS frame (insertion order preserved by Jackson by default). */
    private static JsonNode getH2Headers(JsonNode data) {
        JsonNode frame = getH2Frame(data, "HEADERS");
        if (frame == null) {
            return null;
        }
        JsonNode headers = frame.path("headers");
        return headers.isObject() ? headers : null;
    }

    private static List<String> getPseudoOrder(JsonNode headers) {
        return headerKeys(headers, true);
    }

    private static List<String> getNormalHeaderOrder(JsonNode headers) {
        return headerKeys(headers, false);
    }

    /** Returns header keys in insertion order; {@code pseudo=true} takes pseudo-headers starting with ':', otherwise normal headers. */
    private static List<String> headerKeys(JsonNode headers, boolean pseudo) {
        List<String> out = new ArrayList<>();
        if (headers != null) {
            Iterator<String> it = headers.fieldNames();
            while (it.hasNext()) {
                String k = it.next();
                if (k.startsWith(":") == pseudo) {
                    out.add(k);
                }
            }
        }
        return out;
    }

    // ──────────────── Comparison logic ────────────────

    /** Tier 1 core field comparison; returns whether each field is equal (order preserved). */
    private static List<Map.Entry<String, Boolean>> compareTier1(JsonNode baseline, JsonNode candidate) {
        List<Map.Entry<String, Boolean>> result = new ArrayList<>();
        for (String key : TIER1_KEYS) {
            String bv = strField(baseline, key);
            String cv = strField(candidate, key);
            boolean ok = bv.equals(cv);
            System.out.printf("  %s %-12s baseline=%s%n", ok ? "✅" : "❌", key, bv);
            if (!ok) {
                System.out.printf("     %-12s candidate=%s%n", "", cv);
            }
            result.add(Map.entry(key, ok));
        }
        return result;
    }

    /** Prints the comparison result of two lists (order-sensitive). */
    private static void diffList(String label, List<String> bList, List<String> cList) {
        System.out.println("  [" + label + "]");
        if (bList.equals(cList)) {
            System.out.println("     ✅ Exact match (" + bList.size() + " items)");
        } else {
            System.out.println("     ❌ Mismatch");
            System.out.println("        baseline  : " + fmtList(bList));
            System.out.println("        candidate : " + fmtList(cList));
        }
    }

    /** Tier 2 auxiliary field comparison (localizes differences). */
    private static void compareTier2(JsonNode baseline, JsonNode candidate) {
        // 1. TLS extension set (order-independent, focuses on whether any extension is missing)
        List<String> bExts = getExtensionNames(baseline);
        List<String> cExts = getExtensionNames(candidate);
        TreeSet<String> bSet = new TreeSet<>(bExts);
        TreeSet<String> cSet = new TreeSet<>(cExts);
        List<String> onlyB = new ArrayList<>(bSet);
        onlyB.removeAll(cSet);
        List<String> onlyC = new ArrayList<>(cSet);
        onlyC.removeAll(bSet);
        System.out.println("  [TLS extension set]");
        if (onlyB.isEmpty() && onlyC.isEmpty()) {
            System.out.println("     ✅ Extension sets match (" + bExts.size() + " total)");
        } else {
            if (!onlyB.isEmpty()) {
                System.out.println("     ❌ baseline only: " + fmtList(onlyB));
            }
            if (!onlyC.isEmpty()) {
                System.out.println("     ❌ candidate only: " + fmtList(onlyC));
            }
        }

        // 2. TLS extension order (reference only, Chrome 110+ randomizes it)
        System.out.println("  [TLS extension order] (reference only, Chrome randomizes it)");
        System.out.println("     baseline  : " + String.join(" ", bExts));
        System.out.println("     candidate : " + String.join(" ", cExts));

        // 3. Cipher suite order (strong fingerprint, not randomized)
        diffList("Cipher suite order", getCipherNames(baseline), getCipherNames(candidate));

        // 4. Internal sub-order of key extensions (stable fingerprint)
        String[][] probes = {
                {"supported_versions", "versions"},
                {"supported_groups", "named_group_list"},
                {"signature_algorithms", "supported_signature_algorithms"},
        };
        for (String[] probe : probes) {
            List<String> bVal = extDataNames(getExtensionByName(baseline, probe[0]), probe[1]);
            List<String> cVal = extDataNames(getExtensionByName(candidate, probe[0]), probe[1]);
            diffList(probe[0] + " order", bVal, cVal);
        }

        // 5. HTTP/2 SETTINGS
        diffList("HTTP/2 SETTINGS", getH2Settings(baseline), getH2Settings(candidate));

        // 6. HTTP/2 WINDOW_UPDATE increment
        Long bInc = getH2WindowUpdate(baseline);
        Long cInc = getH2WindowUpdate(candidate);
        System.out.println("  [HTTP/2 WINDOW_UPDATE]");
        if (Objects.equals(bInc, cInc)) {
            System.out.println("     ✅ increment matches: " + bInc);
        } else {
            System.out.println("     ❌ baseline=" + bInc + ", candidate=" + cInc);
        }

        // 7. HTTP/2 pseudo-header order
        JsonNode bH = getH2Headers(baseline);
        JsonNode cH = getH2Headers(candidate);
        diffList("HTTP/2 pseudo-header order", getPseudoOrder(bH), getPseudoOrder(cH));

        // 8. HTTP/2 normal header order (only header names, not values)
        diffList("HTTP/2 normal header order", getNormalHeaderOrder(bH), getNormalHeaderOrder(cH));
    }
}

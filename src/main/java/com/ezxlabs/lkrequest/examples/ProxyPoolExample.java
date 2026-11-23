package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.LkException;
import com.ezxlabs.lkrequest.ProxyGuard;
import com.ezxlabs.lkrequest.ProxyPool;
import com.ezxlabs.lkrequest.ProxyPoolBuilder;
import com.ezxlabs.lkrequest.Response;
import com.ezxlabs.lkrequest.RotationStrategy;
import com.ezxlabs.lkrequest.Session;

import java.time.Duration;
import java.util.List;

/**
 * Proxy pool example: demonstrates the rotation flow of "build pool -> acquire a lease for a proxy -> mark bad and swap on failure".
 *
 * <p>Core objects:
 * <ul>
 *   <li>{@link ProxyPoolBuilder} —— configure the proxy list, rotation strategy, and circuit-breaker parameters, then build.</li>
 *   <li>{@link ProxyPool#acquire()} —— hand out a {@link ProxyGuard lease} (must be closed to return it after use).</li>
 *   <li>{@link ProxyGuard#url()} —— get the lease's proxy URL and pass it to {@code Request.proxy(url)}.</li>
 *   <li>{@link ProxyPool#acquireFresh(ProxyGuard)} —— mark the current proxy bad and swap in a new lease.</li>
 * </ul>
 *
 * <p>The request hits httpbin.org/ip to echo the egress IP. Before running, replace the placeholder proxies with your real ones; for how to run, see {@link RequestGetExample}.
 */
public final class ProxyPoolExample {

    /** Placeholder proxy list; replace with your real proxies. */
    private static final List<String> PROXIES = List.of(
            "http://127.0.0.1:7897",
            "http://127.0.0.1:7897",
            "http://127.0.0.1:10808");
    /** Endpoint that echoes the egress IP. */
    private static final String IP_ECHO = "https://httpbin.org/ip";

    private ProxyPoolExample() {
    }

    /** Entry point: build the proxy pool and fire several rounds of requests, borrowing one proxy from the pool per round. */
    public static void main(String[] args) {
        try (Client client = Client.create("chrome_149");
             // Build the proxy pool: round-robin rotation + bad-proxy circuit breaker (2 failures within a 30s window triggers a 60s cooldown; evicted after at most 3 cooldown rounds)
             ProxyPool pool = new ProxyPoolBuilder()
                     .addProxies(PROXIES)
                     .rotation(RotationStrategy.ROUND_ROBIN)
                     .badProxyConfig(2, Duration.ofSeconds(30), Duration.ofSeconds(60), 3)
                     .build();
             Session session = client.newSession()) {
            System.out.println("Proxy pool ready, max concurrency: " + pool.maxConcurrent());
            for (int round = 1; round <= PROXIES.size(); round++) {
                runOnce(pool, session, round);
            }
        }
    }

    /** Borrow a proxy and send one request; on failure, mark it bad, swap in a new proxy, and retry once. */
    private static void runOnce(ProxyPool pool, Session session, int round) {
        ProxyGuard guard;
        try {
            guard = pool.acquire(); // Throws LkException when the pool has no available proxy (e.g. all in cooldown)
        } catch (LkException e) {
            System.out.println("[Round " + round + "] Failed to borrow proxy: [" + e.errorCode() + "] " + e.getMessage());
            return;
        }
        try {
            System.out.println("[Round " + round + "] Borrowed proxy: " + guard.url());
            if (trySend(session, guard.url())) {
                return; // Success; guard.close() returns the proxy
            }
            // Failure: mark the current proxy bad and swap in a new one to retry (acquireFresh does not consume guard, which is still closed by the finally below)
            retryWithFresh(pool, session, guard);
        } finally {
            guard.close();
        }
    }

    /** Mark {@code badGuard}'s proxy bad, borrow a fresh proxy, and retry once. */
    private static void retryWithFresh(ProxyPool pool, Session session, ProxyGuard badGuard) {
        ProxyGuard fresh;
        try {
            fresh = pool.acquireFresh(badGuard);
        } catch (LkException e) {
            System.out.println("  → No proxy available to swap in: [" + e.errorCode() + "] " + e.getMessage());
            return;
        }
        try {
            System.out.println("  → Swapped to proxy: " + fresh.url());
            trySend(session, fresh.url());
        } finally {
            fresh.close();
        }
    }

    /** Send a request through the given proxy; on success, print the egress IP and return true, on failure, print the error and return false. */
    private static boolean trySend(Session session, String proxy) {
        try (Response resp = session.get(IP_ECHO).proxy(proxy).send()) {
            System.out.println("  Success status:" + resp.status() + " egressIP:" + resp.text().strip());
            return true;
        } catch (LkException e) {
            System.out.println("  Failure [" + e.errorCode() + "] " + e.getMessage());
            return false;
        }
    }
}

package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.Response;
import com.ezxlabs.lkrequest.Session;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Async request example: demonstrates the concurrent launch and cancellation propagation of {@code sendAsync()}.
 *
 * <ul>
 *   <li><b>Concurrent requests</b>: multiple {@code sendAsync()} calls return futures immediately without blocking
 *       each other, then join via {@link CompletableFuture#allOf}, so the total time is close to the slowest one
 *       rather than the sum.</li>
 *   <li><b>Cancellation</b>: calling {@code cancel(true)} on a returned future propagates down to native and truly
 *       aborts the in-flight request.</li>
 * </ul>
 *
 * <p>Under the hood, each async operation has one virtual thread blocked on {@code lk_op_wait} awaiting completion.
 * See {@link RequestGetExample} for how to run this.
 */
public final class AsyncRequestExample {

    /** Target URLs for a batch of concurrent requests. */
    private static final List<String> URLS = List.of(
            "https://example.com/",
            "https://httpbin.org/get",
            "https://httpbin.org/uuid",
            "https://httpbin.org/user-agent");

    private AsyncRequestExample() {
    }

    /** Program entry point: run concurrent requests first, then demonstrate cancellation. */
    public static void main(String[] args) {
        try (Client client = Client.create("chrome_149");
             Session session = client.newSession()) {
            concurrentRequests(session);
            cancellationDemo(session);
        }
    }

    /** Launch multiple async requests concurrently and summarize once all complete. */
    private static void concurrentRequests(Session session) {
        System.out.println("== Concurrent async requests ==");
        long startNanos = System.nanoTime();

        // One independent Request per URL; sendAsync returns a future immediately (non-blocking); handle deals with both success and failure
        List<CompletableFuture<String>> futures = URLS.stream()
                .map(url -> session.get(url).sendAsync()
                        .handle((resp, ex) -> summarize(url, resp, ex)))
                .toList();

        // Wait for all futures to complete (not one-by-one serial waiting)
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

        futures.forEach(f -> System.out.println("  " + f.join()));
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        System.out.println("  All completed in " + elapsedMs + "ms (concurrent, not the sum of each request's time)");
    }

    /** Take the response summary and close the response (to avoid handle leaks); the failure branch prints the root cause. */
    private static String summarize(String url, Response resp, Throwable ex) {
        if (ex != null) {
            return url + " → failed: " + rootMessage(ex);
        }
        try (resp) {
            return url + " → " + resp.status() + " (" + resp.body().length + " bytes)";
        }
    }

    /** Demonstrate cancellation: launch a request that would delay 5s, then cancel it immediately; the cancellation propagates to native and aborts the request. */
    private static void cancellationDemo(Session session) {
        System.out.println("== Cancel async request ==");
        CompletableFuture<Response> future = session.get("https://httpbin.org/delay/5").sendAsync();
        boolean cancelled = future.cancel(true);
        System.out.println("  cancel(true) returned: " + cancelled);
        try {
            future.join();
        } catch (CancellationException e) {
            System.out.println("  future threw CancellationException —— the native in-flight request has been aborted");
        }
    }

    /** Unwrap the {@link CompletionException} wrapper and take the innermost error message. */
    private static String rootMessage(Throwable ex) {
        Throwable cause = (ex instanceof CompletionException && ex.getCause() != null) ? ex.getCause() : ex;
        return cause.getMessage();
    }
}

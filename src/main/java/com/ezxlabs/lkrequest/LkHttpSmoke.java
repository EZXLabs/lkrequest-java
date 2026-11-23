package com.ezxlabs.lkrequest;

/**
 * M1 end-to-end smoke test: exercises synchronous GET / POST via the high-level API and demonstrates error marshalling into {@link LkException}.
 */
public final class LkHttpSmoke {

    public static void main(String[] args) {
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            doGet(session, args.length > 0 ? args[0] : "https://example.com/");
            doPostJson(session, "https://httpbin.org/post");
        }
    }

    /** Synchronous GET; prints the status, protocol version, a few headers, and the response body length. */
    private static void doGet(Session session, String url) {
        System.out.println("== GET " + url + " ==");
        try (Response resp = session.get(url).header("accept", "*/*").send()) {
            String text = resp.text();
            System.out.println("status      = " + resp.status());
            System.out.println("version     = " + resp.version() + " / negotiated " + resp.negotiatedVersion());
            System.out.println("final url   = " + resp.url());
            System.out.println("content-len = " + resp.contentLength());
            System.out.println("server hdr  = " + resp.firstHeader("server").orElse("(none)"));
            System.out.println("body bytes  = " + resp.body().length);
            System.out.println("body head   = " + head(text, 120));
        } catch (LkException e) {
            printError(e);
        }
    }

    /** Synchronous POST with JSON; prints the status and an echo snippet. */
    private static void doPostJson(Session session, String url) {
        System.out.println("\n== POST " + url + " ==");
        try (Response resp = session.post(url).json("{\"hello\":\"zero\"}").send()) {
            System.out.println("status      = " + resp.status());
            System.out.println("body head   = " + head(resp.text(), 200));
        } catch (LkException e) {
            printError(e);
        }
    }

    private static void printError(LkException e) {
        System.out.println("LkException : code=" + e.errorCode()
                + " phase=" + e.phase()
                + " retryable=" + e.isRetryable()
                + " httpStatus=" + e.httpStatus().map(String::valueOf).orElse("-"));
        System.out.println("  message   = " + e.getMessage());
    }

    private static String head(String s, int max) {
        String oneLine = s.replace('\n', ' ').replace('\r', ' ');
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "...";
    }
}

/**
 * Java bindings for lkrequest, an HTTP client with byte-level TLS, HTTP/2 and HTTP/3 fingerprint control, built on
 * the Foreign Function and Memory API.
 */
module com.ezxlabs.lkrequest {
    // Reads the JSON that native returns; no Jackson type appears in the API, so any Jackson 2.x the application
    // resolves will do
    requires com.fasterxml.jackson.databind;
    // Only the examples log through java.util.logging, and they are left out of the jar
    requires static java.logging;

    exports com.ezxlabs.lkrequest;
    // The public handle types inherit close() and isClosed() from NativeHandle; exporting its package keeps those
    // methods reachable through reflection, as on the class path. The generated ffi package stays encapsulated.
    exports com.ezxlabs.lkrequest.internal;
}

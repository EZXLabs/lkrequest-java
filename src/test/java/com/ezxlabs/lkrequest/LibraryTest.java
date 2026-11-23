package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Native tests for the library-level entry points: ABI version and version string. */
class LibraryTest {

    @BeforeEach
    void requireNative() {
        NativeSupport.assumeNativeLoaded();
    }

    /** abiVersion() must equal the ABI version the binding expects (init already verified consistency). */
    @Test
    void abiVersionMatches() {
        assertEquals(LkRequest.EXPECTED_ABI_VERSION, LkRequest.abiVersion());
    }

    /** The version string is not blank. */
    @Test
    void libraryVersionNotBlank() {
        assertFalse(LkRequest.libraryVersion().isBlank());
    }
}

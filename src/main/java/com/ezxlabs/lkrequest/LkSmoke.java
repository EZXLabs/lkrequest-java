package com.ezxlabs.lkrequest;

/**
 * M0 smoke test: load the native library and make a real FFI call to prove the JVM-to-native path works end to end.
 */
public final class LkSmoke {

    public static void main(String[] args) {
        LkRequest.init();
        System.out.println("lk_abi_version     = " + LkRequest.abiVersion());
        System.out.println("lk_library_version = " + LkRequest.libraryVersion());
        System.out.println("smoke OK");
    }
}

package com.ezxlabs.lkrequest.internal;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;

/**
 * Native dynamic library loader.
 *
 * <p>The jextract-generated {@code LkFfi} resolves symbols via
 * {@link java.lang.foreign.SymbolLookup#loaderLookup()}, so liblkrequest_ffi must be loaded into
 * the current class loader before calling any FFI function. This class locates and loads that
 * library, guaranteeing it is loaded only once per process.
 *
 * <p>Loading follows a three-level fallback by priority:
 * <ol>
 *   <li>the absolute path given by {@code -Dlkrequest.library.path} (development-time override);</li>
 *   <li>extracting the classpath resource {@code /native/<os>-<arch>/<libname>} to disk and loading it (bundled in the released jar);</li>
 *   <li>the system library on {@code java.library.path} (last-resort fallback).</li>
 * </ol>
 */
public final class NativeLoader {

    /** Library base name; {@link System#mapLibraryName} completes it per platform to liblkrequest_ffi.dylib/.so or lkrequest_ffi.dll. */
    private static final String LIB_BASE_NAME = "lkrequest_ffi";

    /** System property that explicitly specifies the library file's absolute path; during development it can point to the dylib under the target directory. */
    private static final String PATH_PROPERTY = "lkrequest.library.path";

    /** Root directory of native resources inside the jar; subdirectories separate platforms by {@code <os>-<arch>} classifier. */
    private static final String RESOURCE_ROOT = "/native";

    /** Permissions of the cache directory on POSIX systems: only the owner may list, create or replace files in it. */
    private static final Set<PosixFilePermission> OWNER_ONLY = EnumSet.of(
            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE);

    private static boolean loaded = false;

    private NativeLoader() {
    }

    /**
     * Ensures the native library is loaded; idempotent.
     *
     * @throws UnsatisfiedLinkError thrown when all three fallback levels fail, with troubleshooting hints attached
     */
    public static synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        // 1) Development-time explicit override: load the given path directly; on failure throw as-is (no silent fallback, for easier diagnosis)
        String override = System.getProperty(PATH_PROPERTY);
        if (override != null && !override.isBlank()) {
            System.load(override);
            loaded = true;
            return;
        }
        // 2) Extract the bundled binary from the classpath; 3) on failure fall back to the system library path
        try {
            loadFromClasspath();
        } catch (UnsatisfiedLinkError bundled) {
            try {
                System.loadLibrary(LIB_BASE_NAME);
            } catch (UnsatisfiedLinkError system) {
                throw failure(bundled.getMessage(), system.getMessage());
            }
        }
        loaded = true;
    }

    /** Locates the in-jar binary for the current platform, extracts it to the disk cache, then loads it via {@link System#load}. */
    private static void loadFromClasspath() {
        String classifier = detectClassifier();
        String libName = System.mapLibraryName(LIB_BASE_NAME);
        String resource = RESOURCE_ROOT + "/" + classifier + "/" + libName;

        byte[] bytes = readResource(resource);
        Path target = extractToCache(Path.of(System.getProperty("java.io.tmpdir")), bytes, libName);
        System.load(target.toString());
    }

    /** Reads all bytes of a classpath resource; throws {@link UnsatisfiedLinkError} if the resource is absent (i.e. that platform was not packaged). */
    private static byte[] readResource(String resource) {
        try (InputStream in = NativeLoader.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new UnsatisfiedLinkError("native resource not found in jar: " + resource);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UnsatisfiedLinkError("failed to read native resource " + resource + ": " + e.getMessage());
        }
    }

    /**
     * Writes the binary to a cache directory under {@code tmpRoot} named by content hash and returns the file to load;
     * a copy already there is reused (avoiding repeated extraction on every startup).
     *
     * <p>{@code tmpRoot} may be shared with other users ({@code /tmp} on Linux), who could plant a library under the
     * predictable cache name. The cache directory is therefore owner-only, a cached copy is reused only if it belongs to
     * the current user and matches byte for byte, and if someone else controls the cache name the library goes to a
     * fresh private directory instead.
     *
     * <p>Persists via "write temp file + atomic rename", so multiple processes extracting the same content concurrently
     * do not corrupt each other.
     */
    static Path extractToCache(Path tmpRoot, byte[] bytes, String libName) {
        Path dir = tmpRoot.resolve("lkrequest-native-" + sha256(bytes).substring(0, 16));
        try {
            boolean posix = tmpRoot.getFileSystem().supportedFileAttributeViews().contains("posix");
            UserPrincipal user = posix ? currentUser(tmpRoot) : null;
            boolean shared = !claimPrivateDirectory(dir, posix, user);
            if (shared) {
                // The predictable name is not ours: use a directory nobody can know in advance (owner-only on POSIX)
                dir = Files.createTempDirectory(tmpRoot, "lkrequest-native-");
            }
            Path target = dir.resolve(libName);
            if (shared) {
                // Registered in this order so that the file is deleted before its directory
                dir.toFile().deleteOnExit();
                target.toFile().deleteOnExit();
            } else if (isOwnCopy(target, bytes, user)) {
                return target; // cache hit
            }
            // A unique temp file in the same directory; once written, atomically move it to the target name, avoiding concurrent writes of a half-finished file
            Path tmp = Files.createTempFile(dir, libName + ".", ".tmp");
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } catch (IOException e) {
            throw new UnsatisfiedLinkError("failed to extract native library to " + dir + ": " + e.getMessage());
        }
    }

    /**
     * Creates {@code dir} owner-only if it is absent and returns whether it is safe to use: a real directory (not a
     * link) that, on POSIX, belongs to {@code user}. Write access for others on a directory the user owns, such as one
     * an older version created under a permissive umask, is removed.
     */
    private static boolean claimPrivateDirectory(Path dir, boolean posix, UserPrincipal user) throws IOException {
        try {
            if (posix) {
                Files.createDirectory(dir, PosixFilePermissions.asFileAttribute(OWNER_ONLY));
            } else {
                Files.createDirectory(dir);
            }
        } catch (FileAlreadyExistsException existing) {
            // Left by an earlier run or planted by someone else: checked below
        }
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        if (!posix) {
            return true; // java.io.tmpdir is per user on Windows
        }
        if (user == null || !user.equals(Files.getOwner(dir, LinkOption.NOFOLLOW_LINKS))) {
            return false;
        }
        Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(dir, LinkOption.NOFOLLOW_LINKS);
        if (permissions.contains(PosixFilePermission.GROUP_WRITE) || permissions.contains(PosixFilePermission.OTHERS_WRITE)) {
            Files.setPosixFilePermissions(dir, OWNER_ONLY);
        }
        return true;
    }

    /** Whether {@code target} is a regular file holding exactly {@code bytes} and, on POSIX, owned by {@code user}. */
    private static boolean isOwnCopy(Path target, byte[] bytes, UserPrincipal user) throws IOException {
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || Files.size(target) != bytes.length) {
            return false;
        }
        // A file someone else owns could be rewritten after this check, however its content looks now
        if (user != null && !user.equals(Files.getOwner(target, LinkOption.NOFOLLOW_LINKS))) {
            return false;
        }
        return Arrays.equals(Files.readAllBytes(target), bytes);
    }

    /** The user running this JVM, or {@code null} if the name in {@code user.name} cannot be resolved. */
    private static UserPrincipal currentUser(Path anyPath) {
        try {
            return anyPath.getFileSystem().getUserPrincipalLookupService()
                    .lookupPrincipalByName(System.getProperty("user.name"));
        } catch (IOException unknownUser) {
            return null;
        }
    }

    /** Normalizes {@code os.name}/{@code os.arch} into a classifier, e.g. {@code osx-aarch_64}. */
    private static String detectClassifier() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);

        String osTag;
        if (os.contains("mac") || os.contains("darwin")) {
            osTag = "osx";
        } else if (os.contains("win")) {
            osTag = "windows";
        } else if (os.contains("linux")) {
            osTag = "linux";
        } else {
            throw new UnsatisfiedLinkError("unsupported operating system: " + os);
        }

        String archTag = switch (arch) {
            case "aarch64", "arm64" -> "aarch_64";
            case "x86_64", "amd64" -> "x86_64";
            default -> throw new UnsatisfiedLinkError("unsupported CPU architecture: " + arch);
        };
        return osTag + "-" + archTag;
    }

    /** Computes the SHA-256 hex string of the byte content, used as the cache directory name. */
    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM lacks a SHA-256 implementation", e);
        }
    }

    /** Combines the two failure reasons (bundled extraction and system library) into an actionable troubleshooting hint. */
    private static UnsatisfiedLinkError failure(String bundledReason, String systemReason) {
        return new UnsatisfiedLinkError(
                "unable to load native library " + System.mapLibraryName(LIB_BASE_NAME)
                        + ". Bundled jar load failed: " + bundledReason
                        + "; system library fallback failed: " + systemReason
                        + ". You can specify it explicitly via -D" + PATH_PROPERTY + "=<absolute path to library file>, "
                        + "or add its directory to java.library.path.");
    }
}

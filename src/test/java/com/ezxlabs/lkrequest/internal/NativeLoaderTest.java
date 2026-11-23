package com.ezxlabs.lkrequest.internal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link NativeLoader#extractToCache}: the bundled library is extracted under a temporary directory that other users
 * may share, so a copy is reused only from a directory and a file the current user controls (pure logic).
 */
class NativeLoaderTest {

    private static final String LIB_NAME = "liblkrequest_ffi.so";
    private static final byte[] LIBRARY = "the bundled library".getBytes(StandardCharsets.UTF_8);

    /** A second extraction reuses the first copy unchanged, kept in an owner-only directory. */
    @Test
    void reusesOwnCopy(@TempDir Path root) throws IOException {
        Path first = NativeLoader.extractToCache(root, LIBRARY, LIB_NAME);
        Object firstFile = fileKey(first);
        Path second = NativeLoader.extractToCache(root, LIBRARY, LIB_NAME);

        assertEquals(first, second);
        assertEquals(cacheDir(root), first.getParent());
        assertArrayEquals(LIBRARY, Files.readAllBytes(second));
        assertEquals(firstFile, fileKey(second), "the cached copy is reused, not rewritten");
        if (isPosix(root)) {
            assertEquals("rwx------", permissions(first.getParent()));
        }
    }

    /** A copy of the right size but different content, as a planted library would be, is replaced rather than loaded. */
    @Test
    void replacesCopyWithOtherContent(@TempDir Path root) throws IOException {
        Path cached = NativeLoader.extractToCache(root, LIBRARY, LIB_NAME);
        byte[] planted = Arrays.copyOf(LIBRARY, LIBRARY.length);
        planted[0] ^= 1;
        Files.write(cached, planted);

        Path loaded = NativeLoader.extractToCache(root, LIBRARY, LIB_NAME);
        assertArrayEquals(LIBRARY, Files.readAllBytes(loaded));
    }

    /** A cache name taken by a link is not followed: the library goes to a fresh owner-only directory instead. */
    @Test
    void avoidsLinkedCacheDirectory(@TempDir Path root) throws IOException {
        assumeTrue(isPosix(root), "POSIX permissions and symbolic links");
        Path elsewhere = Files.createDirectory(root.resolve("elsewhere"));
        Files.createSymbolicLink(cacheDir(root), elsewhere);

        Path loaded = NativeLoader.extractToCache(root, LIBRARY, LIB_NAME);
        assertNotEquals(cacheDir(root), loaded.getParent());
        assertEquals(root, loaded.getParent().getParent());
        assertEquals("rwx------", permissions(loaded.getParent()));
        assertArrayEquals(LIBRARY, Files.readAllBytes(loaded));
        assertEquals(List.of(), list(elsewhere), "nothing is written through the link");
    }

    /** A cache directory the user owns but others may write to is restricted to the owner before it is used. */
    @Test
    void restrictsWritableCacheDirectory(@TempDir Path root) throws IOException {
        assumeTrue(isPosix(root), "POSIX permissions");
        Files.createDirectory(cacheDir(root));
        Files.setPosixFilePermissions(cacheDir(root), PosixFilePermissions.fromString("rwxrwxrwx"));

        Path loaded = NativeLoader.extractToCache(root, LIBRARY, LIB_NAME);
        assertEquals(cacheDir(root), loaded.getParent());
        assertEquals("rwx------", permissions(cacheDir(root)));
        assertArrayEquals(LIBRARY, Files.readAllBytes(loaded));
    }

    /** The predictable cache directory for {@link #LIBRARY}, named like {@code NativeLoader} names it. */
    private static Path cacheDir(Path root) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(LIBRARY);
            return root.resolve("lkrequest-native-" + HexFormat.of().formatHex(digest).substring(0, 16));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Whether the file system under {@code root} has POSIX permissions. */
    private static boolean isPosix(Path root) {
        return root.getFileSystem().supportedFileAttributeViews().contains("posix");
    }

    /** The POSIX permissions of {@code path}, such as {@code rwx------}. */
    private static String permissions(Path path) throws IOException {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS));
    }

    /** The identity of the file behind {@code path} (device and inode on POSIX), which a rewrite changes. */
    private static Object fileKey(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class).fileKey();
    }

    /** The entries of {@code dir}. */
    private static List<Path> list(Path dir) throws IOException {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.toList();
        }
    }
}

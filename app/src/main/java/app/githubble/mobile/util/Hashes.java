package app.githubble.mobile.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** One SHA-256 implementation for the whole app: lowercase hex, 64 characters. */
public final class Hashes {
    private Hashes() {}

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = HEX[(bytes[i] >> 4) & 15];
            out[i * 2 + 1] = HEX[bytes[i] & 15];
        }
        return new String(out);
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    public static String sha256(byte[] data) { return hex(digest().digest(data)); }

    /** UTF-8 bytes of the text; {@code null} is hashed like the empty string. */
    public static String sha256(String text) { return sha256((text == null ? "" : text).getBytes(StandardCharsets.UTF_8)); }

    public static String sha256(File file) throws java.io.IOException {
        MessageDigest d = digest();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) d.update(buffer, 0, n);
        }
        return hex(d.digest());
    }
}

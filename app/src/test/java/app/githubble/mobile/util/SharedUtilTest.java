package app.githubble.mobile.util;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SharedUtilTest {
    @Test public void sha256MatchesKnownVectors() throws Exception {
        String empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
        assertEquals(empty, Hashes.sha256(""));
        assertEquals(empty, Hashes.sha256((String) null));
        assertEquals(empty, Hashes.sha256(new byte[0]));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Hashes.sha256("abc"));
        assertEquals(Hashes.sha256("abc"), Hashes.sha256("abc".getBytes(StandardCharsets.UTF_8)));
        File file = File.createTempFile("hash", ".bin");
        try {
            Files.write(file.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
            assertEquals(Hashes.sha256("abc"), Hashes.sha256(file));
        } finally { file.delete(); }
    }

    @Test public void streamsAreReadWhole() throws Exception {
        byte[] big = new byte[20000];
        for (int i = 0; i < big.length; i++) big[i] = (byte) (i * 31);
        assertArrayEquals(big, Streams.readBytes(new ByteArrayInputStream(big)));
        assertEquals("", Streams.readString(new ByteArrayInputStream(new byte[0])));
        assertEquals("привет", Streams.readString(new ByteArrayInputStream("привет".getBytes(StandardCharsets.UTF_8))));
    }
}

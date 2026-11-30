package app.githubble.mobile.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Reading a whole stream. Does not close it and has no size limit: callers that need a cap keep their own. */
public final class Streams {
    private Streams() {}

    public static byte[] readBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        return out.toByteArray();
    }

    public static String readString(InputStream in) throws IOException { return new String(readBytes(in), StandardCharsets.UTF_8); }
}

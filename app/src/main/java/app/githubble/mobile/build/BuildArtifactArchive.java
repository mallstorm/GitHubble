package app.githubble.mobile.build;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.*;

/** Disk layout and bounded ZIP extraction. No entry may escape the staging directory. */
public final class BuildArtifactArchive {
    public static final long MAX_DOWNLOAD = 512L * 1024 * 1024;
    private static final long MAX_ENTRY = 200L * 1024 * 1024;
    private static final long MAX_EXPANDED = 768L * 1024 * 1024;
    private static final int MAX_ENTRIES = 512;
    private BuildArtifactArchive() {}

    public static String safePart(String value) {
        String s = value == null ? "" : value.replaceAll("[^A-Za-z0-9._-]", "_");
        if (s.length() > 90) s = s.substring(0, 90);
        return s.isEmpty() || ".".equals(s) || "..".equals(s) ? "artifact" : s;
    }

    /** Stable build folder, while preserving all attempts and identically-named artifacts. */
    public static String folder(String repo, long run, long artifact, long requestedAt) {
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss-SSS", Locale.ROOT);
        String[] parts = repo.split("/", -1);
        return "GitHubble/" + safePart(parts[0]) + "/" + safePart(parts.length > 1 ? parts[1] : "") + "/"
                + date.format(new Date(requestedAt)) + "_run-" + (run > 0 ? run : "unknown") + "_artifact-" + artifact;
    }

    public static List<String> unpack(InputStream archive, File root) throws IOException {
        List<String> results = new ArrayList<>();
        Set<String> names = new HashSet<>();
        long expanded = 0;
        int entries = 0;
        byte[] buffer = new byte[64 * 1024];
        String rootPath = root.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(archive))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                if (++entries > MAX_ENTRIES) throw new IOException("Слишком много файлов в архиве");
                String raw = entry.getName();
                if (raw.startsWith("/") || raw.contains("\\") || raw.contains(":"))
                    throw new IOException("Небезопасный путь в архиве");
                String path = entry.isDirectory() && raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
                String[] parts = path.split("/", -1);
                if (parts.length > 12) throw new IOException("Слишком глубокий путь в архиве");
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i].isEmpty() || ".".equals(parts[i]) || "..".equals(parts[i]))
                        throw new IOException("Небезопасный путь в архиве");
                    parts[i] = safePart(parts[i]);
                }
                String relative = String.join("/", parts);
                File target = new File(root, relative);
                if (!target.getCanonicalPath().startsWith(rootPath)
                        || !names.add(relative.toLowerCase(Locale.ROOT)))
                    throw new IOException("Повторяющийся или небезопасный путь в архиве");
                if (entry.isDirectory()) {
                    if (zip.read() != -1) throw new IOException("Некорректная директория в архиве");
                    continue;
                }
                if (entry.getSize() > MAX_ENTRY) throw new IOException("Файл в архиве слишком большой");
                File parent = target.getParentFile();
                if ((!parent.isDirectory() && !parent.mkdirs()) || !target.createNewFile())
                    throw new IOException("Не удалось создать файл сборки");
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
                    long size = 0;
                    for (int n; (n = zip.read(buffer)) != -1; ) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                        size += n;
                        expanded += n;
                        if (size > MAX_ENTRY || expanded > MAX_EXPANDED)
                            throw new IOException("Архив превышает лимит распаковки");
                        out.write(buffer, 0, n);
                    }
                }
                results.add(relative);
            }
        }
        if (results.isEmpty()) throw new IOException("Архив пуст или повреждён");
        return results;
    }
}

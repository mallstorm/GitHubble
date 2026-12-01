package app.githubble.mobile.repository;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reads a text file of secrets, one {@code NAME=VALUE} per line. Blank lines and lines starting with '#' are ignored.
 * Error messages carry line numbers and checked names only: a malformed line may be a secret itself.
 */
public final class SecretsImport {
    private SecretsImport() {}

    public static final int MAX_FILE_BYTES = 256 * 1024;
    /** GitHub keeps at most 100 secrets per repository. */
    public static final int MAX_ENTRIES = 100;

    public static final class Entry {
        public final String name, value;
        Entry(String name, String value) { this.name = name; this.value = value; }
        @Override public String toString() { return name; }
    }

    public static List<Entry> parse(byte[] file) {
        if (file.length > MAX_FILE_BYTES) throw new IllegalArgumentException("Файл больше 256 КБ — это не похоже на список секретов");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(file)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Нужен текстовый файл в кодировке UTF-8");
        }
        if (text.startsWith(String.valueOf((char) 0xFEFF))) text = text.substring(1);
        List<Entry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String[] lines = text.split("\r\n|\r|\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String at = "Строка " + (i + 1) + ": ";
            if (line.startsWith("export ")) line = line.substring(7).trim();
            int eq = line.indexOf('=');
            if (eq <= 0) throw new IllegalArgumentException(at + "ожидается ИМЯ=ЗНАЧЕНИЕ");
            String name, value = line.substring(eq + 1).trim();
            try { name = RepoSecrets.checkName(line.substring(0, eq)); }
            catch (IllegalArgumentException e) { throw new IllegalArgumentException(at + e.getMessage()); }
            char first = value.isEmpty() ? 0 : value.charAt(0);
            if (first == '"' || first == '\'') {
                if (value.length() < 2 || value.charAt(value.length() - 1) != first)
                    throw new IllegalArgumentException(at + "кавычка не закрыта (значение пишется в одну строку)");
                value = value.substring(1, value.length() - 1);
            }
            try { RepoSecrets.checkValue(value); }
            catch (IllegalArgumentException e) { throw new IllegalArgumentException(at + e.getMessage()); }
            // GitHub treats secret names as case-insensitive.
            if (!seen.add(name.toUpperCase(Locale.ROOT))) throw new IllegalArgumentException(at + "имя " + name + " повторяется");
            out.add(new Entry(name, value));
            if (out.size() > MAX_ENTRIES) throw new IllegalArgumentException("Больше " + MAX_ENTRIES + " секретов в одном файле");
        }
        if (out.isEmpty()) throw new IllegalArgumentException("В файле нет строк вида ИМЯ=ЗНАЧЕНИЕ");
        return out;
    }
}

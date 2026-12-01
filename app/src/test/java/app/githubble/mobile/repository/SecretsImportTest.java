package app.githubble.mobile.repository;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SecretsImportTest {
    private static List<SecretsImport.Entry> parse(String text) { return SecretsImport.parse(text.getBytes(StandardCharsets.UTF_8)); }

    private static String refusal(String text) {
        try { parse(text); throw new AssertionError("accepted"); }
        catch (IllegalArgumentException e) { return e.getMessage(); }
    }

    @Test public void readsNamesAndValues() {
        List<SecretsImport.Entry> list = parse((char) 0xFEFF + "# comment\r\n\r\nPASSWORD=abc \r\nexport KEY_B64 = TUlJ+/8= \nQUOTED=\"  spaced # kept \"\nSINGLE='a=b'");
        assertEquals(4, list.size());
        assertEquals("PASSWORD", list.get(0).name); assertEquals("abc", list.get(0).value);
        assertEquals("KEY_B64", list.get(1).name); assertEquals("TUlJ+/8=", list.get(1).value);
        assertEquals("  spaced # kept ", list.get(2).value);
        assertEquals("a=b", list.get(3).value);
    }

    @Test public void refusesBrokenFilesWithoutEchoingValues() {
        assertTrue(refusal("A=1\nhunter2-secret").startsWith("Строка 2"));
        assertFalse(refusal("A=1\nhunter2-secret").contains("hunter2"));
        assertFalse(refusal("A=\"hunter2").contains("hunter2"));
        assertFalse(refusal("bad name=hunter2").contains("hunter2"));
        assertTrue(refusal("A=").startsWith("Строка 1"));
        assertTrue(refusal("A=1\na=2").contains("повторяется"));
        assertTrue(refusal("GITHUB_TOKEN=x").startsWith("Строка 1"));
        refusal("# only comments\n");
    }

    @Test public void limitsSizeCountAndEncoding() {
        StringBuilder many = new StringBuilder();
        for (int i = 0; i <= SecretsImport.MAX_ENTRIES; i++) many.append('S').append(i).append("=1\n");
        refusal(many.toString());
        StringBuilder big = new StringBuilder("A=");
        for (int i = 0; i <= RepoSecrets.MAX_VALUE_BYTES; i++) big.append('x');
        refusal(big.toString());
        try { SecretsImport.parse(new byte[SecretsImport.MAX_FILE_BYTES + 1]); fail(); } catch (IllegalArgumentException expected) { }
        try { SecretsImport.parse(new byte[]{'A', '=', (byte) 0xC3, 0x28}); fail(); } catch (IllegalArgumentException expected) { }
    }

    @Test public void entriesDoNotPrintValues() { assertEquals("[A]", parse("A=hunter2").toString()); }
}

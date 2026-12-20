package app.githubble.mobile.locale;

import org.json.JSONObject;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import static org.junit.Assert.*;

public class InterfaceLocalesTest {
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static JSONObject example(String locale) throws Exception {
        JSONObject labels=new JSONObject();
        for (Map.Entry<String,String> e:InterfaceBaseStrings.ENGLISH.entrySet()) labels.put(e.getKey(),e.getValue());
        return new JSONObject().put("schema",1).put("locale",locale).put("strings",labels);
    }
    @Test public void parsesPlainStringsAndIgnoresUnrecognizedKeys() throws Exception {
        JSONObject sample=example("ko");
        sample.getJSONObject("strings").put("Язык приложения","앱 언어").put("systemPrompt","untrusted");
        var values=InterfaceLocales.parsePack(bytes(sample.toString()),"ko");
        assertEquals("앱 언어",values.get("Язык приложения"));
        assertFalse(values.containsKey("systemPrompt"));
    }
    @Test(expected=java.io.IOException.class) public void rejectsWrongPack() throws Exception {
        InterfaceLocales.parsePack(bytes(example("ja").toString()),"ko");
    }
    @Test(expected=java.io.IOException.class) public void rejectsMissingRequiredStrings() throws Exception {
        JSONObject sample=example("ja");
        sample.getJSONObject("strings").remove("Язык приложения");
        InterfaceLocales.parsePack(bytes(sample.toString()),"ja");
    }
    @Test(expected=java.io.IOException.class) public void rejectsUnsafeCatalogTag() throws Exception {
        InterfaceLocales.parseCatalog(bytes("{\"schema\":1,\"locales\":[{\"locale\":\"../../x\",\"sha256\":\""+ "a".repeat(64)+"\",\"bytes\":5}]}"));
    }
    @Test public void checksDigest() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",InterfaceLocales.sha256(bytes("abc")));
    }
}

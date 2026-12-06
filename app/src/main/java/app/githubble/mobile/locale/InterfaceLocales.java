package app.githubble.mobile.locale;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import app.githubble.mobile.BuildConfig;

/** Locale packs are plain UI strings, never prompts, executable code or GitHub requests. */
public final class InterfaceLocales {
    private static final String RU = "ru", EN = "en";
    private static final int MAX_PACK = 96 * 1024, MAX_CATALOG = 32 * 1024;
    private static final String SOURCE = "https://github.com/mallstorm/GitHubble/tree/";
    private static final String REF = BuildConfig.DEBUG ? "feature/downloadable-ui-locales" : "main";
    private static final String RAW = "https://raw.githubusercontent.com/mallstorm/GitHubble/"
            + REF + "/locales/";
    private static final Pattern TAG = Pattern.compile("[a-z]{2,3}(?:-[A-Z][a-z]{3})?(?:-[A-Z]{2}|-[0-9]{3})?");
    private static volatile Map<String,String> activeText = Collections.emptyMap();
    private final File directory;
    private final SharedPreferences preferences;
    private volatile String active = RU;

    public static final class Entry {
        public final String id, name, digest;
        public final int size;
        Entry(String id, String name, String digest, int size) {
            this.id=id; this.name=name; this.digest=digest; this.size=size;
        }
        public boolean builtin() { return RU.equals(id) || EN.equals(id); }
    }

    public InterfaceLocales(Context context) {
        directory = new File(context.getFilesDir(), "ui-locales-v1");
        preferences = context.getSharedPreferences("ui-locales-v1", Context.MODE_PRIVATE);
        String selected = preferences.getString("selected", RU);
        try { setCurrent(selected, strings(selected)); }
        catch (Exception ex) { setCurrent(RU, Collections.emptyMap()); }
    }
    public static String sourcePage() { return SOURCE + REF + "/locales"; }
    public static String text(String key) {
        if (key == null) return "";
        String translated = activeText.get(key);
        return translated == null ? key : translated;
    }
    public String active() { return active; }
    public String activeName() { return displayName(active); }
    public static String displayName(String id) {
        if ("zh-Hans".equals(id)) return "简体中文";
        if ("zh-Hant".equals(id)) return "繁體中文";
        if ("en-GB".equals(id)) return "English (UK)";
        Locale locale=Locale.forLanguageTag(id);
        return locale.getDisplayName(locale);
    }
    public boolean installed(Entry entry) { return entry.builtin() || packageFile(entry.id).getBaseFile().isFile(); }
    public synchronized void select(String id) throws Exception {
        Map<String,String> loaded = strings(id);
        if (!preferences.edit().putString("selected", id).commit()) throw new IOException("Cannot persist locale");
        setCurrent(id, loaded);
    }
    private void setCurrent(String id, Map<String,String> loaded) {
        activeText = loaded;
        active = id;
    }
    private Map<String,String> strings(String id) throws Exception {
        if (RU.equals(id)) return Collections.emptyMap();
        if (EN.equals(id)) return InterfaceBaseStrings.ENGLISH;
        if (!TAG.matcher(id).matches()) throw new IOException("Invalid locale tag");
        return parsePack(read(packageFile(id), MAX_PACK), id);
    }
    public List<Entry> options() {
        Map<String,Entry> result = new LinkedHashMap<>();
        result.put(RU, new Entry(RU, "Русский", "", 0));
        result.put(EN, new Entry(EN, "English", "", 0));
        try { for (Entry item : parseCatalog(read(catalogFile(), MAX_CATALOG))) result.put(item.id, item); }
        catch (Exception ignored) {}
        File[] packs = directory.listFiles();
        if (packs != null) for (File item : packs) {
            String name=item.getName();
            if (!name.endsWith(".json")) continue;
            String id=name.substring(0,name.length()-5);
            if (TAG.matcher(id).matches() && !result.containsKey(id))
                result.put(id,new Entry(id,displayName(id),"",0));
        }
        return new ArrayList<>(result.values());
    }
    public synchronized void refresh() throws Exception {
        byte[] bytes = fetch("manifest.json", MAX_CATALOG);
        parseCatalog(bytes);
        persist(catalogFile(),bytes);
    }
    public synchronized void download(Entry item) throws Exception {
        if (item.builtin()) return;
        if (!TAG.matcher(item.id).matches() || item.digest.isEmpty()) throw new IOException("Refresh catalogue");
        byte[] bytes=fetch(item.id+".json",MAX_PACK);
        if (bytes.length!=item.size || !sha256(bytes).equals(item.digest)) throw new IOException("Pack digest mismatch");
        parsePack(bytes,item.id);
        persist(packageFile(item.id),bytes);
    }
    private AtomicFile catalogFile() { return new AtomicFile(new File(directory, "manifest.json")); }
    private AtomicFile packageFile(String id) { return new AtomicFile(new File(directory, id+".json")); }
    private void persist(AtomicFile file, byte[] bytes) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create locale directory");
        FileOutputStream out = file.startWrite();
        try { out.write(bytes); file.finishWrite(out); }
        catch (IOException | RuntimeException ex) { file.failWrite(out); throw ex; }
    }
    private static byte[] read(AtomicFile file, int limit) throws IOException {
        try (InputStream in=file.openRead()) { return bounded(in,limit); }
    }
    private static byte[] fetch(String file, int limit) throws IOException {
        HttpsURLConnection conn = (HttpsURLConnection)new URL(RAW+file).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(9000);
        conn.setReadTimeout(9000);
        conn.setRequestProperty("Accept","application/json");
        try {
            if (conn.getResponseCode()!=200 || conn.getContentLength()>limit) throw new IOException("Language source unavailable");
            try (InputStream in=conn.getInputStream()) { return bounded(in,limit); }
        } finally { conn.disconnect(); }
    }
    private static byte[] bounded(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[4096];
        for (int n; (n=in.read(buffer))!=-1;) {
            if (out.size()+n>limit) throw new IOException("Language file too large");
            out.write(buffer,0,n);
        }
        return out.toByteArray();
    }
    static List<Entry> parseCatalog(byte[] bytes) throws Exception {
        JSONObject root = new JSONObject(new String(bytes,StandardCharsets.UTF_8));
        JSONArray data=root.getJSONArray("locales");
        if (root.getInt("schema")!=1 || data.length()>100) throw new IOException("Unsupported manifest");
        Map<String,Entry> map=new LinkedHashMap<>();
        for (int i=0;i<data.length();i++) {
            JSONObject row=data.getJSONObject(i);
            String tag=row.getString("locale"), digest=row.getString("sha256");
            int size=row.getInt("bytes");
            if (!TAG.matcher(tag).matches() || RU.equals(tag) || EN.equals(tag) || map.containsKey(tag)
                    || !digest.matches("[a-f0-9]{64}") || size<=0 || size>MAX_PACK)
                throw new IOException("Invalid catalogue entry");
            map.put(tag,new Entry(tag,displayName(tag),digest,size));
        }
        return new ArrayList<>(map.values());
    }
    static Map<String,String> parsePack(byte[] bytes, String expected) throws Exception {
        JSONObject root = new JSONObject(new String(bytes,StandardCharsets.UTF_8));
        if (root.getInt("schema")!=1 || !expected.equals(root.getString("locale"))) throw new IOException("Wrong locale");
        JSONObject strings=root.getJSONObject("strings");
        Map<String,String> accepted=new LinkedHashMap<>();
        for (String key:InterfaceBaseStrings.ENGLISH.keySet()) {
            Object value=strings.opt(key);
            if (!(value instanceof String)) continue;
            String translated=(String)value;
            if (translated.trim().isEmpty() || translated.length()>500) throw new IOException("Invalid translation");
            accepted.put(key,translated);
        }
        if (!accepted.keySet().equals(InterfaceBaseStrings.ENGLISH.keySet())) throw new IOException("Incomplete locale pack");
        return Collections.unmodifiableMap(accepted);
    }
    static String sha256(byte[] bytes) throws Exception {
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder hex=new StringBuilder(64);
        for (byte b:hash) hex.append(Character.forDigit((b>>4)&15,16)).append(Character.forDigit(b&15,16));
        return hex.toString();
    }
}

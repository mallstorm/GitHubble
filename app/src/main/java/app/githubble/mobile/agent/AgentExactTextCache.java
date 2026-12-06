package app.githubble.mobile.agent;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.function.LongSupplier;

/** Explicit stand-alone text calculation reuse. Never used by the agent tool loop or attached chat. */
public final class AgentExactTextCache {
    public static final AgentExactTextCache SHARED=new AgentExactTextCache(24,5*60_000L,()->System.nanoTime()/1_000_000L);
    private final int limit;
    private final long ttl;
    private final LongSupplier clock;
    private final LinkedHashMap<String,Entry> entries=new LinkedHashMap<>(16,.75f,true);
    private int replays;
    private static final class Entry {
        final String text;
        final long expires;
        Entry(String text,long expires){this.text=text;this.expires=expires;}
    }
    AgentExactTextCache(int limit,long ttl,LongSupplier clock){
        if(limit<1||ttl<1)throw new IllegalArgumentException();
        this.limit=limit;this.ttl=ttl;this.clock=clock;
    }
    public static boolean matches(String input) {
        return input!=null&&input.trim().matches("(?isu)^/(?:cache|кэш)(?:\\s+.*)?$");
    }
    public static String query(String input){
        String text=input.trim().replaceFirst("(?iu)^/(?:cache|кэш)\\s*","");
        if(text.isBlank()||text.length()>2000||text.startsWith("/")||
                !text.equals(AgentLogRedactor.redact(text)))return "";
        return text;
    }
    /** Framed hash: credentials and raw prompt are not stored as keys or included in statistics. */
    public static String key(String owner,String thread,String route,String model,String credential,
                             String instruction,String prompt){
        try {
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            for(String value:new String[]{"single-turn-v1",owner,thread,route,model,credential,instruction,prompt}){
                byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
                hash.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
                hash.update(bytes);
            }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash.digest());
        }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    public synchronized String find(String key){
        expire();
        Entry stored=entries.get(key);
        if(stored==null)return null;
        replays++;
        return stored.text;
    }
    public synchronized void store(String key,String text){
        if(text==null||text.isBlank()||text.length()>6000||!text.equals(AgentLogRedactor.redact(text)))return;
        expire();entries.put(key,new Entry(text,clock.getAsLong()+ttl));
        while(entries.size()>limit)entries.remove(entries.keySet().iterator().next());
    }
    private void expire(){
        long now=clock.getAsLong();
        entries.entrySet().removeIf(entry->entry.getValue().expires<=now);
    }
    // Return only an exact scope's entry. No cross-account aggregate or request body is exposed.
    synchronized int countReplaysForTests(){return replays;}
}

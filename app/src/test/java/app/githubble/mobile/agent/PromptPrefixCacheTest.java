package app.githubble.mobile.agent;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class PromptPrefixCacheTest {
    private static final String POLICY="Stable system policy\nUSER TASK:\n";
    private static final String CLAUDE="claude-sonnet-4-6";
    private static final PromptPrefixCache.Mode CLAUDE_CACHE=PromptPrefixCache.Mode.ANTHROPIC_SYSTEM;

    private static JSONArray tools() throws Exception {
        return new JSONArray().put(new JSONObject().put("name","read_file").put("description","read")
            .put("parameters",new JSONObject().put("type","object")));
    }

    private static JSONObject fixture(long read, long write) throws Exception {
        return new JSONObject().put("content",new JSONArray().put(new JSONObject().put("type","text").put("text","new reply")))
            .put("usage",new JSONObject().put("input_tokens",100).put("output_tokens",20)
                .put("cache_read_input_tokens",read).put("cache_creation_input_tokens",write));
    }

    @Test public void stablePrefixStillMakesTwoRealTransportCalls() throws Exception {
        List<JSONObject> sent=new ArrayList<>();
        NativeToolTransport t=new NativeToolTransport(NativeToolTransport.Protocol.ANTHROPIC_MESSAGES,CLAUDE,body->{
            sent.add(new JSONObject(body.toString()));
            return sent.size()==1?fixture(0,2000):fixture(2000,0);
        },CLAUDE_CACHE);
        ModelTransport.Turn first=t.complete(POLICY+"repo A",tools(),new JSONArray());
        ModelTransport.Turn second=t.complete(POLICY+"repo B",tools(),new JSONArray());
        assertEquals(2,sent.size());
        JSONArray a=sent.get(0).getJSONArray("system"),b=sent.get(1).getJSONArray("system");
        assertEquals(a.getJSONObject(0).toString(),b.getJSONObject(0).toString());
        assertEquals("ephemeral",a.getJSONObject(0).getJSONObject("cache_control").getString("type"));
        assertFalse(a.getJSONObject(0).getString("text").contains("repo"));
        assertEquals("repo A",a.getJSONObject(1).getString("text").substring("\nUSER TASK:\n".length()));
        assertFalse(b.getJSONObject(1).has("cache_control"));
        assertEquals(2100L,first.inputTokens);
        assertEquals(2100L,second.inputTokens);
        assertEquals(Long.valueOf(2000),PromptPrefixCache.response(second.nativeResponse,"anthropic").cacheRead);
    }

    @Test public void originProtocolAndModelMustAllBeCompatible() {
        assertEquals(CLAUDE_CACHE,PromptPrefixCache.mode("anthropic","https://api.anthropic.com/v1","anthropic",CLAUDE));
        assertEquals(PromptPrefixCache.Mode.IMPLICIT,PromptPrefixCache.mode("openai","https://api.openai.com/v1","openai-responses","gpt-5"));
        assertEquals(PromptPrefixCache.Mode.IMPLICIT,PromptPrefixCache.mode("gemini","https://generativelanguage.googleapis.com/v1beta","gemini","gemini-3"));
        for(String base:new String[]{"https://example.test/v1","https://api.anthropic.com.example.test/v1","https://api.anthropic.com:443/v1"})
            assertEquals(PromptPrefixCache.Mode.OBSERVE_ONLY,PromptPrefixCache.mode("anthropic",base,"anthropic",CLAUDE));
        assertEquals(PromptPrefixCache.Mode.OBSERVE_ONLY,PromptPrefixCache.mode("proxy-external","https://api.anthropic.com/v1","anthropic",CLAUDE));
        assertEquals(PromptPrefixCache.Mode.OBSERVE_ONLY,PromptPrefixCache.mode("anthropic","https://api.anthropic.com/v1","openai-chat",CLAUDE));
        assertEquals(PromptPrefixCache.Mode.OBSERVE_ONLY,PromptPrefixCache.mode("anthropic","https://api.anthropic.com/v1","anthropic","custom-model"));
    }

    @Test public void providerUsageDistinguishesReadWriteMissingAndZero() throws Exception {
        PromptPrefixCache.Meter openai=PromptPrefixCache.usage(new JSONObject(
            "{\"input_tokens\":1800,\"input_tokens_details\":{\"cached_tokens\":1000}}"),"openai-responses");
        assertEquals(Long.valueOf(1800),openai.input); assertEquals(Long.valueOf(1000),openai.cacheRead); assertNull(openai.cacheWrite);
        PromptPrefixCache.Meter router=PromptPrefixCache.usage(new JSONObject(
            "{\"prompt_tokens\":2300,\"prompt_tokens_details\":{\"cached_tokens\":0,\"cache_write_tokens\":2000}}"),"openai-chat");
        assertEquals(Long.valueOf(0),router.cacheRead); assertEquals(Long.valueOf(2000),router.cacheWrite);
        PromptPrefixCache.Meter gemini=PromptPrefixCache.usage(new JSONObject(
            "{\"promptTokenCount\":4000,\"cachedContentTokenCount\":2048}"),"gemini");
        assertEquals(Long.valueOf(4000),gemini.input); assertEquals(Long.valueOf(2048),gemini.cacheRead); assertNull(gemini.cacheWrite);
        assertNull(PromptPrefixCache.usage(new JSONObject("{\"prompt_tokens\":33}"),"openai-chat").cacheRead);
    }

    @Test public void chatStreamWithoutUsageDoesNotUnboxAbsentInput() throws Exception {
        PromptPrefixCache.StreamMeter m=new PromptPrefixCache.StreamMeter("openai-chat");
        m.observe(null);
        m.observe(new JSONObject());
        PromptPrefixCache.Meter unavailable=m.snapshot();
        assertNull(unavailable.input);
        assertNull(unavailable.output);
        assertNull(unavailable.cacheRead);
        assertNull(unavailable.cacheWrite);
        m.observe(new JSONObject().put("completion_tokens",12));
        assertNull(m.snapshot().input);
        assertEquals(Long.valueOf(12),m.snapshot().output);
        m.observe(new JSONObject().put("prompt_tokens",0).put("prompt_tokens_details",new JSONObject().put("cached_tokens",0)));
        assertEquals(Long.valueOf(0),m.snapshot().input);
        assertEquals(Long.valueOf(0),m.snapshot().cacheRead);
        assertNull(m.snapshot().cacheWrite);
    }

    @Test public void anthropicOutputOnlySnapshotPreservesMissingInput() throws Exception {
        JSONObject usage=new JSONObject().put("output_tokens",9).put("cache_read_input_tokens",16);
        PromptPrefixCache.Meter nonStreaming=PromptPrefixCache.usage(usage,"anthropic");
        assertNull(nonStreaming.input);
        assertEquals(Long.valueOf(9),nonStreaming.output);
        assertEquals(Long.valueOf(16),nonStreaming.cacheRead);
        PromptPrefixCache.StreamMeter m=new PromptPrefixCache.StreamMeter("anthropic");
        m.observe(usage);
        assertNull(m.snapshot().input);
        m.observe(new JSONObject().put("input_tokens",0).put("cache_creation_input_tokens",4));
        assertEquals(Long.valueOf(20),m.snapshot().input);
        assertEquals(Long.valueOf(9),m.snapshot().output);
    }

    @Test public void streamMeterKeepsCountersAcrossPartialSnapshots() throws Exception {
        PromptPrefixCache.StreamMeter m=new PromptPrefixCache.StreamMeter("anthropic");
        m.observe(new JSONObject("{\"input_tokens\":10,\"cache_read_input_tokens\":1500,\"cache_creation_input_tokens\":300,\"output_tokens\":1}"));
        m.observe(new JSONObject("{\"output_tokens\":20}"));
        m.observe(null);
        m.observe(new JSONObject("{\"input_tokens\":10,\"output_tokens\":30}"));
        assertEquals(Long.valueOf(1810),m.snapshot().input);
        assertEquals(Long.valueOf(30),m.snapshot().output);
        assertEquals(Long.valueOf(1500),m.snapshot().cacheRead);
        assertEquals(Long.valueOf(300),m.snapshot().cacheWrite);
    }

    @Test public void markerRejectionOnlyRetriesKnownValidationErrors() throws Exception {
        List<Object> sent=new ArrayList<>();
        NativeToolTransport t=new NativeToolTransport(NativeToolTransport.Protocol.ANTHROPIC_MESSAGES,CLAUDE,body->{
            sent.add(body.get("system"));
            if(sent.size()==1)throw new app.githubble.mobile.network.ApiFailure("cache_control is not supported",400);
            return fixture(0,0);
        },CLAUDE_CACHE);
        t.complete(POLICY+"first",tools(),new JSONArray());
        t.complete(POLICY+"second",tools(),new JSONArray());
        assertTrue(sent.get(0) instanceof JSONArray);
        assertEquals(POLICY+"first",sent.get(1));
        assertEquals(POLICY+"second",sent.get(2));
        AtomicInteger attempts=new AtomicInteger();
        NativeToolTransport unapproved=new NativeToolTransport(NativeToolTransport.Protocol.ANTHROPIC_MESSAGES,CLAUDE,body->{
            attempts.incrementAndGet();
            throw new app.githubble.mobile.network.ApiFailure("cache_control quota exhausted",429);
        },CLAUDE_CACHE);
        try{unapproved.complete(POLICY+"task",tools(),new JSONArray());fail();}
        catch(app.githubble.mobile.network.ApiFailure expected){assertEquals(429,expected.getStatusCode());}
        assertEquals(1,attempts.get());
    }
}

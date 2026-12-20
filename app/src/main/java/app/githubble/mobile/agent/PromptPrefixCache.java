package app.githubble.mobile.agent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Wire-specific prompt-prefix caching. Never saves or returns a generated answer; every completion
 * goes to the same selected endpoint. Unknown/compatible endpoints receive no speculative fields.
 */
public final class PromptPrefixCache {
    public enum Mode { OBSERVE_ONLY, IMPLICIT, ANTHROPIC_SYSTEM }
    private static final String TASK_BOUNDARY="\nUSER TASK:\n";

    private PromptPrefixCache() {}

    public static Mode mode(String provider, String base, String wire, String model) {
        if (("https://api.openai.com/v1".equals(base)||"https://api.openai.com/v1/".equals(base))
            && "openai".equals(provider) && ("openai-chat".equals(wire)||"openai-responses".equals(wire)))
            return Mode.IMPLICIT;
        if ("gemini".equals(provider) && ("https://generativelanguage.googleapis.com/v1beta".equals(base)
            ||"https://generativelanguage.googleapis.com/v1beta/".equals(base)) && "gemini".equals(wire))
            return Mode.IMPLICIT;
        if ("anthropic".equals(provider) && ("https://api.anthropic.com/v1".equals(base)
            ||"https://api.anthropic.com/v1/".equals(base)) && "anthropic".equals(wire)
            && model!=null && model.matches("claude-(?:3[.-]|haiku-|sonnet-|opus-|fable-|mythos-)[a-zA-Z0-9._-]+"))
            return Mode.ANTHROPIC_SYSTEM;
        return Mode.OBSERVE_ONLY;
    }

    /** Marker on the app's stable policy only. The task, repo context and conversation are not marked. */
    public static Object anthropicSystem(Mode mode, String instructions, boolean hasTools) throws JSONException {
        if (mode!=Mode.ANTHROPIC_SYSTEM||!hasTools) return instructions;
        int split=instructions.indexOf(TASK_BOUNDARY);
        if(split<=0) return instructions;
        return new JSONArray()
            .put(new JSONObject().put("type","text").put("text",instructions.substring(0,split))
                .put("cache_control",new JSONObject().put("type","ephemeral")))
            .put(new JSONObject().put("type","text").put("text",instructions.substring(split)));
    }

    /** Nullable means provider omitted the metric, unlike an explicit zero/miss. */
    public static final class Meter {
        public final Long input, output, cacheRead, cacheWrite;
        private Meter(Long input,Long output,Long cacheRead,Long cacheWrite) {
            this.input=input; this.output=output; this.cacheRead=cacheRead; this.cacheWrite=cacheWrite;
        }
    }

    public static Meter response(JSONObject response, String wire) {
        JSONObject source=response==null?null:response.optJSONObject("gemini".equals(wire)?"usageMetadata":"usage");
        return usage(source,wire);
    }

    public static Meter usage(JSONObject u,String wire) {
        if(u==null)return new Meter(null,null,null,null);
        if("gemini".equals(wire))
            return new Meter(first(u,"promptTokenCount"),first(u,"candidatesTokenCount"),
                first(u,"cachedContentTokenCount"),null);
        Long input=first(u,"input_tokens","prompt_tokens"),output=first(u,"output_tokens","completion_tokens");
        Long read=first(u,"cache_read_input_tokens"),write=first(u,"cache_creation_input_tokens");
        if("anthropic".equals(wire)) {
            // Anthropic separates uncached input from cache writes and reads.
            return new Meter(anthropicTotal(input,read,write),output,read,write);
        }
        JSONObject details=u.optJSONObject("prompt_tokens_details");
        if(details==null)details=u.optJSONObject("input_tokens_details");
        if(read==null)read=first(details,"cached_tokens","cache_read_tokens");
        if(read==null)read=first(u,"prompt_cache_hit_tokens","cached_tokens","cache_read_tokens");
        if(write==null)write=first(details,"cache_write_tokens");
        if(write==null)write=first(u,"cache_write_tokens");
        return new Meter(input,output,read,write);
    }

    /** Streaming usage fields are cumulative snapshots, never deltas. Absent updates retain prior values. */
    public static final class StreamMeter {
        private final String wire;
        private Long input, output, read, write;
        public StreamMeter(String wire){this.wire=wire;}
        public void observe(JSONObject snapshot){
            Meter next=usage(snapshot,wire);
            Long rawInput="anthropic".equals(wire)?first(snapshot,"input_tokens"):next.input;
            if(rawInput!=null)input=rawInput;
            if(next.output!=null)output=next.output;
            if(next.cacheRead!=null)read=next.cacheRead;
            if(next.cacheWrite!=null)write=next.cacheWrite;
        }
        public Meter snapshot(){
            // Keep the arithmetic in a boxed helper: mixing a primitive long with a nullable
            // Long in a conditional expression silently unboxes the absent non-Anthropic value.
            Long total="anthropic".equals(wire)?anthropicTotal(input,read,write):input;
            return new Meter(total,output,read,write);
        }
    }

    /** Only an explicit HTTP validation rejection is eligible for a plain retry. */
    public static boolean rejectsAnthropicMarker(int status,String detail){
        if(status!=400&&status!=422||detail==null)return false;
        String m=detail.toLowerCase(java.util.Locale.ROOT);
        return m.contains("cache_control")&&(m.contains("not supported")||m.contains("unsupported")
            ||m.contains("not allowed")||m.contains("extra inputs")||m.contains("unknown")||m.contains("unexpected"));
    }

    private static Long first(JSONObject json,String... names) {
        if(json!=null)for(String name:names)if(json.has(name)&&!json.isNull(name)){
            long value=json.optLong(name,-1);
            if(value>=0)return value;
        }
        return null;
    }

    private static Long anthropicTotal(Long input,Long read,Long write){
        if(input==null)return null;
        return saturated(saturated(input,read),write);
    }

    static long saturated(long base,Long value){
        return value==null?base:(Long.MAX_VALUE-base<value?Long.MAX_VALUE:base+value);
    }
}

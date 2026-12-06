package app.githubble.mobile.agent;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/**
 * Local audit of requests and token usage actually reported by providers.
 * Do not mislabel these statistics as a provider's remaining subscription quota.
 * No prompts, responses, secrets, or OAuth credentials are persisted.
 */
public final class AiUsageLedger {
    private final SharedPreferences prefs;
    public AiUsageLedger(Context context){
        prefs=context.getApplicationContext().getSharedPreferences("git_agent_usage_v1",Context.MODE_PRIVATE);
    }
    private String scope(String owner,String provider){
        if(owner==null||owner.isBlank()||provider==null||provider.isBlank())
            throw new IllegalArgumentException("Аккаунт или провайдер не выбран");
        return Base64.encodeToString((owner+"\u0000"+provider).getBytes(StandardCharsets.UTF_8),
            Base64.NO_WRAP|Base64.URL_SAFE|Base64.NO_PADDING);
    }
    public synchronized void record(String owner,String provider,String model,
            OmniChatChatClient.Usage reported){
        String id=scope(owner,provider);
        JSONObject state;
        try{state=new JSONObject(prefs.getString(id,"{}"));}catch(Exception e){state=new JSONObject();}
        try{
            state.put("provider",provider)
                .put("calls",state.optLong("calls")+1L)
                .put("last_request",System.currentTimeMillis())
                .put("last_model",model==null?"":model.substring(0,Math.min(180,model.length())));
            if(reported!=null&&reported.reported){
                state.put("metered_calls",state.optLong("metered_calls")+1L)
                    .put("input_tokens",state.optLong("input_tokens")+reported.inputTokens)
                    .put("output_tokens",state.optLong("output_tokens")+reported.outputTokens);
            }
            if(reported!=null&&(reported.cacheReadTokens!=null||reported.cacheWriteTokens!=null)){
                state.put("cache_reported_calls",state.optLong("cache_reported_calls")+1L);
                if(reported.cacheReadTokens!=null){
                    state.put("cache_read_reported_calls",state.optLong("cache_read_reported_calls")+1L)
                        .put("cache_read_tokens",PromptPrefixCache.saturated(state.optLong("cache_read_tokens"),reported.cacheReadTokens));
                    if(reported.cacheReadTokens>0)state.put("cache_hits",state.optLong("cache_hits")+1L);
                }
                if(reported.cacheWriteTokens!=null)state.put("cache_write_reported_calls",state.optLong("cache_write_reported_calls")+1L)
                    .put("cache_write_tokens",PromptPrefixCache.saturated(state.optLong("cache_write_tokens"),reported.cacheWriteTokens));
            }
            prefs.edit().putString(id,state.toString()).apply();
        }catch(Exception e){throw new IllegalStateException("Не удалось сохранить локальный Usage",e);}
    }
    /** Count a deliberate local reuse without counting a provider request or estimating saved tokens. */
    public synchronized void recordLocalReplay(String owner,String provider){
        String id=scope(owner,provider);
        JSONObject state;
        try{state=new JSONObject(prefs.getString(id,"{}"));}catch(Exception damaged){state=new JSONObject();}
        try{
            state.put("local_replays",PromptPrefixCache.saturated(state.optLong("local_replays"),1L));
            prefs.edit().putString(id,state.toString()).apply();
        }catch(org.json.JSONException unlikely){throw new IllegalStateException(unlikely);}
    }
    public synchronized JSONObject snapshot(String owner,String provider){
        if(owner==null||"guest".equals(owner))return new JSONObject();
        try{return new JSONObject(prefs.getString(scope(owner,provider),"{}"));}
        catch(Exception e){return new JSONObject();}
    }
}

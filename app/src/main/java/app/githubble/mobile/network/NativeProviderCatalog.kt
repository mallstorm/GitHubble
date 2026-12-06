package app.githubble.mobile.network

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** mallstorm/OmniChat registry; credentials remain in the per-account connection store. */
object NativeProviderCatalog {
    data class Profile(val id:String,val name:String,val base:String,val protocol:String,val auth:String)
    private var profiles:Map<String,Profile> = emptyMap()
    @Synchronized @JvmStatic fun initialize(context:Context){
        if(profiles.isNotEmpty())return
        profiles=parse(context.assets.open("omnichat/provider_catalog.json").bufferedReader().use{it.readText()})
    }
    internal fun parse(raw:String):Map<String,Profile>{
        val result=linkedMapOf<String,Profile>()
        val items=JSONArray(raw)
        for(i in 0 until items.length()){
            val j=items.getJSONObject(i);val id=j.getString("id");val auth=j.optString("auth_type","bearer")
            if(j.optString("category") == "Local" || !NetworkEndpointPolicy.allowedProvider(id)) continue
            if(auth !in setOf("bearer","x-api-key","none","gigachat-oauth","yandex-api-key","api-key"))continue
            val wires=j.optJSONArray("protocols")?.toString().orEmpty()
            val protocol=when(id){"anthropic"->ApiGateway.ANTHROPIC;"gemini"->ApiGateway.GEMINI;"openai"->ApiGateway.RESPONSES;else->if("chat-completions" in wires)ApiGateway.CHAT else if("responses" in wires)ApiGateway.RESPONSES else ApiGateway.CHAT}
            val base=when(id){"gemini"->"https://generativelanguage.googleapis.com/v1beta";"gigachat"->"https://api.giga.chat/v1";"yandex"->"https://ai.api.cloud.yandex.net/v1";else->(if(j.isNull("base_url"))"" else j.optString("base_url").trimEnd('/')).ifEmpty{EndpointDirectory.base(id)}}
            if(base.isNotEmpty() && !NetworkEndpointPolicy.acceptsConfiguration(base,protocol)) continue
            result[id]=Profile(id,j.optString("name",id),base,protocol,auth)
        }
        result["polza"]=Profile("polza","Polza.AI","https://polza.ai/api/v1",ApiGateway.CHAT,"bearer")
        result["vsegpt"]=Profile("vsegpt","VseGPT","https://api.vsegpt.ru/v1",ApiGateway.CHAT,"bearer")
        result["cohere"]=Profile("cohere","Cohere","https://api.cohere.ai/compatibility/v1",ApiGateway.CHAT,"bearer")
        result["custom"]=Profile("custom","Свой OpenAI-совместимый API","",ApiGateway.CHAT,"bearer")
        result["proxy-external"]=Profile("proxy-external","Внешний CLIProxyAPI","",ApiGateway.CHAT,"bearer")
        return result
    }
    internal fun wireForModel(provider:String,model:String,fallback:String):String{
        val id=model.lowercase()
        if(provider !in setOf("opencode-zen","opencode-go"))return fallback
        if(listOf("gpt-","grok-","muse-spark-").any{id.startsWith(it)})return ApiGateway.RESPONSES
        val prefixes=if(provider=="opencode-zen")listOf("claude-","qwen3.8-flash","qwen3.7-","qwen3.6-","qwen3.5-") else listOf("minimax-","qwen3.8-","qwen3.7-","qwen3.6-")
        return if(prefixes.any{id.startsWith(it)})ApiGateway.ANTHROPIC else ApiGateway.CHAT
    }
    // User-defined services (own endpoint + wire protocol); the connection store restores them on start.
    private val custom=java.util.concurrent.ConcurrentHashMap<String,Profile>()
    @JvmStatic fun registerCustom(id:String,name:String,base:String,protocol:String,keyless:Boolean){
        require(NetworkEndpointPolicy.acceptsConfiguration(base,protocol)) { "Поддерживается только удалённый HTTPS API" }
        custom[id]=Profile(id,name,base.trimEnd('/'),protocol,if(keyless)"none" else "bearer")
    }
    @JvmStatic fun unregisterCustom(id:String){custom.remove(id)}
    @JvmStatic fun isCustom(id:String):Boolean=custom.containsKey(id)
    @JvmStatic fun keyless(id:String):Boolean = custom[id]?.auth=="none"||profiles[id]?.auth=="none"||id in setOf("custom","proxy-external")
    @JvmStatic fun names():Map<String,String> = profiles.mapValues{it.value.name}+custom.mapValues{it.value.name}
    @JvmStatic fun profile(id:String):Profile=custom[id]?:profiles[id]?:error("Нет API-профиля: $id")
    @JvmStatic fun configuration(id:String):JSONObject=profile(id).let{JSONObject().put("base_url",it.base).put("protocol",it.protocol).put("auth_scope","")}
}

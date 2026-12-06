package app.githubble.mobile.agent;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Native phase-2 text transport for the direct/API-key providers listed in OmniChat.
 * Fixed HTTPS endpoint allowlist prevents provider IDs or prompts from becoming arbitrary URLs.
 * Does NOT use ChatGPT website cookies nor impersonate an OAuth subscription.
 */
public final class OmniChatChatClient {
    private final OAuthSubscriptions subscriptions;
    private app.githubble.mobile.network.NativeProviderRuntime nativeRuntime;
    private OmniChatConnectionStore store;
    public OmniChatChatClient(){this.subscriptions=null;}
    public OmniChatChatClient(OAuthSubscriptions subscriptions){this.subscriptions=subscriptions;}
    public OmniChatChatClient(android.content.Context context,OAuthSubscriptions subscriptions,OmniChatConnectionStore store){
        this.subscriptions=subscriptions;this.store=store;this.nativeRuntime=new app.githubble.mobile.network.NativeProviderRuntime(context,store);
    }

    private interface KeyedCall<T>{T run(String credential)throws Exception;}

    private static int statusOf(Throwable error){
        for(Throwable t=error;t!=null;t=t.getCause()){
            if(t instanceof app.githubble.mobile.network.ApiFailure)return((app.githubble.mobile.network.ApiFailure)t).getStatusCode();
            String m=t.getMessage();
            if(m!=null){java.util.regex.Matcher x=java.util.regex.Pattern.compile("HTTP (\\d{3})").matcher(m);if(x.find())return Integer.parseInt(x.group(1));}
            if(t.getCause()==t)break;
        }
        return 0;
    }

    /**
     * Runs a request through the key pool of a service: picks a key by the service strategy, records the
     * result per key, and moves to the next key when this one is rejected, rate limited or out of quota.
     * Services without a pool (OAuth subscriptions) use the passed credential unchanged.
     * A request that already produced streamed text is never repeated on another key.
     */
    private <T> T routed(String owner,String provider,String fallback,boolean record,java.util.concurrent.atomic.AtomicBoolean emitted,KeyedCall<T> call)throws Exception{
        ProviderPool pool=store==null?null:store.pool();
        if(store!=null&&OAuthSubscriptions.supports(provider)&&store.sessionCount(owner,provider)>1){
            String raw=fallback;
            for(int hop=0;;hop++){
                try{return call.run(raw);}
                catch(Exception error){
                    if(error instanceof java.util.concurrent.CancellationException||error instanceof InterruptedException||Thread.currentThread().isInterrupted())throw error;
                    if(emitted!=null&&emitted.get()||hop>=12)throw error;
                    String next=store.failoverSession(owner,provider,raw,statusOf(error),error.getMessage());
                    if(next==null)throw error;
                    raw=next;
                }
            }
        }
        if(pool==null||!OmniChatConnectionStore.poolable(provider)||!pool.hasSlots(owner,provider))return call.run(fallback);
        java.util.HashSet<String> tried=new java.util.HashSet<>();
        Exception last=null;
        while(true){
            PoolPolicy.Slot slot=pool.pick(owner,provider,tried);
            if(slot==null)break;
            tried.add(slot.id);
            String secret=pool.secret(owner,provider,slot.id);
            if(secret.isEmpty()){pool.recordFailure(owner,provider,slot.id,401,"Секрет ключа недоступен");continue;}
            try{
                T result=call.run(secret);
                if(record){Usage usage=LAST_USAGE.get();
                    pool.recordSuccess(owner,provider,slot.id,usage==null?0:usage.inputTokens,usage==null?0:usage.outputTokens,usage!=null&&usage.reported);}
                return result;
            }catch(Exception error){
                if(error instanceof java.util.concurrent.CancellationException||error instanceof InterruptedException||Thread.currentThread().isInterrupted())throw error;
                PoolPolicy.Failure failure=record?pool.recordFailure(owner,provider,slot.id,statusOf(error),error.getMessage())
                    :PoolPolicy.classify(statusOf(error),error.getMessage());
                last=error;
                if(!PoolPolicy.failover(failure)||emitted!=null&&emitted.get())throw error;
            }
        }
        if(last!=null)throw last;
        long wait=pool.nextAvailableAt(owner,provider);
        throw new IllegalStateException("Нет доступных ключей "+(store==null?provider:store.displayName(provider))+": все отключены, исчерпаны или на паузе"
            +(wait>0?" (ближайший освободится через "+Math.max(1,(wait-System.currentTimeMillis()+999)/1000)+" с)":""));
    }
    public static void reportUsage(long input,long output,boolean reported){reportUsage(input,output,reported,null,null);}
    public static void reportUsage(long input,long output,boolean reported,Long cacheRead,Long cacheWrite){
        LAST_USAGE.set(new Usage(input,output,reported,cacheRead,cacheWrite));
    }
    /** Endpoint and protocol are resolved from the existing provider configuration before selection. */
    public ModelTransport agentTransport(String owner,String provider,String model,String credential,
            AgentExecutionEngine.Completion compatible,java.util.function.Consumer<Usage> usageObserver) {
        ModelTransport official=officialOpenAiTransport(owner,provider,model,credential,compatible,usageObserver);
        if(official!=null)return official;
        EnvelopeTransport envelope=new EnvelopeTransport(compatible);
        if(nativeRuntime==null||model==null||model.isEmpty()||!nativeRuntime.handles(provider))return envelope;
        final String wire=nativeRuntime.toolWire(provider,model,credential,owner);
        if(wire==null)return envelope;
        final NativeToolTransport.Protocol protocol=
            "openai-responses".equals(wire)?NativeToolTransport.Protocol.RESPONSES:
            "anthropic".equals(wire)?NativeToolTransport.Protocol.ANTHROPIC_MESSAGES:
            "gemini".equals(wire)?NativeToolTransport.Protocol.GEMINI:NativeToolTransport.Protocol.CHAT_COMPLETIONS;
        final String key=nativeRuntime.toolKey(provider,model,credential,owner,wire);
        // The configured endpoint, not a model name or provider alias, authorizes a special wire field.
        final PromptPrefixCache.Mode mode=nativeRuntime.promptCacheMode(provider,model,credential,owner,wire);
        ModelTransport raw=new NativeToolTransport(protocol,model,
            request->nativeRuntime.postToolJson(provider,model,credential,owner,wire,request),mode);
        ModelTransport counted=(instructions,tools,history)->{
            ModelTransport.Turn turn=raw.complete(instructions,tools,history);
            if(usageObserver!=null)usageObserver.accept(usage(PromptPrefixCache.response(turn.nativeResponse,wire)));
            return turn;
        };
        return new AdaptiveToolTransport(counted,envelope,new AdaptiveToolTransport.Cache(){
            public Boolean get(String k){return nativeRuntime.toolCapability(k);}
            public void put(String k,boolean supported){nativeRuntime.setToolCapability(k,supported);}
        },key);
    }
    private ModelTransport officialOpenAiTransport(String owner,String provider,String model,String credential,
            AgentExecutionEngine.Completion compatible,java.util.function.Consumer<Usage> usageObserver) {
        if(!"openai".equals(provider)||model==null)return null;
        String base="https://api.openai.com/v1",wire="openai-responses";
        if(nativeRuntime!=null&&nativeRuntime.handles(provider)){
            app.githubble.mobile.data.ProviderEntity entity=nativeRuntime.entity(provider,model,credential,owner).getFirst();
            base=entity.getBaseUrl();wire=entity.getProtocol();
        }
        // Never send a custom endpoint's credential to the official API or infer capabilities from its brand.
        if(!"https://api.openai.com/v1".equals(base)||!model.matches("(?:gpt-4o|gpt-4\\.1|gpt-5|o3|o4-mini)(?:$|[-.].*)"))
            return null;
        final NativeToolTransport.Protocol protocol;
        if("openai-responses".equals(wire))protocol=NativeToolTransport.Protocol.RESPONSES;
        else if("openai-chat".equals(wire))protocol=NativeToolTransport.Protocol.CHAT_COMPLETIONS;
        else return null;
        final String target=base+(protocol==NativeToolTransport.Protocol.RESPONSES?"/responses":"/chat/completions");
        TransportCapabilities capabilities=new TransportCapabilities();capabilities.confirmed(target,model,protocol,true);
        if(!capabilities.supports(target,model,protocol))return null;
        ModelTransport nativeTools=new NativeToolTransport(protocol,model,body -> {
            if(credential==null||credential.isBlank())throw new IllegalStateException("Нет API-ключа");
            byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
            if(bytes.length>MAX_INPUT_BYTES)throw new IllegalArgumentException("Контекст превысил лимит API");
            HttpURLConnection connection=app.githubble.mobile.network.AiNetwork.open(target);
            try{
                connection.setRequestMethod("POST");connection.setDoOutput(true);
                connection.setConnectTimeout(15000);connection.setReadTimeout(85000);
                connection.setInstanceFollowRedirects(false);connection.setUseCaches(false);
                connection.setRequestProperty("Authorization","Bearer "+credential.trim());
                connection.setRequestProperty("Content-Type","application/json; charset=UTF-8");
                connection.setRequestProperty("Accept","application/json");connection.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=connection.getOutputStream()){out.write(bytes);}
                int status=connection.getResponseCode();String raw;
                try(InputStream in=status>=200&&status<300?connection.getInputStream():connection.getErrorStream()){raw=readLimited(in);}
                if(status<200||status>=300){
                    if(ToolTransportFallback.unsupported(status,raw))throw new ToolTransportFallback.Unsupported();
                    throw new IllegalStateException("AI API HTTP "+status+": "+apiError(raw,credential));
                }
                JSONObject result=new JSONObject(raw);captureUsage(result);Usage usage=takeUsage();
                if(usageObserver!=null)usageObserver.accept(usage);return result;
            }finally{connection.disconnect();}
        });
        return new ToolTransportFallback(nativeTools,new EnvelopeTransport(compatible));
    }
    public String completeForAccount(String owner,String provider,String model,String credential,JSONArray transcript,String project,String repository)throws Exception{
        LAST_USAGE.remove();
        return routed(owner,provider,credential,true,null,key->{
            LAST_USAGE.remove();
            if(nativeRuntime!=null&&nativeRuntime.handles(provider))return nativeRuntime.complete(provider,model,key,owner,transcript,
                "Вы Git Agent. Отвечайте на языке пользователя. Оформляйте ответы красиво: списки репозиториев, файлов, коммитов, задач и любые сравнения с несколькими признаками — Markdown-таблицей (шапка, выравнивание, короткие ячейки); разделы — заголовками ##; код — блоками с указанием языка; ключевое — **жирным**. Не заявляйте выполнение без инструментального результата.\n"+AgentInstructions.userRules()+project+"\n"+repository);
            return complete(provider,model,key,transcript,project,repository);
        });
    }
    public String completeStreamingForAccount(String owner,String provider,String model,String credential,JSONArray transcript,String project,String repository,java.util.function.Consumer<String> onText)throws Exception{
        LAST_USAGE.remove();
        final java.util.concurrent.atomic.AtomicBoolean emitted=new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.function.Consumer<String> tracked=onText==null?null:text->{emitted.set(true);onText.accept(text);};
        return routed(owner,provider,credential,true,emitted,key->{
            LAST_USAGE.remove();
            if(nativeRuntime!=null&&nativeRuntime.handles(provider))return nativeRuntime.completeStreaming(provider,model,key,owner,transcript,
                "Вы Git Agent. Планируйте шаги самостоятельно. Отвечайте на языке пользователя. Оформляйте ответы красиво: списки репозиториев, файлов, коммитов, задач и любые сравнения с несколькими признаками — Markdown-таблицей (шапка, выравнивание, короткие ячейки); разделы — заголовками ##; код — блоками с указанием языка; ключевое — **жирным**. Не заявляйте выполнение без инструментального результата.\n"+AgentInstructions.userRules()+project+"\n"+repository,
                tracked==null?t->{}:tracked);
            return completeInternal(provider,model,key,transcript,project,repository,null,null,tracked);
        });
    }
    public String completeWithImageForAccount(String owner,String provider,String model,String credential,JSONArray transcript,String project,String repository,String mime,byte[] image)throws Exception{
        LAST_USAGE.remove();
        return routed(owner,provider,credential,true,null,key->{
            LAST_USAGE.remove();
            if(nativeRuntime!=null&&nativeRuntime.handles(provider))return nativeRuntime.complete(provider,model,key,owner,transcript,project+"\n"+repository,mime,image);
            return completeWithImage(provider,model,key,transcript,project,repository,mime,image);
        });
    }
    public java.util.List<String> discoverModelsForAccount(String owner,String provider,String credential)throws Exception{
        return routed(owner,provider,credential,false,null,key->{
            if(nativeRuntime!=null&&nativeRuntime.handles(provider))return nativeRuntime.models(provider,key,owner);
            return discoverModels(provider,key);
        });
    }
    /** Reported by an AI API for the current worker thread; not a subscription quota. */
    public static final class Usage {
        public final long inputTokens,outputTokens;
        public final Long cacheReadTokens, cacheWriteTokens;
        public final boolean reported;
        Usage(long input,long output,boolean reported){this(input,output,reported,null,null);}
        Usage(long input,long output,boolean reported,Long cacheRead,Long cacheWrite){
            inputTokens=Math.max(0,input);outputTokens=Math.max(0,output);this.reported=reported;
            cacheReadTokens=cacheRead;cacheWriteTokens=cacheWrite;
        }
    }
    private static final ThreadLocal<Usage> LAST_USAGE=new ThreadLocal<>();
    public static Usage takeUsage(){Usage usage=LAST_USAGE.get();LAST_USAGE.remove();return usage;}
    private static Usage usage(PromptPrefixCache.Meter meter){
        return new Usage(meter.input==null?0:meter.input,meter.output==null?0:meter.output,
            meter.input!=null||meter.output!=null,meter.cacheRead,meter.cacheWrite);
    }
    private static void captureUsage(JSONObject response){
        Usage current=usage(PromptPrefixCache.response(response,response.has("usageMetadata")?"gemini":"openai-chat"));
        Usage previous=LAST_USAGE.get();
        // Usage can arrive in a final SSE frame. Later metadata-only frames must not erase it.
        if(previous==null||current.reported||current.cacheReadTokens!=null||current.cacheWriteTokens!=null)
            LAST_USAGE.set(new Usage(current.reported||previous==null?current.inputTokens:previous.inputTokens,
                current.reported||previous==null?current.outputTokens:previous.outputTokens,
                current.reported||(previous!=null&&previous.reported),
                current.cacheReadTokens!=null||previous==null?current.cacheReadTokens:previous.cacheReadTokens,
                current.cacheWriteTokens!=null||previous==null?current.cacheWriteTokens:previous.cacheWriteTokens));
    }

    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_HISTORY_TURNS = 28;
    private static final int MAX_TEXT_CHARS = 80000;
    private static final int MAX_INPUT_BYTES = 256 * 1024;

    static String endpoint(String provider) {
        switch (provider) {
            case "openai": return "https://api.openai.com/v1/responses";
            case "gemini": return "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
            case "openrouter": return "https://openrouter.ai/api/v1/chat/completions";
            case "groq": return "https://api.groq.com/openai/v1/chat/completions";
            case "deepseek": return "https://api.deepseek.com/v1/chat/completions";
            case "xai": return "https://api.x.ai/v1/chat/completions";
            case "mistral": return "https://api.mistral.ai/v1/chat/completions";
            case "together": return "https://api.together.ai/v1/chat/completions";
            case "cerebras": return "https://api.cerebras.ai/v1/chat/completions";
            case "nvidia": return "https://integrate.api.nvidia.com/v1/chat/completions";
            default: throw new IllegalArgumentException("Этот AI-транспорт не поддерживается");
        }
    }

    private static JSONArray conversation(JSONArray transcript) throws org.json.JSONException {
        JSONArray messages = new JSONArray();
        int since = Math.max(0, transcript.length() - MAX_HISTORY_TURNS);
        for (int i = since; i < transcript.length(); i++) {
            JSONObject entry = transcript.optJSONObject(i);
            if (entry == null) continue;
            String role = entry.optString("role", "");
            if ("agent".equals(role)) role = "assistant";
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            String value = entry.optString("body", "").trim();
            if (value.isEmpty()) continue;
            if(value.length()>MAX_TEXT_CHARS)throw new IllegalArgumentException(
                "Сообщение превышает лимит контекста; сократите задачу или объём инструментов");
            messages.put(new JSONObject().put("role", role).put("content",value));
        }
        return messages;
    }

    public static boolean supportsVision(String provider){
        return app.githubble.mobile.network.NativeSubscriptionRuntime.supports(provider)||java.util.Arrays.asList("openai","gemini","openrouter","anthropic","xai","groq","mistral","together","nvidia","custom","proxy-external").contains(provider)||OmniChatConnectionStore.isCustom(provider);
    }

    public String completeWithImage(String provider,String model,String credential,
            JSONArray transcript,String project,String repository,String mime,byte[] image)throws Exception{
        if(!supportsVision(provider))throw new IllegalArgumentException(
            "Выбранная модель/подключение не поддерживает передачу изображений в Git Agent");
        if(image==null||image.length==0||image.length>1024*1024)
            throw new IllegalArgumentException("Фото должно быть не больше 1 МБ");
        if(!"image/jpeg".equals(mime)&&!"image/png".equals(mime)&&!"image/webp".equals(mime))
            throw new IllegalArgumentException("Поддерживаются JPEG, PNG и WebP");
        return completeInternal(provider,model,credential,transcript,project,repository,mime,image);
    }

    public String complete(String provider, String model, String credential,
                           JSONArray transcript, String project, String repository) throws Exception {
        return completeInternal(provider,model,credential,transcript,project,repository,null,null);
    }

    private String completeInternal(String provider,String model,String credential,
            JSONArray transcript,String project,String repository,String imageMime,byte[] image)throws Exception {
        return completeInternal(provider,model,credential,transcript,project,repository,imageMime,image,null);
    }
    private String completeInternal(String provider,String model,String credential,
            JSONArray transcript,String project,String repository,String imageMime,byte[] image,java.util.function.Consumer<String> onText)throws Exception {
        LAST_USAGE.remove();
        if(OAuthSubscriptions.supports(provider)){
            if(subscriptions==null)throw new IllegalStateException("OAuth-транспорт не инициализирован");
            return subscriptions.complete(provider,model,credential,transcript,project,repository);
        }
        if (credential == null || credential.trim().isEmpty())
            throw new IllegalStateException("Нет API-ключа для подключения");
        if (model == null || model.trim().isEmpty())
            throw new IllegalStateException("Не выбрана модель");
        JSONArray messages = conversation(transcript);
        if (messages.length() == 0) throw new IllegalArgumentException("Нет сообщений пользователя");
        if(image!=null){
            String imageUrl="data:"+imageMime+";base64,"+
                java.util.Base64.getEncoder().encodeToString(image);
            boolean appended=false;
            for(int i=messages.length()-1;i>=0;i--){
                JSONObject entry=messages.getJSONObject(i);
                if(!"user".equals(entry.optString("role")))continue;
                String text=entry.optString("content");
                JSONArray parts=new JSONArray();
                if("openai".equals(provider)){
                    parts.put(new JSONObject().put("type","input_text").put("text",text));
                    parts.put(new JSONObject().put("type","input_image").put("image_url",imageUrl));
                }else{
                    parts.put(new JSONObject().put("type","text").put("text",text));
                    parts.put(new JSONObject().put("type","image_url")
                        .put("image_url",new JSONObject().put("url",imageUrl)));
                }
                entry.put("content",parts);
                appended=true;break;
            }
            if(!appended)throw new IllegalArgumentException("Нет сообщения для изображения");
        }

        String context = "Вы AI-помощник в приложении GitHubble. Отвечайте на языке пользователя. "
                + "Помогайте анализировать архитектуру, писать код и планировать проект. "
                + "Не утверждайте, что создали репозиторий, коммит или APK, если результат не подтверждён инструментами GitHub. "
                + "Операции с GitHub выполняет отдельный инструмент приложения по подтверждению пользователя.";
        if (project != null && !project.isEmpty()) context += "\nПроект: " + project;
        if (repository != null && !repository.isEmpty()) context += "\nРепозиторий: " + repository;

        JSONObject body;
        if ("openai".equals(provider)) {
            body = new JSONObject().put("model", model.trim())
                    .put("instructions", context)
                    .put("input", messages)
                    .put("store", false)
                    .put("stream", onText!=null);
        } else {
            JSONArray chat = new JSONArray().put(new JSONObject()
                    .put("role", "system").put("content", context));
            for (int i = 0; i < messages.length(); i++) chat.put(messages.optJSONObject(i));
            body = new JSONObject().put("model", model.trim())
                    .put("messages", chat).put("stream", onText!=null);
        }

        byte[] requestBytes = body.toString().getBytes(StandardCharsets.UTF_8);
        if (requestBytes.length > (image==null?MAX_INPUT_BYTES:3*1024*1024))
            throw new IllegalArgumentException("Контекст слишком большой для одного запроса");
        HttpURLConnection connection = app.githubble.mobile.network.AiNetwork.open(endpoint(provider));
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(85000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Accept", onText==null?"application/json":"text/event-stream, application/json");
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            connection.setRequestProperty("Authorization", "Bearer " + credential.trim());
            connection.setRequestProperty("User-Agent", "GitHubble-AI-Workspace/1");
            connection.setFixedLengthStreamingMode(requestBytes.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(requestBytes);
            }
            int status = connection.getResponseCode();
            boolean ok = status >= 200 && status < 300;
            if(ok&&onText!=null&&connection.getContentType()!=null&&connection.getContentType().contains("text/event-stream")){
                try(InputStream input=connection.getInputStream()){
                    String reply=AgentTextStream.read(input,onText,OmniChatChatClient::captureUsage);
                    if(reply.isEmpty())throw new IllegalStateException("Провайдер не вернул текст");return reply;
                }
            }
            String raw;
            try (InputStream input = ok ? connection.getInputStream() : connection.getErrorStream()) {
                raw = readLimited(input);
            }
            if (!ok) throw new IllegalStateException(
                    "AI API (" + provider + ") HTTP " + status + ": " + apiError(raw, credential));
            JSONObject result = new JSONObject(raw);
            captureUsage(result);
            String reply = "openai".equals(provider) ? responseOutput(result) : chatOutput(result);
            if (reply.isEmpty()) throw new IllegalStateException(
                    "AI API не вернул текст. Проверьте модель, тариф и поддержку текстового чата.");
            if(onText!=null)onText.accept(reply);
            return reply;
        } finally {
            connection.disconnect();
        }
    }

    static String chatOutput(JSONObject result) {
        JSONArray choices = result.optJSONArray("choices");
        JSONObject choice = choices == null ? null : choices.optJSONObject(0);
        JSONObject message = choice == null ? null : choice.optJSONObject("message");
        if (message == null) return "";
        Object content = message.opt("content");
        if (content instanceof String) return ((String) content).trim();
        if (content instanceof JSONArray) {
            StringBuilder text = new StringBuilder();
            JSONArray parts = (JSONArray) content;
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.optJSONObject(i);
                if (part != null && part.optString("text").length() > 0)
                    text.append(part.optString("text"));
            }
            return text.toString().trim();
        }
        return "";
    }

    static String responseOutput(JSONObject result) {
        String direct = result.optString("output_text", "").trim();
        if (!direct.isEmpty()) return direct;
        JSONArray output = result.optJSONArray("output");
        if (output == null) return "";
        StringBuilder answer = new StringBuilder();
        for (int i = 0; i < output.length(); i++) {
            JSONObject item = output.optJSONObject(i);
            if (item == null || !"message".equals(item.optString("type", ""))) continue;
            JSONArray parts = item.optJSONArray("content");
            if (parts == null) continue;
            for (int j = 0; j < parts.length(); j++) {
                JSONObject part = parts.optJSONObject(j);
                if (part != null && "output_text".equals(part.optString("type", "")))
                    answer.append(part.optString("text", ""));
            }
        }
        return answer.toString().trim();
    }

    private static String apiError(String raw, String credential) {
        String message = "Неизвестная ошибка";
        try {
            JSONObject root = new JSONObject(raw);
            JSONObject error = root.optJSONObject("error");
            if (error != null) message = error.optString("message", message);
            else message = root.optString("message", message);
        } catch (Exception ignored) {}
        if (credential != null && !credential.isEmpty()) message = message.replace(credential, "[redacted]");
        if (message.length() > 350) message = message.substring(0, 350);
        return message.replace("\n", " ").replace("\r", " ");
    }

    /** Discovers model IDs through a selected provider's fixed official HTTPS endpoint. */
    public java.util.List<String> discoverModels(String provider, String credential) throws Exception {
        if(OAuthSubscriptions.supports(provider)){
            if(subscriptions==null)throw new IllegalStateException("OAuth-транспорт не инициализирован");
            return subscriptions.discover(provider,credential);
        }

        if (credential == null || credential.trim().isEmpty())
            throw new IllegalStateException("Сначала сохраните API-ключ");
        String base = endpoint(provider);
        String modelsEndpoint = base.endsWith("/responses")
                ? base.substring(0, base.length() - "/responses".length()) + "/models"
                : base.substring(0, base.length() - "/chat/completions".length()) + "/models";
        HttpURLConnection connection = app.githubble.mobile.network.AiNetwork.open(modelsEndpoint);
        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Authorization", "Bearer " + credential.trim());
            connection.setRequestProperty("User-Agent", "GitHubble-AI-Workspace/1");
            int status = connection.getResponseCode();
            String response;
            try (InputStream input = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream()) {
                response = readLimited(input);
            }
            if (status < 200 || status >= 300)
                throw new IllegalStateException("Каталог моделей HTTP " + status + ": " + apiError(response, credential));
            JSONObject result = new JSONObject(response);
            JSONArray entries = result.optJSONArray("data");
            if (entries == null) entries = result.optJSONArray("models");
            if (entries == null) return java.util.Collections.emptyList();
            java.util.TreeSet<String> models = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (int i = 0; i < entries.length() && models.size() < 500; i++) {
                JSONObject item = entries.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id", "");
                if (id.isEmpty()) id = item.optString("name", "");
                if (id.startsWith("models/")) id = id.substring("models/".length());
                if (!id.isEmpty() && id.length() <= 160) models.add(id);
            }
            return new java.util.ArrayList<>(models);
        } finally {
            connection.disconnect();
        }
    }

    private static String readLimited(InputStream input) throws Exception {
        if (input == null) return "";
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[8192];
            int read, total = 0;
            while ((read = input.read(bytes)) != -1) {
                total += read;
                if (total > MAX_RESPONSE_BYTES)
                    throw new IllegalStateException("AI API вернул слишком большой ответ");
                output.write(bytes, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}



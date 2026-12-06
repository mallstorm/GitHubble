package app.githubble.mobile.agent;

import org.json.JSONArray;
import org.json.JSONObject;

/** One loop for native and compatible tools. Mutations are dispatched once and never auto-retried. */
public final class AgentLoop {
    public static final class Outcome {
        public final String answer;
        public final boolean budgetExhausted;
        Outcome(String answer, boolean exhausted) { this.answer=answer; budgetExhausted=exhausted; }
    }
    public interface Checkpoint { void save(JSONArray history); }
    public Outcome run(ModelTransport model, ToolBroker broker, TaskSession session, AgentBudget budget,
            String task, String context, JSONArray restored, Checkpoint checkpoint, java.util.function.IntConsumer onRound) throws Exception {
        return run(model,broker,session,budget,task,context,restored,checkpoint,onRound,null);
    }
    Outcome run(ModelTransport model, ToolBroker broker, TaskSession session, AgentBudget budget,
            String task, String context, JSONArray restored, Checkpoint checkpoint, java.util.function.IntConsumer onRound,
            AgentReplyLanguage language) throws Exception {
        String base=AgentContextBuilder.build(task,context,language);
        JSONArray history=new JSONArray(restored.toString());
        try {
            while (true) {
                session.check(); JSONArray schemas=broker.schemas();
                String compact=AgentContextBuilder.compact(history,28000);
                checkpoint.save(history);
                budget.round((base.length()+compact.length()+schemas.toString().length()+2)/3);
                onRound.accept(budget.rounds());
                ModelTransport.Turn turn;
                try {
                    turn=model.complete(base,schemas,history);
                }catch(app.githubble.mobile.network.ApiFailure error){
                    // An explicit context-size rejection has run no tool; retry once, not on
                    // a quota, auth or ambiguous transport failure. Keep the entire task and schemas.
                    if(!contextTooLarge(error)||history.length()==0)throw error;
                    JSONArray reduced=new JSONArray(AgentContextBuilder.compactNative(history,12000));
                    if(reduced.toString().length()>=history.toString().length())throw error;
                    session.check();
                    budget.round((base.length()+reduced.toString().length()+schemas.toString().length()+2)/3);
                    onRound.accept(budget.rounds());
                    turn=model.complete(base,schemas,reduced);
                }
                budget.output(turn.inputTokens,Math.max(turn.outputTokens,(turn.answer.length()+turn.calls.toString().length()+2)/3));
                session.check();
                if (turn.calls.length()==0) {
                    if (turn.answer.isBlank()) throw new IllegalStateException("Модель не вернула ответ");
                    if(language==null||!language.wrongOutput(turn.answer))return new Outcome(turn.answer,false);
                    if(turn.answer.length()>16000)return new Outcome(language.unavailable(),false);
                    // Translate text as a new no-tools call, under the same budget and account guard.
                    String request=language.rewritePrompt(turn.answer);
                    try {
                        budget.round((request.length()+2)/3);
                        onRound.accept(budget.rounds());
                        ModelTransport.Turn fixed=model.complete(request,new JSONArray(),new JSONArray());
                        budget.output(fixed.inputTokens,Math.max(fixed.outputTokens,(fixed.answer.length()+fixed.calls.toString().length()+2)/3));
                        session.check();
                        if(fixed.calls.length()==0&&!fixed.answer.isBlank()&&!language.wrongOutput(fixed.answer))
                            return new Outcome(fixed.answer,false);
                    }catch(java.util.concurrent.CancellationException | InterruptedException | SecurityException stopped){throw stopped;}
                    catch(Exception unavailable){session.check();}
                    return new Outcome(language.unavailable(),false);
                }
                // Reject the whole oversized batch before any operation. Every native call still gets a result.
                if (turn.calls.length()>AgentBudget.TOOLS_PER_TURN) {
                    JSONArray errors=new JSONArray();
                    for (int i=0;i<turn.calls.length();i++) {
                        JSONObject call=turn.calls.getJSONObject(i);
                        errors.put(new JSONObject().put("id",call.optString("id","call_"+i))
                            .put("error","At most 8 tools per response; this entire batch was NOT executed."));
                    }
                    history.put(new JSONObject().put("nativeResponse",turn.nativeResponse).put("results",errors));
                    checkpoint.save(history); continue;
                }
                JSONArray results=new JSONArray();
                for (int i=0;i<turn.calls.length();i++) {
                    session.check(); budget.tool();
                    JSONObject call=turn.calls.getJSONObject(i);
                    String name=call.getString("name"); JSONObject args=call.optJSONObject("args");
                    if (args==null) throw new IllegalArgumentException("Аргументы инструмента должны быть объектом");
                    JSONObject item=new JSONObject().put("id",call.optString("id","call_"+i)).put("name",name).put("args",args);
                    // Save the dispatch intent before executing. An interrupted mutation must be reconciled manually.
                    checkpoint.save(new JSONArray(history.toString()).put(new JSONObject()
                        .put("nativeResponse",turn.nativeResponse)
                        .put("results",new JSONArray(results.toString()))
                        .put("partialBatch",true)
                        .put("pendingCall",item)));
                    try {
                        String data=broker.execute(name,args);
                        item.put("data",data == null ? "" : data.length()>18000 ? data.substring(0,18000)+" [truncated]" : data);
                    } catch (ToolDenied denied) {
                        item.put("error",AgentLogRedactor.redact(denied.getMessage())).put("instruction",
                            "This tool is not available right now. Choose another way to reach the goal, or explain to the user what is missing; do not stop silently.");
                    } catch (java.util.concurrent.CancellationException | InterruptedException | SecurityException stop) { throw stop;
                    } catch (app.githubble.mobile.network.GitHubApiClient.MutationOutcomeUnknownException unknown) {
                        broker.markOutcomeUnknown(name);
                        item.put("error",AgentLogRedactor.redact(unknown.getMessage())).put("outcomeUnknown",true)
                            .put("instruction","GitHub did not confirm the mutation. Check actual state only; do not resend.");
                    } catch (Exception failed) {
                        item.put("error",AgentLogRedactor.redact(failed.getMessage())).put("instruction",
                            "Do not repeat a mutation. Inspect actual state before proposing recovery.");
                    }
                    results.put(item);
                    // Keep completed operations even if the remaining batch is cancelled or runs out of budget.
                    checkpoint.save(new JSONArray(history.toString()).put(new JSONObject()
                        .put("nativeResponse",turn.nativeResponse).put("results",new JSONArray(results.toString()))
                        .put("partialBatch",i+1<turn.calls.length())));
                }
                history.put(new JSONObject().put("nativeResponse",turn.nativeResponse).put("results",results));
                checkpoint.save(history);
            }
        } catch (AgentBudget.Exhausted exhausted) {
            return new Outcome(language==AgentReplyLanguage.EN?"The execution limit was reached. The task was saved. You can continue it.":exhausted.getMessage()+". Задача сохранена. Нажмите «Продолжить» или напишите «продолжай». Лимит запуска меняется в Настройки → Лимиты агента.",true);
        }
    }
    private static boolean contextTooLarge(app.githubble.mobile.network.ApiFailure error) {
        int status=error.getStatusCode();
        if(status!=400&&status!=413&&status!=422)return false;
        String m=String.valueOf(error.getMessage()).toLowerCase(java.util.Locale.ROOT);
        return m.contains("context length")||m.contains("context_length_exceeded")||
            m.contains("context window")||m.contains("input is too long")||m.contains("prompt is too long");
    }

}

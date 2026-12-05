package app.githubble.mobile.agent;

import org.json.JSONArray;
import org.json.JSONObject;

/** Compact, transport-independent task state. This is evidence, never authority to run tools. */
final class AgentResumeCheckpoint {
    private static final int MAX_CHARS=8400;
    private static final String[] RESULT_FIELDS={"sha","head_sha","commit","commit_sha","branch","run_id",
        "artifact_id","pull_number","number","changeSetId","changeset_id","checkpoint","state","status",
        "conclusion","action","reason","url","html_url","repository","path","accepted","verified","cancelled"};
    private AgentResumeCheckpoint(){}

    static String scope(String connection,String projectId,boolean github,boolean files){
        return PlainChatHistory.route(connection+"|"+projectId+"|"+github+"|"+files);
    }

    static String build(JSONObject task, JSONArray history, String scope, boolean includeGitHub){
        JSONObject summary=new JSONObject();
        JSONArray selected=new JSONArray(), unknown=new JSONArray();
        boolean sameScope=!scope.isEmpty()&&scope.equals(task.optString("continuationScope"));
        try {
            summary.put("task_id",task.optString("taskId"))
                .put("state",task.optString("state"))
                .put("requires_build",includeGitHub&&task.optBoolean("requireBuild"))
                .put("requires_apk",includeGitHub&&task.optBoolean("requireApk"));
            if(includeGitHub){
                copy(summary,task,"workingBranch","confirmedCommitSha","sourceCommitSha","pullNumber","artifactId");
                JSONObject ci=task.optJSONObject("ci");
                if(ci!=null){
                    JSONObject state=new JSONObject();copy(state,ci,"repository","branch","sha","state","runId","workflowId","retryAt");
                    JSONObject decision=ci.optJSONObject("decision");
                    if(decision!=null){JSONObject decisionView=new JSONObject();copy(decisionView,decision,"action","reason");state.put("decision",decisionView);}
                    summary.put("ci",state);
                }
            }
            int chars=summary.toString().length()+1024,total=0;
            java.util.LinkedHashSet<String> seenPending=new java.util.LinkedHashSet<>();
            for(int i=history.length()-1;i>=0;i--){
                JSONObject entry=history.optJSONObject(i);if(entry==null)continue;
                JSONObject pending=entry.optJSONObject("pendingCall");
                if(pending!=null&&sameScope&&scope.equals(entry.optString("scope"))&&unknown.length()<8&&seenPending.add(pending.optString("name"))){
                    unknown.put(new JSONObject().put("tool",safe(pending.optString("name"),100)).put("state","UNKNOWN"));
                }
                JSONArray results=entry.optJSONArray("results");
                if(results==null)continue;
                boolean scoped=sameScope&&scope.equals(entry.optString("scope"));
                for(int j=results.length()-1;j>=0;j--){
                    JSONObject result=results.optJSONObject(j);if(result==null)continue;
                    total++;
                    if(!scoped||selected.length()>=24)continue;
                    JSONObject record=new JSONObject().put("tool",safe(result.optString("name"),100))
                        .put("state",result.optBoolean("outcomeUnknown")?"UNKNOWN":result.has("error")?"ERROR":"RETURNED");
                    if(result.has("error"))record.put("error",safe(result.optString("error"),320));
                    String data=result.optString("data");
                    try{
                        JSONObject parsed=new JSONObject(data),facts=new JSONObject();
                        copy(facts,parsed,RESULT_FIELDS);
                        if(facts.length()!=0)record.put("facts",facts);
                        else if(!data.isBlank())record.put("note","Result saved in local journal; read again if needed.");
                    }catch(org.json.JSONException notStructured){
                        if(!data.isBlank())record.put("note","Non-structured result saved locally; read again if needed.");
                    }
                    int len=record.toString().length()+1;
                    if(chars+len<=MAX_CHARS){selected.put(record);chars+=len;}
                }
            }
            summary.put("latest_results_first",selected).put("unknown_outcomes",unknown)
                .put("older_or_unshared_results",Math.max(0,total-selected.length()));
            return summary.toString();
        }catch(org.json.JSONException bad){throw new IllegalStateException(bad);}
    }

    private static void copy(JSONObject to,JSONObject from,String... keys)throws org.json.JSONException{
        for(String key:keys){
            Object value=from.opt(key);
            if(value instanceof String)to.put(key,safe((String)value,320));
            else if(value instanceof Number||value instanceof Boolean)to.put(key,value);
        }
    }

    private static String safe(String value,int max){
        String redacted=AgentLogRedactor.redact(value);
        return redacted.length()<=max?redacted:redacted.substring(0,max)+" …";
    }
}

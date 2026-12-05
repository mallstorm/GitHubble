package app.githubble.mobile.agent;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class AgentResumeCheckpointTest {
    @Test public void preservesNativeFactsAndDropsInputsAcrossConnections() throws Exception{
        String route=AgentResumeCheckpoint.scope("api-a","one",true,false);
        String other=AgentResumeCheckpoint.scope("api-b","one",true,false);
        JSONObject task=new JSONObject().put("taskId","same-task").put("continuationScope",route)
            .put("workingBranch","hubble/branch").put("confirmedCommitSha","a".repeat(40)).put("requireApk",true)
            .put("ci",new JSONObject().put("runId",725).put("state","TRACKING").put("sha","a".repeat(40)));
        JSONArray history=new JSONArray().put(new JSONObject().put("scope",route)
            .put("pendingCall",new JSONObject().put("name","create_pull_request").put("args",new JSONObject().put("secret","should-not-appear")))
            .put("results",new JSONArray().put(new JSONObject().put("name","publish_workspace")
                .put("args",new JSONObject().put("content","private file body"))
                .put("data",new JSONObject().put("sha","b".repeat(40)).put("state","CONFIRMED").toString()))));
        String own=AgentResumeCheckpoint.build(task,history,route,true);
        assertTrue(own.contains("same-task"));assertTrue(own.contains("725"));assertTrue(own.contains("CONFIRMED"));
        assertTrue(own.contains("UNKNOWN"));assertFalse(own.contains("private file body"));assertFalse(own.contains("should-not-appear"));
        String switched=AgentResumeCheckpoint.build(task,history,other,true);
        assertTrue(switched.contains("725"));assertFalse(switched.contains("CONFIRMED"));assertFalse(switched.contains("create_pull_request"));
        assertFalse(AgentResumeCheckpoint.build(task,history,other,false).contains("725"));
    }

    @Test public void checkpointStaysBoundedAndKeepsRecentIds() throws Exception{
        String scope=AgentResumeCheckpoint.scope("https-api","p",true,true);
        JSONObject task=new JSONObject().put("taskId","task").put("continuationScope",scope);
        JSONArray history=new JSONArray();
        for(int i=0;i<100;i++)history.put(new JSONObject().put("scope",scope).put("results",new JSONArray()
            .put(new JSONObject().put("name","result-"+i)
                .put("data",new JSONObject().put("run_id",i).put("reason","long ".repeat(200)).toString()))));
        String compact=AgentResumeCheckpoint.build(task,history,scope,true);
        assertTrue(compact.length()<10000);assertTrue(compact.contains("result-99"));
        assertFalse(compact.contains("\"result-0\""));assertTrue(new JSONObject(compact).getInt("older_or_unshared_results")>0);
    }
}

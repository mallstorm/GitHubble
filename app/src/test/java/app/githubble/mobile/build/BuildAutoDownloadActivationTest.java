package app.githubble.mobile.build;

import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class BuildAutoDownloadActivationTest {
    private static final long ACTIVATION=Instant.parse("2026-12-14T04:00:00Z").toEpochMilli();
    private static final String BEFORE="2026-12-14T03:55:00Z";
    private static final String AFTER="2026-12-14T04:05:00Z";

    private static JSONObject artifact(long id,String name)throws Exception {
        return new JSONObject().put("id",id).put("size_in_bytes",1000).put("name",name);
    }

    private static JSONObject run(long id,String date,JSONObject... items)throws Exception {
        JSONArray artifacts=new JSONArray();
        for(JSONObject item:items)artifacts.put(item);
        return new JSONObject().put("id",id).put("status","completed").put("conclusion","success")
                .put("updated_at",date).put("artifacts",artifacts);
    }

    @Test public void reconnectSelectsOneLatestSuccessfulApk()throws Exception {
        JSONArray runs=new JSONArray().put(run(43,AFTER,artifact(99,"Debug APK"),
                artifact(100,"Signed APK"),artifact(101,"Build diagnostics")))
                .put(run(42,AFTER,artifact(102,"Release APK"))).put(run(41,BEFORE,artifact(103,"Release APK")));
        JSONObject chosen=BuildAutoDownloadPolicy.latestAutomaticArtifact(runs,ACTIVATION,0);
        assertNotNull(chosen);
        assertEquals(43,chosen.getLong("owning_run"));
        assertEquals(100,chosen.getLong("id"));
    }

    @Test public void completedBeforeOptInAndBadTimestampAreNotBackfilled()throws Exception {
        for(String date:new String[]{BEFORE,""}){
            JSONArray runs=new JSONArray().put(run(43,date,artifact(101,"Release APK")));
            assertNull(BuildAutoDownloadPolicy.latestAutomaticArtifact(runs,ACTIVATION,0));
        }
    }

    @Test public void newCompletionIsNotLostOnFirstScan()throws Exception {
        JSONArray runs=new JSONArray().put(run(43,AFTER,artifact(101,"Polygon-Core-727309-arm64-v8a-APK")));
        assertNotNull(BuildAutoDownloadPolicy.latestAutomaticArtifact(runs,ACTIVATION,0));
        assertNull(BuildAutoDownloadPolicy.latestAutomaticArtifact(runs,0,0));
    }

    @Test public void noFallbackWhileNewestArtifactsAppearOrAreNotApks()throws Exception {
        JSONArray runs=new JSONArray().put(run(43,AFTER,artifact(100,"Android diagnostics")))
                .put(run(42,AFTER,artifact(99,"Signed APK")));
        assertNull(BuildAutoDownloadPolicy.latestAutomaticArtifact(runs,ACTIVATION,0));
    }

    @Test public void ignoresExpiredArchivesAndFailedRuns()throws Exception {
        JSONArray runs=new JSONArray().put(run(45,AFTER,artifact(107,"APK")).put("conclusion","failure"))
                .put(run(44,AFTER,artifact(106,"Signed APK").put("expired",true),artifact(105,"APK-release")));
        JSONObject chosen=BuildAutoDownloadPolicy.latestAutomaticArtifact(runs,ACTIVATION,0);
        assertNotNull(chosen);
        assertEquals(105,chosen.getLong("id"));
    }

    @Test public void completedRunsDoNotRequeueOrFallBack()throws Exception {
        JSONArray runs=new JSONArray().put(run(43,AFTER,artifact(100,"Signed APK")))
                .put(run(42,AFTER,artifact(99,"Signed APK")));
        assertNull(BuildAutoDownloadPolicy.latestAutomaticArtifact(runs,ACTIVATION,43));
    }

    @Test public void retryHonorsDelayAndCeilingWithoutBlockingNewerRun() {
        assertFalse(BuildAutoDownloadPolicy.mayAttempt(43,43,1,200,199));
        assertTrue(BuildAutoDownloadPolicy.mayAttempt(43,43,1,200,200));
        assertFalse(BuildAutoDownloadPolicy.mayAttempt(43,43,3,0,300));
        assertTrue(BuildAutoDownloadPolicy.mayAttempt(44,43,3,300,200));
    }
}

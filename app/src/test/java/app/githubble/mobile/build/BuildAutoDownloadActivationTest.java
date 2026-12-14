package app.githubble.mobile.build;

import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class BuildAutoDownloadActivationTest {
    private static final long ACTIVATION=Instant.parse("2026-12-14T04:00:00Z").toEpochMilli();

    private static JSONObject run(long id,String date,String event) throws Exception {
        return new JSONObject().put("id",id).put("status","completed").put("conclusion","success")
                .put("updated_at",date).put("event",event)
                .put("artifacts",new JSONArray().put(new JSONObject().put("id",id+100)
                        .put("size_in_bytes",1000).put("name","Signed APK")));
    }

    @Test public void newCompletionIsNotLostInSnapshot() throws Exception {
        var snapshot=new JSONArray()
                .put(run(43,"2026-12-14T04:05:00Z","push"))
                .put(run(42,"2026-12-14T03:55:00Z","push"));
        var eligible=BuildAutoDownloadPolicy.eligible(snapshot,43,ACTIVATION);
        assertEquals(1,eligible.size());
        assertEquals(43,eligible.get(0).getLong("owning_run"));
    }

    @Test public void olderRunIdCanFinishLater() throws Exception {
        var snapshot=new JSONArray().put(run(40,"2026-12-14T04:15:00Z","push"));
        assertEquals(1,BuildAutoDownloadPolicy.eligible(snapshot,43,ACTIVATION).size());
    }

    @Test public void badDateAndPreviousRunsAreNotBackfilled() throws Exception {
        var snapshot=new JSONArray()
                .put(run(43,"", "push"))
                .put(run(42,"2026-12-14T03:55:00Z","push"));
        assertTrue(BuildAutoDownloadPolicy.eligible(snapshot,43,ACTIVATION).isEmpty());
        assertTrue(BuildAutoDownloadPolicy.eligible(snapshot,43).isEmpty());
    }
}

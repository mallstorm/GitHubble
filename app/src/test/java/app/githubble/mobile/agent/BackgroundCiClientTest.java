package app.githubble.mobile.agent;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class BackgroundCiClientTest {
    private JSONObject ci() throws Exception {
        return new JSONObject().put("repository","Mallstorm/GitHubble").put("branch","hubble/branch")
            .put("sha","a".repeat(40)).put("runId",77L).put("state","TRACKING").put("token","never_send");
    }
    @Test public void onlyExactMetadataCrossesBoundary() throws Exception {
        JSONObject pin=BackgroundCiClient.pin("thread_42",ci());
        assertEquals(5,pin.length());
        assertEquals("thread_42_77",pin.getString("task_id"));
        assertFalse(pin.has("token"));
        BackgroundCiClient.verifyPin(pin,new JSONObject(pin.toString()).put("repository","mallstorm/githubble"));
        try {
            BackgroundCiClient.verifyPin(pin,new JSONObject(pin.toString()).put("run_id",78L));
            fail("Accepted another run");
        } catch(java.io.IOException expected) {}
    }
    @Test public void willNotSendAmbiguousRun() throws Exception {
        try {
            BackgroundCiClient.pin("thread_42",ci().put("state","UNKNOWN"));
            fail("Accepted unknown pending dispatch");
        } catch(IllegalArgumentException expected) {}
    }
    @Test public void publicTlsOriginOnlyNoUserInfoOrPath() {
        assertEquals("https://runner.example.com",BackgroundCiClient.origin(" https://runner.example.com/ "));
        for(String bad:new String[]{"http://runner.example.com","https://user@runner.example.com", "https://runner.example.com/url",
                                   "https://runner.example.com?q=a", "https://runner.example.com#piece", "//runner.example.com"}) {
            try {
                BackgroundCiClient.origin(bad);
                fail(bad);
            } catch(IllegalArgumentException expected) {}
        }
    }
}

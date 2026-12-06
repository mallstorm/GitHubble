package app.githubble.mobile.agent;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlainChatHistoryTest {
    @Test public void preservesOnlyOrdinaryTurnsOnSameConnection() throws Exception {
        String selected=PlainChatHistory.route("one"), other=PlainChatHistory.route("two");
        JSONArray all=new JSONArray()
            .put(new JSONObject().put("role","agent").put("body","old tool reply"))
            .put(new JSONObject().put("role","agent").put("body","other API reply").put("plainChatRoute",other))
            .put(new JSONObject().put("role","user").put("body","hello").put("plainChatRoute",selected))
            .put(new JSONObject().put("role","agent").put("body","hi").put("plainChatRoute",selected))
            .put(new JSONObject().put("role","user").put("body","continue").put("plainChatRoute",selected));
        JSONArray approved=PlainChatHistory.scopedTurns(all,selected);
        assertEquals(3,approved.length());
        assertEquals("hello",approved.getJSONObject(0).getString("body"));
        assertEquals("continue",approved.getJSONObject(2).getString("body"));
        assertFalse(approved.getJSONObject(0).has("plainChatRoute"));
    }
}

package app.githubble.mobile.agent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;

/** Keeps ordinary chat multi-turn without replaying older unclassified/project-derived data. */
public final class PlainChatHistory {
    private PlainChatHistory() {}
    public static String route(String connection) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(connection.getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.NoSuchAlgorithmException e){ throw new IllegalStateException(e); }
    }
    static JSONArray current(String message) {
        try { return new JSONArray().put(new JSONObject().put("role","user").put("body",message)); }
        catch(org.json.JSONException e){ throw new IllegalStateException(e); }
    }
    static JSONArray scopedTurns(JSONArray transcript,String route) {
        JSONArray result=new JSONArray();
        try {
            for(int i=Math.max(0,transcript.length()-24);i<transcript.length();i++){
                JSONObject turn=transcript.optJSONObject(i);
                if(turn==null||route.isEmpty()||!route.equals(turn.optString("plainChatRoute")))continue;
                String role=turn.optString("role");
                if("user".equals(role)||"agent".equals(role))
                    result.put(new JSONObject().put("role",role).put("body",turn.optString("body")));
            }
        } catch(org.json.JSONException e){ throw new IllegalStateException(e); }
        return result;
    }
}

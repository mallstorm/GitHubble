package app.githubble.mobile.repository;

import org.json.JSONArray;
import org.json.JSONObject;

/** GitHub's Issues API mixes Issues and Pull Requests. Keep raw page size for pagination. */
public final class RepositoryIssuePage {
    private RepositoryIssuePage() {}
    public static JSONArray onlyIssues(JSONArray page) {
        JSONArray issues=new JSONArray();
        for(int i=0;i<page.length();i++){
            JSONObject row=page.optJSONObject(i);
            if(row!=null&&!row.has("pull_request"))issues.put(row);
        }
        return issues;
    }
}

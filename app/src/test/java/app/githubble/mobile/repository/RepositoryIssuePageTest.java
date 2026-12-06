package app.githubble.mobile.repository;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RepositoryIssuePageTest {
    @Test public void filtersPullRequestsWithoutDiscardingRawPagination() throws Exception {
        JSONArray first=new JSONArray();
        for(int i=1;i<=50;i++) first.put(new JSONObject().put("number",i).put("pull_request",new JSONObject()));
        assertEquals(0,RepositoryIssuePage.onlyIssues(first).length());
        assertEquals(50,first.length());
        JSONArray next=new JSONArray().put(new JSONObject().put("number",51));
        assertEquals(51,RepositoryIssuePage.onlyIssues(next).getJSONObject(0).getInt("number"));
    }
}

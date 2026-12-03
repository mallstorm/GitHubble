package app.githubble.mobile.activity;

import app.githubble.mobile.auth.GitHubAccountStore;
import app.githubble.mobile.network.GitHubApiClient;
import app.githubble.mobile.security.SecureStore;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Recent events of the saved accounts that are not the foreground one: latest commits of their most
 * recently pushed repositories and their open issues / pull requests. Each event carries "account".
 */
public final class MultiAccountFeed {
    private MultiAccountFeed() {}

    public static final class Result {
        public final List<JSONObject> events = new ArrayList<>();
        public final List<String> needLogin = new ArrayList<>();
        public final List<String> failed = new ArrayList<>();
    }

    public static Result loadOthers(GitHubAccountStore store, SecureStore secure) {
        Result result = new Result();
        for (GitHubAccountStore.Account account : store.listAccounts()) {
            if (account.active) continue;
            if (!store.tokenUsable(account.id)) { result.needLogin.add("@" + account.login); continue; }
            try {
                String token = store.tokenForAccount(account.id);
                if (token.isEmpty()) { result.needLogin.add("@" + account.login); continue; }
                load(new GitHubApiClient(secure, null, token), account.login, result.events);
            } catch (Exception error) {
                result.failed.add("@" + account.login);
            }
        }
        return result;
    }

    private static void load(GitHubApiClient api, String login, List<JSONObject> out) throws Exception {
        JSONArray repos = api.getArray("https://api.github.com/user/repos?sort=pushed&per_page=6"
                + "&affiliation=owner,collaborator,organization_member");
        for (int i = 0; i < Math.min(4, repos.length()); i++) {
            JSONObject repo = repos.optJSONObject(i);
            if (repo == null) continue;
            String full = repo.optString("full_name", "");
            if (full.isEmpty()) continue;
            try {
                JSONArray commits = api.getArray("https://api.github.com/repos/" + full + "/commits?per_page=3");
                for (int j = 0; j < commits.length(); j++) {
                    JSONObject c = commits.optJSONObject(j);
                    if (c == null) continue;
                    JSONObject details = c.optJSONObject("commit");
                    if (details == null) continue;
                    String message = details.optString("message", "");
                    int nl = message.indexOf('\n');
                    JSONObject person = details.optJSONObject("author");
                    JSONObject actor = c.optJSONObject("author");
                    JSONObject item = new JSONObject();
                    item.put("repo", full).put("kind", "Commit").put("event_type", "CommitEvent")
                            .put("sha", c.optString("sha", ""))
                            .put("event_id", "commit:" + full + ":" + c.optString("sha", ""))
                            .put("title", (nl >= 0 ? message.substring(0, nl) : message).trim())
                            .put("summary", nl >= 0 ? message.substring(nl + 1).trim() : "")
                            .put("author", actor == null ? (person == null ? "" : person.optString("name", ""))
                                    : actor.optString("login", ""))
                            .put("updated_at", person == null ? "" : person.optString("date", ""))
                            .put("account", login);
                    out.add(item);
                }
            } catch (Exception ignored) { }
        }
        try {
            JSONArray issues = api.getArray("https://api.github.com/issues?filter=all&state=open&sort=updated&per_page=20");
            for (int i = 0; i < issues.length(); i++) {
                JSONObject s = issues.optJSONObject(i);
                if (s == null) continue;
                String url = s.optString("repository_url", "");
                int cut = url.indexOf("/repos/");
                String full = cut >= 0 ? url.substring(cut + 7) : "";
                boolean pr = s.has("pull_request");
                JSONObject user = s.optJSONObject("user");
                out.add(new JSONObject().put("repo", full).put("kind", pr ? "PullRequest" : "Issue")
                        .put("title", s.optString("title", pr ? "Pull Request" : "Issue"))
                        .put("number", s.optInt("number")).put("updated_at", s.optString("updated_at", ""))
                        .put("author", user == null ? "" : user.optString("login", ""))
                        .put("event_id", "item:" + full + "#" + s.optInt("number") + ":" + login)
                        .put("account", login));
            }
        } catch (Exception ignored) { }
    }
}

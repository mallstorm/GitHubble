package app.githubble.mobile.repository;

import app.githubble.mobile.network.GitHubApiClient;
import app.githubble.mobile.network.GitHubGraphQlClient;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Everyday Issue and Pull Request actions: state, lock, comments, reviewers, draft, auto-merge, review threads. */
public final class IssueActions {
    private IssueActions() {}

    /** GitHub lock_reason values in the order the screen lists them; the first means "no reason". */
    public static final String[] LOCK_REASONS = {"", "off-topic", "too heated", "resolved", "spam"};
    public static final String[] MERGE_METHODS = {"SQUASH", "MERGE", "REBASE"};

    private static String issue(String repo, int number) {
        if (number <= 0) throw new IllegalArgumentException("Неверный номер");
        return Gh.repo(repo) + "/issues/" + number;
    }

    /** Opens or closes an Issue or a Pull Request (without merging). {@code reason}: completed, not_planned or empty. */
    public static void setState(GitHubApiClient api, String repo, int number, boolean open, String reason) throws Exception {
        JSONObject body = new JSONObject().put("state", open ? "open" : "closed");
        if (!open && reason != null && !reason.isEmpty()) body.put("state_reason", reason);
        api.patchJson(issue(repo, number), body);
    }

    public static void lock(GitHubApiClient api, String repo, int number, String reason) throws Exception {
        api.put(issue(repo, number) + "/lock", reason == null || reason.isEmpty() ? null : new JSONObject().put("lock_reason", reason));
    }

    public static void unlock(GitHubApiClient api, String repo, int number) throws Exception { api.delete(issue(repo, number) + "/lock"); }

    public static void editComment(GitHubApiClient api, String repo, long id, String body) throws Exception {
        if (id <= 0) throw new IllegalArgumentException("Комментарий не найден");
        api.patchJson(Gh.repo(repo) + "/issues/comments/" + id, new JSONObject().put("body", body));
    }

    public static void deleteComment(GitHubApiClient api, String repo, long id) throws Exception {
        if (id <= 0) throw new IllegalArgumentException("Комментарий не найден");
        try { api.delete(Gh.repo(repo) + "/issues/comments/" + id); } catch (GitHubApiClient.ApiException e) { if (e.statusCode != 404) throw e; }
    }

    /** Splits "a, @b  c" into valid GitHub logins. */
    public static List<String> logins(String raw) {
        List<String> out = new ArrayList<>();
        for (String part : String.valueOf(raw).split("[,\\s]+")) {
            String name = part.startsWith("@") ? part.substring(1) : part;
            if (name.isEmpty()) continue;
            if (!name.matches("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})")) throw new IllegalArgumentException("Неверный логин: " + name);
            if (!out.contains(name)) out.add(name);
        }
        if (out.isEmpty()) throw new IllegalArgumentException("Укажите хотя бы один логин");
        return out;
    }

    public static void requestReviewers(GitHubApiClient api, String repo, int number, List<String> reviewers) throws Exception {
        JSONArray list = new JSONArray();
        for (String name : reviewers) list.put(name);
        api.postJson(Gh.repo(repo) + "/pulls/" + number + "/requested_reviewers", new JSONObject().put("reviewers", list), true);
    }

    /** Merges the base branch into the Pull Request branch. */
    public static void updateBranch(GitHubApiClient api, String repo, int number) throws Exception {
        api.putJson(Gh.repo(repo) + "/pulls/" + number + "/update-branch", new JSONObject());
    }

    private static JSONObject mutate(GitHubApiClient api, String query, String nodeId, String extra) throws Exception {
        if (nodeId == null || nodeId.isEmpty()) throw new IllegalArgumentException("Не удалось определить идентификатор Pull Request");
        JSONObject vars = new JSONObject().put("id", nodeId);
        if (extra != null) vars.put("method", extra);
        return new GitHubGraphQlClient(api).execute(query, vars);
    }

    /** {@code draft=false} marks the Pull Request ready for review; {@code true} converts it back to a draft. */
    public static void setDraft(GitHubApiClient api, String nodeId, boolean draft) throws Exception {
        mutate(api, draft
            ? "mutation($id:ID!){convertPullRequestToDraft(input:{pullRequestId:$id}){pullRequest{id}}}"
            : "mutation($id:ID!){markPullRequestReadyForReview(input:{pullRequestId:$id}){pullRequest{id}}}", nodeId, null);
    }

    public static void autoMerge(GitHubApiClient api, String nodeId, boolean enable, String method) throws Exception {
        if (!enable) { mutate(api, "mutation($id:ID!){disablePullRequestAutoMerge(input:{pullRequestId:$id}){pullRequest{id}}}", nodeId, null); return; }
        String m = "MERGE".equals(method) || "REBASE".equals(method) ? method : "SQUASH";
        mutate(api, "mutation($id:ID!,$method:PullRequestMergeMethod!){enablePullRequestAutoMerge(input:{pullRequestId:$id,mergeMethod:$method}){pullRequest{id}}}", nodeId, m);
    }

    public static final class Thread {
        public final String id, path, author, body; public final int line; public final long commentId; public final boolean resolved, outdated;
        Thread(String id, String path, int line, boolean resolved, boolean outdated, String author, String body, long commentId) {
            this.id = id; this.path = path; this.line = line; this.resolved = resolved; this.outdated = outdated; this.author = author; this.body = body; this.commentId = commentId;
        }
    }

    public static List<Thread> threads(GitHubApiClient api, String repo, int number) throws Exception {
        String[] parts = RepoSecrets.checkRepo(repo).split("/");
        JSONObject vars = new JSONObject().put("o", parts[0]).put("n", parts[1]).put("num", number);
        JSONObject data = new GitHubGraphQlClient(api).execute(
            "query($o:String!,$n:String!,$num:Int!){repository(owner:$o,name:$n){pullRequest(number:$num){reviewThreads(first:50){nodes{id isResolved isOutdated path line comments(first:1){nodes{databaseId body author{login}}}}}}}}", vars);
        List<Thread> out = new ArrayList<>();
        JSONObject repository = data.optJSONObject("repository");
        JSONObject pull = repository == null ? null : repository.optJSONObject("pullRequest");
        JSONObject threads = pull == null ? null : pull.optJSONObject("reviewThreads");
        JSONArray nodes = threads == null ? null : threads.optJSONArray("nodes");
        if (nodes == null) return out;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject t = nodes.optJSONObject(i);
            if (t == null) continue;
            JSONObject first = null;
            JSONObject comments = t.optJSONObject("comments");
            JSONArray list = comments == null ? null : comments.optJSONArray("nodes");
            if (list != null && list.length() > 0) first = list.optJSONObject(0);
            JSONObject author = first == null ? null : first.optJSONObject("author");
            String body = first == null ? "" : first.optString("body", "");
            if (body.length() > 400) body = body.substring(0, 400) + "…";
            out.add(new Thread(t.optString("id"), t.optString("path"), t.isNull("line") ? 0 : t.optInt("line"), t.optBoolean("isResolved"), t.optBoolean("isOutdated"),
                author == null ? "GitHub" : author.optString("login", "GitHub"), body, first == null ? 0 : first.optLong("databaseId")));
        }
        return out;
    }

    public static void resolveThread(GitHubApiClient api, String threadId, boolean resolve) throws Exception {
        mutate(api, resolve
            ? "mutation($id:ID!){resolveReviewThread(input:{threadId:$id}){thread{id}}}"
            : "mutation($id:ID!){unresolveReviewThread(input:{threadId:$id}){thread{id}}}", threadId, null);
    }

    public static void replyToThread(GitHubApiClient api, String repo, int number, long commentId, String body) throws Exception {
        if (commentId <= 0) throw new IllegalArgumentException("Не удалось определить комментарий для ответа");
        api.postJson(Gh.repo(repo) + "/pulls/" + number + "/comments/" + commentId + "/replies", new JSONObject().put("body", body), true);
    }
}

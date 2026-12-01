package app.githubble.mobile;

import android.widget.LinearLayout;
import app.githubble.mobile.network.GitHubApiClient;
import app.githubble.mobile.repository.Gh;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Repository participation: watching, languages, community profile, contributors and stargazers. */
final class RepoInfoTools {
    private final MainActivity a;
    private final SettingsKit k;

    RepoInfoTools(MainActivity activity) { this.a = activity; this.k = new SettingsKit(activity); }

    private LinearLayout section(String title) {
        a.sectionTitle(title, null);
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        a.content.addView(box);
        return box;
    }

    private <T> void into(LinearLayout box, String permission, SettingsKit.Loader<T> loader, SettingsKit.Show<T> shown) {
        final long generation = a.screenGeneration.get();
        final LinearLayout host = a.content;
        a.io.execute(() -> {
            try {
                final T value = loader.load();
                a.runOnUiThread(() -> { if (generation == a.screenGeneration.get() && host == a.content) shown.show(value); });
            } catch (Exception error) {
                final String text = Gh.explain(error, permission);
                a.runOnUiThread(() -> { if (generation == a.screenGeneration.get() && host == a.content) k.line(box, text, 12, false, 0xFFC34F48); });
            }
        });
    }

    void info(String full) {
        a.setCurrentScreen(() -> info(full));
        a.shell("О репозитории", true);
        a.repoSectionHeader(full, "О репозитории", "Участие, языки, люди", R.drawable.ic_repository);
        final LinearLayout watchBox = a.isSignedIn() ? section("Уведомления о репозитории") : null;
        final LinearLayout langBox = section("Языки");
        final LinearLayout communityBox = section("Профиль сообщества");
        final LinearLayout peopleBox = section("Участники");
        final LinearLayout starBox = section("Поставили звезду");
        final LinearLayout runnerBox = a.isSignedIn() ? section("Self-hosted runners") : null;
        if (watchBox != null) into(watchBox, "Watching", () -> watchState(full), state -> {
            k.line(watchBox, "all".equals(state) ? "Вы следите за всеми событиями." : "ignored".equals(state) ? "Уведомления отключены." : "Уведомления только о том, где вы участвуете или вас упомянули.", 13, false, a.TEXT);
            LinearLayout row = k.buttons(watchBox);
            k.small(row, "За всем", () -> setWatch(full, true, false));
            k.small(row, "По умолчанию", () -> k.run("Watching", "Подписка сброшена", () -> info(full), () -> a.api.delete(Gh.repo(full) + "/subscription")));
            k.small(row, "Игнорировать", () -> setWatch(full, false, true));
        });
        into(langBox, "Metadata", () -> a.api.getJson(Gh.repo(full) + "/languages"), langs -> {
            long total = 0; List<String> names = new ArrayList<>();
            java.util.Iterator<String> it = langs.keys();
            while (it.hasNext()) { String n = it.next(); names.add(n); total += langs.optLong(n); }
            names.sort((x, y) -> Long.compare(langs.optLong(y), langs.optLong(x)));
            if (names.isEmpty() || total == 0) k.line(langBox, "Языки не определены.", 13, false, a.MUTED);
            for (int i = 0; i < Math.min(8, names.size()); i++)
                k.line(langBox, names.get(i) + " · " + String.format(java.util.Locale.US, "%.1f%%", 100.0 * langs.optLong(names.get(i)) / total), 13, false, a.TEXT);
        });
        into(communityBox, "Metadata", () -> a.api.getJson(Gh.repo(full) + "/community/profile"), c -> {
            k.line(communityBox, "Заполненность: " + c.optInt("health_percentage") + "%", 14, true, a.TEXT);
            JSONObject files = c.optJSONObject("files");
            String[][] items = {{"readme", "README"}, {"license", "Лицензия"}, {"contributing", "CONTRIBUTING"}, {"code_of_conduct", "Кодекс поведения"}, {"issue_template", "Шаблон Issue"}, {"pull_request_template", "Шаблон PR"}};
            for (String[] it : items) k.line(communityBox, (files != null && !files.isNull(it[0]) ? "✓ " : "✗ ") + it[1], 13, false, files != null && !files.isNull(it[0]) ? a.TEXT : a.MUTED);
        });
        into(peopleBox, "Metadata", () -> people(a.api, Gh.repo(full) + "/contributors?per_page=30"), list -> fill(peopleBox, list, "Участников нет.", true));
        if (runnerBox != null) into(runnerBox, "Administration", () -> a.api.getJsonFresh(Gh.repo(full) + "/actions/runners?per_page=50"), data -> {
            JSONArray list = data.optJSONArray("runners");
            if (list == null || list.length() == 0) k.line(runnerBox, "Собственных раннеров нет.", 13, false, a.MUTED);
            else for (int i = 0; i < list.length(); i++) {
                final JSONObject r = list.optJSONObject(i);
                if (r == null) continue;
                LinearLayout row = k.entry();
                k.line(row, r.optString("name") + " · " + r.optString("status") + (r.optBoolean("busy") ? " · занят" : ""), 14, true, a.TEXT);
                k.line(row, r.optString("os"), 12, false, a.MUTED);
                final android.widget.Button del = k.small(k.buttons(row), "Удалить", () -> k.confirm("Удалить раннер?", r.optString("name"), "Удалить",
                    () -> k.run("Administration", "Раннер удалён", () -> info(full), () -> a.api.delete(Gh.repo(full) + "/actions/runners/" + r.optLong("id")))));
                del.setTextColor(0xFFC34F48);
                runnerBox.addView(row);
            }
        });
        into(starBox, "Metadata", () -> people(a.api, Gh.repo(full) + "/stargazers?per_page=30"), list -> fill(starBox, list, "Звёзд пока нет.", false));
    }

    private static String watchState(String full, GitHubApiClient api) throws Exception {
        try {
            JSONObject s = api.getJsonFresh(Gh.repo(full) + "/subscription");
            return s.optBoolean("ignored") ? "ignored" : s.optBoolean("subscribed") ? "all" : "default";
        } catch (GitHubApiClient.ApiException e) { if (e.statusCode == 404) return "default"; throw e; }
    }

    private String watchState(String full) throws Exception { return watchState(full, a.api); }

    private void setWatch(String full, boolean subscribed, boolean ignored) {
        k.run("Watching", "Подписка изменена", () -> info(full), () -> a.api.putJson(Gh.repo(full) + "/subscription", new JSONObject().put("subscribed", subscribed).put("ignored", ignored)));
    }

    private static List<String[]> people(GitHubApiClient api, String url) throws Exception {
        List<String[]> out = new ArrayList<>();
        JSONArray array = Gh.array(api, url);
        for (int i = 0; i < array.length(); i++) {
            JSONObject u = array.optJSONObject(i);
            if (u == null || u.optString("login").isEmpty()) continue;
            out.add(new String[]{u.optString("login"), u.has("contributions") ? String.valueOf(u.optInt("contributions")) : ""});
        }
        return out;
    }

    private void fill(LinearLayout box, List<String[]> list, String empty, boolean counts) {
        if (list.isEmpty()) { k.line(box, empty, 13, false, a.MUTED); return; }
        for (String[] p : list) {
            LinearLayout row = k.entry();
            k.line(row, "@" + p[0] + (counts && !p[1].isEmpty() ? " · коммитов " + p[1] : ""), 14, true, a.TEXT);
            row.setOnClickListener(v -> a.openProfile(p[0]));
            box.addView(row);
        }
    }
}

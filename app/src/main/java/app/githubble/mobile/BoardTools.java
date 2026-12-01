package app.githubble.mobile;

import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import app.githubble.mobile.network.GitHubGraphQlClient;
import app.githubble.mobile.repository.Gh;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Projects v2 boards, organizations, new Discussions, Packages and Codespaces. */
final class BoardTools {
    private final MainActivity a;
    private final SettingsKit k;

    BoardTools(MainActivity activity) { this.a = activity; this.k = new SettingsKit(activity); }

    private static String s(JSONObject o, String key) { return o == null || o.isNull(key) ? "" : o.optString(key, ""); }

    private static String enc(String raw) throws Exception { return URLEncoder.encode(raw, "UTF-8").replace("+", "%20"); }

    private LinearLayout section(String title) {
        a.sectionTitle(title, null);
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        a.content.addView(box);
        return box;
    }

    private boolean begin(String title, Runnable self) {
        a.setCurrentScreen(self);
        a.shell(title, true);
        if (!a.isSignedIn()) { a.accountRequiredCard("Подключите GitHub."); return false; }
        return true;
    }

    private JSONObject gql(String query, JSONObject vars) throws Exception { return new GitHubGraphQlClient(a.api).execute(query, vars); }

    // ---- Projects v2 --------------------------------------------------------------------------------------------

    void project(String id, String title) {
        if (!begin(title.isEmpty() ? "Проект" : title, () -> project(id, title))) return;
        final Runnable self = () -> project(id, title);
        k.load("Projects", () -> gql("query($id:ID!){node(id:$id){...on ProjectV2{id title shortDescription "
            + "fields(first:30){nodes{...on ProjectV2SingleSelectField{id name options{id name}}}} "
            + "items(first:80){nodes{id type content{...on Issue{title number state repository{nameWithOwner}} ...on PullRequest{title number state repository{nameWithOwner}} ...on DraftIssue{title}} "
            + "fieldValues(first:12){nodes{...on ProjectV2ItemFieldSingleSelectValue{name optionId field{...on ProjectV2SingleSelectField{id name}}}}}}}}}}", new JSONObject().put("id", id)), data -> {
            final JSONObject p = data.optJSONObject("node");
            if (p == null) { k.note("Проект не найден или недоступен."); return; }
            if (!s(p, "shortDescription").isEmpty()) k.note(s(p, "shortDescription"));
            k.action("+  Черновик карточки", () -> draft(id, self));
            k.action("+  Issue или PR по ссылке", () -> addExisting(id, self));
            JSONObject statusField = null;
            JSONArray fields = p.optJSONObject("fields") == null ? null : p.optJSONObject("fields").optJSONArray("nodes");
            if (fields != null) for (int i = 0; i < fields.length(); i++) {
                JSONObject f = fields.optJSONObject(i);
                if (f == null || f.optJSONArray("options") == null) continue;
                if (statusField == null || "status".equalsIgnoreCase(s(f, "name"))) statusField = f;
            }
            final JSONObject status = statusField;
            Map<String, List<JSONObject>> groups = new LinkedHashMap<>();
            if (status != null) for (int i = 0; i < status.optJSONArray("options").length(); i++) groups.put(s(status.optJSONArray("options").optJSONObject(i), "name"), new ArrayList<>());
            groups.put("Без статуса", new ArrayList<>());
            JSONArray items = p.optJSONObject("items") == null ? null : p.optJSONObject("items").optJSONArray("nodes");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) continue;
                String column = "Без статуса";
                JSONArray values = it.optJSONObject("fieldValues") == null ? null : it.optJSONObject("fieldValues").optJSONArray("nodes");
                if (values != null && status != null) for (int j = 0; j < values.length(); j++) {
                    JSONObject v = values.optJSONObject(j);
                    JSONObject f = v == null ? null : v.optJSONObject("field");
                    if (f != null && s(f, "id").equals(s(status, "id")) && groups.containsKey(s(v, "name"))) column = s(v, "name");
                }
                groups.get(column).add(it);
            }
            for (Map.Entry<String, List<JSONObject>> g : groups.entrySet()) {
                if (g.getValue().isEmpty()) continue;
                a.sectionTitle(g.getKey() + " · " + g.getValue().size(), null);
                for (JSONObject it : g.getValue()) {
                    JSONObject c = it.optJSONObject("content");
                    LinearLayout row = k.entry();
                    k.line(row, s(c, "title").isEmpty() ? "Без названия" : s(c, "title"), 14, true, a.TEXT);
                    String ref = c != null && c.has("number") ? s(c.optJSONObject("repository"), "nameWithOwner") + " #" + c.optInt("number") + (s(c, "state").isEmpty() ? "" : " · " + s(c, "state")) : "Черновик";
                    k.line(row, ref, 12, false, a.MUTED);
                    LinearLayout buttons = k.buttons(row);
                    final String itemId = s(it, "id");
                    if (status != null) k.small(buttons, "Статус", () -> moveItem(id, itemId, status, self));
                    final Button del = k.small(buttons, "Убрать", () -> k.confirm("Убрать карточку из проекта?", "Issue или PR останутся в репозитории.", "Убрать",
                        () -> k.run("Projects", "Карточка убрана", self, () -> gql("mutation($p:ID!,$i:ID!){deleteProjectV2Item(input:{projectId:$p,itemId:$i}){deletedItemId}}", new JSONObject().put("p", id).put("i", itemId)))));
                    del.setTextColor(0xFFC34F48);
                    a.content.addView(row);
                }
            }
        });
    }

    private void moveItem(String projectId, String itemId, JSONObject status, Runnable then) {
        JSONArray options = status.optJSONArray("options");
        final String[] names = new String[options.length()], ids = new String[options.length()];
        for (int i = 0; i < names.length; i++) { names[i] = s(options.optJSONObject(i), "name"); ids[i] = s(options.optJSONObject(i), "id"); }
        k.choose("Перенести в колонку", names, which -> k.run("Projects", "Карточка перенесена", then, () -> gql(
            "mutation($p:ID!,$i:ID!,$f:ID!,$o:String!){updateProjectV2ItemFieldValue(input:{projectId:$p,itemId:$i,fieldId:$f,value:{singleSelectOptionId:$o}}){projectV2Item{id}}}",
            new JSONObject().put("p", projectId).put("i", itemId).put("f", s(status, "id")).put("o", ids[which]))));
    }

    private void draft(String projectId, Runnable then) {
        LinearLayout form = k.form();
        final EditText title = k.field(form, "Заголовок", "", false);
        final EditText body = k.field(form, "Описание (необязательно)", "", true);
        k.form("Черновик карточки", "Добавить", form, "Projects", "Карточка добавлена", then, () -> {
            final String t = title.getText().toString().trim(), b = body.getText().toString();
            if (t.isEmpty()) throw new IllegalArgumentException("Введите заголовок");
            return () -> gql("mutation($p:ID!,$t:String!,$b:String){addProjectV2DraftIssue(input:{projectId:$p,title:$t,body:$b}){projectItem{id}}}", new JSONObject().put("p", projectId).put("t", t).put("b", b));
        });
    }

    private void addExisting(String projectId, Runnable then) {
        LinearLayout form = k.form();
        final EditText ref = k.field(form, "владелец/репозиторий#номер, например mallstorm/GitHubble#12", "", false);
        k.form("Issue или PR в проект", "Добавить", form, "Projects", "Карточка добавлена", then, () -> {
            final java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)#(\\d+)$").matcher(ref.getText().toString().trim());
            if (!m.matches()) throw new IllegalArgumentException("Формат: владелец/репозиторий#номер");
            final String repo = m.group(1), number = m.group(2);
            return () -> {
                String node = a.api.getJsonFresh(Gh.repo(repo) + "/issues/" + number).optString("node_id", "");
                if (node.isEmpty()) throw new IllegalArgumentException("Не удалось найти Issue или PR");
                gql("mutation($p:ID!,$c:ID!){addProjectV2ItemById(input:{projectId:$p,contentId:$c}){item{id}}}", new JSONObject().put("p", projectId).put("c", node));
            };
        });
    }

    // ---- Discussions --------------------------------------------------------------------------------------------

    void newDiscussion(String full, Runnable then) {
        final String[] parts = full.split("/", 2);
        if (parts.length != 2) return;
        a.io.execute(() -> {
            try {
                JSONObject data = gql("query($o:String!,$n:String!){repository(owner:$o,name:$n){id hasDiscussionsEnabled discussionCategories(first:25){nodes{id name emoji}}}}", new JSONObject().put("o", parts[0]).put("n", parts[1]));
                final JSONObject repo = data.optJSONObject("repository");
                if (repo == null || !repo.optBoolean("hasDiscussionsEnabled")) throw new IllegalArgumentException("В репозитории выключены Discussions (включаются в настройках репозитория)");
                final JSONArray cats = repo.optJSONObject("discussionCategories").optJSONArray("nodes");
                a.runOnUiThread(() -> {
                    LinearLayout form = k.form();
                    String[] names = new String[cats.length()];
                    for (int i = 0; i < names.length; i++) names[i] = (s(cats.optJSONObject(i), "emoji") + " " + s(cats.optJSONObject(i), "name")).trim();
                    final RadioGroup group = k.radios(form, names, 0);
                    final EditText title = k.field(form, "Заголовок", "", false);
                    final EditText body = k.field(form, "Текст (Markdown)", "", true);
                    body.setMinLines(4);
                    k.form("Новое обсуждение", "Создать", form, "Discussions", "Обсуждение создано", then, () -> {
                        final String t = title.getText().toString().trim(), b = body.getText().toString().trim();
                        if (t.isEmpty() || b.isEmpty()) throw new IllegalArgumentException("Нужны заголовок и текст");
                        final String category = s(cats.optJSONObject(SettingsKit.selected(group)), "id");
                        return () -> gql("mutation($r:ID!,$c:ID!,$t:String!,$b:String!){createDiscussion(input:{repositoryId:$r,categoryId:$c,title:$t,body:$b}){discussion{number}}}",
                            new JSONObject().put("r", s(repo, "id")).put("c", category).put("t", t).put("b", b));
                    });
                });
            } catch (Exception error) {
                final String text = error instanceof IllegalArgumentException ? String.valueOf(error.getMessage()) : Gh.explain(error, "Discussions");
                a.runOnUiThread(() -> a.errorDialog("Обсуждение", text));
            }
        });
    }

    void closeDiscussion(String discussionId, Runnable then) {
        k.confirm("Закрыть обсуждение?", "Его можно будет открыть снова на GitHub.", "Закрыть",
            () -> k.run("Discussions", "Обсуждение закрыто", then, () -> gql("mutation($d:ID!){closeDiscussion(input:{discussionId:$d,reason:RESOLVED}){discussion{id}}}", new JSONObject().put("d", discussionId))));
    }

    void markAnswer(String commentId, Runnable then) {
        k.run("Discussions", "Ответ отмечен", then, () -> gql("mutation($c:ID!){markDiscussionCommentAsAnswer(input:{id:$c}){discussion{id}}}", new JSONObject().put("c", commentId)));
    }

    // ---- Organizations ------------------------------------------------------------------------------------------

    void org(String login) {
        if (!begin("Организация " + login, () -> org(login))) return;
        final Runnable self = () -> org(login);
        final String base = "https://api.github.com/orgs/" + login;
        k.action("+  Пригласить участника", () -> invite(login, self));
        k.action("Открыть на GitHub", () -> a.openWeb("https://github.com/" + login));
        final LinearLayout repos = section("Репозитории"), members = section("Участники"), teams = section("Команды"), invites = section("Приглашения");
        k.into(repos, "Metadata", () -> Gh.array(a.api, base + "/repos?per_page=50&sort=updated"), list -> {
            if (list.length() == 0) k.line(repos, "Репозиториев нет или они недоступны.", 13, false, a.MUTED);
            for (int i = 0; i < list.length(); i++) {
                final JSONObject r = list.optJSONObject(i);
                if (r == null) continue;
                LinearLayout row = k.entry();
                k.line(row, s(r, "name") + (r.optBoolean("private") ? " · приватный" : ""), 14, true, a.TEXT);
                if (!s(r, "description").isEmpty()) k.line(row, s(r, "description"), 12, false, a.MUTED);
                row.setOnClickListener(v -> a.openRepository(s(r, "full_name")));
                repos.addView(row);
            }
        });
        k.into(members, "Members", () -> Gh.array(a.api, base + "/members?per_page=100"), list -> {
            if (list.length() == 0) k.line(members, "Участников не видно.", 13, false, a.MUTED);
            for (int i = 0; i < list.length(); i++) {
                final JSONObject u = list.optJSONObject(i);
                if (u == null) continue;
                LinearLayout row = k.entry();
                k.line(row, "@" + s(u, "login"), 14, true, a.TEXT);
                LinearLayout buttons = k.buttons(row);
                k.small(buttons, "Профиль", () -> a.openProfile(s(u, "login")));
                final Button del = k.small(buttons, "Исключить", () -> k.confirm("Исключить @" + s(u, "login") + "?", "Участник потеряет доступ к организации.", "Исключить",
                    () -> k.run("Members", "Участник исключён", self, () -> a.api.delete(base + "/members/" + s(u, "login")))));
                del.setTextColor(0xFFC34F48);
                members.addView(row);
            }
        });
        k.into(teams, "Members", () -> Gh.array(a.api, base + "/teams?per_page=50"), list -> {
            if (list.length() == 0) k.line(teams, "Команд нет.", 13, false, a.MUTED);
            for (int i = 0; i < list.length(); i++) {
                JSONObject t = list.optJSONObject(i);
                if (t == null) continue;
                LinearLayout row = k.entry();
                k.line(row, s(t, "name") + " · " + s(t, "privacy"), 14, true, a.TEXT);
                if (!s(t, "description").isEmpty()) k.line(row, s(t, "description"), 12, false, a.MUTED);
                teams.addView(row);
            }
        });
        k.into(invites, "Members", () -> Gh.array(a.api, base + "/invitations?per_page=50"), list -> {
            if (list.length() == 0) k.line(invites, "Ожидающих приглашений нет.", 13, false, a.MUTED);
            for (int i = 0; i < list.length(); i++) {
                final JSONObject inv = list.optJSONObject(i);
                if (inv == null) continue;
                LinearLayout row = k.entry();
                k.line(row, s(inv, "login").isEmpty() ? s(inv, "email") : "@" + s(inv, "login"), 14, true, a.TEXT);
                k.line(row, s(inv, "role") + " · " + SettingsKit.date(s(inv, "created_at")), 12, false, a.MUTED);
                final Button del = k.small(k.buttons(row), "Отозвать", () -> k.run("Members", "Приглашение отозвано", self, () -> a.api.delete(base + "/invitations/" + inv.optLong("id"))));
                del.setTextColor(0xFFC34F48);
                invites.addView(row);
            }
        });
    }

    private void invite(String login, Runnable then) {
        LinearLayout form = k.form();
        final EditText who = k.field(form, "Email или логин GitHub", "", false);
        final RadioGroup role = k.radios(form, new String[]{"Участник", "Администратор"}, 0);
        k.form("Пригласить в " + login, "Пригласить", form, "Members", "Приглашение отправлено", then, () -> {
            final String v = who.getText().toString().trim().replaceFirst("^@", "");
            if (v.isEmpty()) throw new IllegalArgumentException("Укажите email или логин");
            final String r = SettingsKit.selected(role) == 1 ? "admin" : "direct_member";
            return () -> {
                JSONObject body = new JSONObject().put("role", r);
                if (v.contains("@")) body.put("email", v);
                else body.put("invitee_id", a.api.getJsonFresh("https://api.github.com/users/" + enc(v)).optLong("id"));
                a.api.postJson("https://api.github.com/orgs/" + login + "/invitations", body, true);
            };
        });
    }

    // ---- Packages -----------------------------------------------------------------------------------------------

    void packages() {
        if (!begin("Packages", this::packages)) return;
        final Runnable self = this::packages;
        for (String type : new String[]{"container", "npm", "maven", "nuget", "rubygems"}) {
            final LinearLayout box = section(type);
            k.into(box, "Packages", () -> Gh.array(a.api, "https://api.github.com/user/packages?package_type=" + type + "&per_page=50"), list -> {
                if (list.length() == 0) k.line(box, "Пакетов нет.", 13, false, a.MUTED);
                for (int i = 0; i < list.length(); i++) {
                    final JSONObject p = list.optJSONObject(i);
                    if (p == null) continue;
                    final String name = s(p, "name");
                    LinearLayout row = k.entry();
                    k.line(row, name, 14, true, a.TEXT);
                    k.line(row, s(p, "visibility") + " · версий " + p.optInt("version_count") + " · " + SettingsKit.date(s(p, "updated_at")), 12, false, a.MUTED);
                    LinearLayout buttons = k.buttons(row);
                    k.small(buttons, "Версии", () -> a.navigate(() -> versions(type, name)));
                    final Button del = k.small(buttons, "Удалить", () -> k.confirm("Удалить пакет «" + name + "»?", "Вместе со всеми версиями.", "Удалить",
                        () -> k.run("Packages", "Пакет удалён", self, () -> a.api.delete("https://api.github.com/user/packages/" + type + "/" + enc(name)))));
                    del.setTextColor(0xFFC34F48);
                    box.addView(row);
                }
            });
        }
    }

    private void versions(String type, String name) {
        if (!begin("Версии " + name, () -> versions(type, name))) return;
        final Runnable self = () -> versions(type, name);
        k.load("Packages", () -> Gh.array(a.api, "https://api.github.com/user/packages/" + type + "/" + enc(name) + "/versions?per_page=50"), list -> {
            if (list.length() == 0) k.note("Версий нет.");
            for (int i = 0; i < list.length(); i++) {
                final JSONObject v = list.optJSONObject(i);
                if (v == null) continue;
                LinearLayout row = k.entry();
                k.line(row, s(v, "name"), 14, true, a.TEXT);
                k.line(row, SettingsKit.date(s(v, "created_at")), 12, false, a.MUTED);
                final Button del = k.small(k.buttons(row), "Удалить версию", () -> k.confirm("Удалить версию?", s(v, "name"), "Удалить",
                    () -> k.run("Packages", "Версия удалена", self, () -> a.api.delete("https://api.github.com/user/packages/" + type + "/" + enc(name) + "/versions/" + v.optLong("id")))));
                del.setTextColor(0xFFC34F48);
                a.content.addView(row);
            }
        });
    }

    // ---- Codespaces ---------------------------------------------------------------------------------------------

    void codespaces() {
        if (!begin("Codespaces", this::codespaces)) return;
        final Runnable self = this::codespaces;
        k.load("Codespaces", () -> a.api.getJsonFresh("https://api.github.com/user/codespaces?per_page=50"), data -> {
            JSONArray list = data.optJSONArray("codespaces");
            if (list == null || list.length() == 0) { k.note("Codespaces нет."); return; }
            for (int i = 0; i < list.length(); i++) {
                final JSONObject c = list.optJSONObject(i);
                if (c == null) continue;
                final String name = s(c, "name");
                LinearLayout row = k.entry();
                k.line(row, s(c, "display_name").isEmpty() ? name : s(c, "display_name"), 14, true, a.TEXT);
                k.line(row, s(c.optJSONObject("repository"), "full_name") + " · " + s(c, "state") + " · " + SettingsKit.date(s(c, "last_used_at")), 12, false, a.MUTED);
                LinearLayout buttons = k.buttons(row);
                final boolean running = "Available".equalsIgnoreCase(s(c, "state"));
                k.small(buttons, running ? "Остановить" : "Запустить", () -> k.run("Codespaces", running ? "Останавливается" : "Запускается", self,
                    () -> a.api.postJson("https://api.github.com/user/codespaces/" + enc(name) + (running ? "/stop" : "/start"), new JSONObject(), true)));
                k.small(buttons, "Открыть", () -> a.openWeb(s(c, "web_url")));
                final Button del = k.small(buttons, "Удалить", () -> k.confirm("Удалить Codespace?", "Несохранённые изменения пропадут.", "Удалить",
                    () -> k.run("Codespaces", "Codespace удалён", self, () -> a.api.delete("https://api.github.com/user/codespaces/" + enc(name)))));
                del.setTextColor(0xFFC34F48);
                a.content.addView(row);
            }
        });
    }
}

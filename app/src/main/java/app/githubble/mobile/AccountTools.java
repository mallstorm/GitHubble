package app.githubble.mobile;

import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import app.githubble.mobile.network.GitHubApiClient;
import app.githubble.mobile.network.GitHubGraphQlClient;
import app.githubble.mobile.repository.Gh;
import org.json.JSONArray;
import org.json.JSONObject;

/** Account-level screens that used to need the website: profile, status, emails, SSH/GPG/signing keys, social links and Gists. */
final class AccountTools {
    private static final String GIST_RIGHT = "gist (scope классического токена)";
    private final MainActivity a;
    private final SettingsKit k;

    AccountTools(MainActivity activity) { this.a = activity; this.k = new SettingsKit(activity); }

    private static String s(JSONObject o, String key) { return o == null || o.isNull(key) ? "" : o.optString(key, ""); }

    private boolean begin(String title, Runnable self) {
        a.setCurrentScreen(self);
        a.shell(title, true);
        if (!a.isSignedIn()) { a.accountRequiredCard("Подключите GitHub, чтобы управлять аккаунтом."); return false; }
        return true;
    }

    void hub() {
        if (!begin("Профиль, ключи и Gists", this::hub)) return;
        k.note("Всё, что обычно делают в настройках аккаунта на сайте. Часть разделов требует прав GitHub App (Profile, Email addresses, Git SSH keys, GPG keys, SSH signing keys); Gists работают только с классическим токеном со scope gist.");
        k.action("Профиль", this::profile);
        k.action("Статус", this::status);
        k.action("Email-адреса", this::emails);
        k.action("SSH-ключи", () -> keys("SSH-ключи", "keys", "title", "key", "Название", "Публичный ключ (ssh-ed25519 …)", "Git SSH keys"));
        k.action("GPG-ключи", () -> keys("GPG-ключи", "gpg_keys", "name", "armored_public_key", "Название", "Публичный ключ (-----BEGIN PGP PUBLIC KEY BLOCK-----)", "GPG keys"));
        k.action("Ключи подписи коммитов", () -> keys("Ключи подписи", "ssh_signing_keys", "title", "key", "Название", "Публичный ключ (ssh-ed25519 …)", "SSH signing keys"));
        k.action("Соцсети в профиле", this::social);
        k.action("Gists", this::gists);
    }

    // ---- Profile and status -------------------------------------------------------------------------------------

    void profile() {
        if (!begin("Профиль GitHub", this::profile)) return;
        k.load("Profile", () -> Gh.object(a.api, "https://api.github.com/user"), u -> {
            LinearLayout row = k.entry();
            String name = s(u, "name");
            k.line(row, (name.isEmpty() ? s(u, "login") : name + " · @" + s(u, "login")), 15, true, a.TEXT);
            String[][] fields = {{"bio", "О себе"}, {"company", "Компания"}, {"location", "Место"}, {"blog", "Сайт"}, {"twitter_username", "X / Twitter"}};
            for (String[] f : fields) if (!s(u, f[0]).isEmpty()) k.line(row, f[1] + ": " + s(u, f[0]), 13, false, a.TEXT);
            k.line(row, "Репозиториев: " + u.optInt("public_repos") + " · подписчиков: " + u.optInt("followers") + " · подписок: " + u.optInt("following"), 12, false, a.MUTED);
            LinearLayout buttons = k.buttons(row);
            k.small(buttons, "Изменить", () -> editProfile(u));
            k.small(buttons, "На сайте", () -> a.openWeb(s(u, "html_url")));
            a.content.addView(row);
        });
    }

    private void editProfile(JSONObject u) {
        LinearLayout form = k.form();
        final EditText name = k.field(form, "Имя", s(u, "name"), false);
        final EditText bio = k.field(form, "О себе", s(u, "bio"), true);
        final EditText company = k.field(form, "Компания", s(u, "company"), false);
        final EditText location = k.field(form, "Место", s(u, "location"), false);
        final EditText blog = k.field(form, "Сайт", s(u, "blog"), false);
        final EditText twitter = k.field(form, "Логин в X / Twitter", s(u, "twitter_username"), false);
        k.form("Профиль", "Сохранить", form, "Profile", "Профиль обновлён", this::profile, () -> {
            final JSONObject body = new JSONObject();
            try {
                body.put("name", name.getText().toString().trim()).put("bio", bio.getText().toString().trim()).put("company", company.getText().toString().trim())
                    .put("location", location.getText().toString().trim()).put("blog", blog.getText().toString().trim()).put("twitter_username", twitter.getText().toString().trim());
            } catch (org.json.JSONException impossible) { throw new IllegalArgumentException("Не удалось собрать запрос"); }
            return () -> a.api.patchJson("https://api.github.com/user", body);
        });
    }

    void status() {
        if (!begin("Статус GitHub", this::status)) return;
        k.load("Profile", () -> new GitHubGraphQlClient(a.api).execute("{viewer{status{emoji message limitedAvailability}}}"), data -> {
            JSONObject viewer = data.optJSONObject("viewer"), st = viewer == null ? null : viewer.optJSONObject("status");
            LinearLayout row = k.entry();
            k.line(row, st == null ? "Статус не задан." : (s(st, "emoji") + " " + s(st, "message")).trim(), 15, true, a.TEXT);
            if (st != null && st.optBoolean("limitedAvailability")) k.line(row, "Отмечено «Занят»: уведомления приходят реже.", 12, false, a.MUTED);
            LinearLayout buttons = k.buttons(row);
            k.small(buttons, "Изменить", () -> editStatus(st));
            if (st != null) k.small(buttons, "Очистить", () -> k.run("Profile", "Статус очищен", this::status, () -> setStatus("", "", false)));
            a.content.addView(row);
        });
    }

    private void setStatus(String emoji, String message, boolean busy) throws Exception {
        JSONObject vars = new JSONObject().put("e", emoji.isEmpty() ? JSONObject.NULL : emoji).put("m", message).put("b", busy);
        new GitHubGraphQlClient(a.api).execute("mutation($e:String,$m:String,$b:Boolean){changeUserStatus(input:{emoji:$e,message:$m,limitedAvailability:$b}){status{message}}}", vars);
    }

    private void editStatus(JSONObject st) {
        LinearLayout form = k.form();
        final EditText emoji = k.field(form, "Эмодзи, например :palm_tree: или 🌴", s(st, "emoji"), false);
        final EditText message = k.field(form, "Что вы сейчас делаете", s(st, "message"), false);
        final CheckBox busy = k.check(form, "Занят", st != null && st.optBoolean("limitedAvailability"));
        k.form("Статус", "Сохранить", form, "Profile", "Статус обновлён", this::status, () -> {
            final String e = emoji.getText().toString().trim(), m = message.getText().toString().trim();
            if (m.isEmpty() && e.isEmpty()) throw new IllegalArgumentException("Введите текст или эмодзи");
            final boolean b = busy.isChecked();
            return () -> setStatus(e, m, b);
        });
    }

    // ---- Emails -------------------------------------------------------------------------------------------------

    void emails() {
        if (!begin("Email-адреса", this::emails)) return;
        k.action("+  Добавить адрес", this::addEmail);
        k.load("Email addresses", () -> Gh.array(a.api, "https://api.github.com/user/emails"), list -> {
            for (int i = 0; i < list.length(); i++) {
                final JSONObject e = list.optJSONObject(i);
                if (e == null) continue;
                LinearLayout row = k.entry();
                k.line(row, s(e, "email"), 15, true, a.TEXT);
                k.line(row, (e.optBoolean("primary") ? "Основной · " : "") + (e.optBoolean("verified") ? "подтверждён" : "не подтверждён") + (s(e, "visibility").isEmpty() ? "" : " · " + ("public".equals(s(e, "visibility")) ? "виден всем" : "скрыт")), 12, false, a.MUTED);
                LinearLayout buttons = k.buttons(row);
                if (e.optBoolean("primary")) {
                    final boolean pub = "public".equals(s(e, "visibility"));
                    k.small(buttons, pub ? "Скрыть адрес" : "Показывать адрес", () -> k.run("Email addresses", "Видимость изменена", this::emails, () -> a.api.patchJson("https://api.github.com/user/email/visibility", new JSONObject().put("visibility", pub ? "private" : "public"))));
                } else {
                    final Button del = k.small(buttons, "Удалить", () -> k.confirm("Удалить адрес?", s(e, "email"), "Удалить",
                        () -> k.run("Email addresses", "Адрес удалён", this::emails, () -> a.api.executeJson("DELETE", "https://api.github.com/user/emails", new JSONObject().put("emails", new JSONArray().put(s(e, "email"))), true))));
                    del.setTextColor(0xFFC34F48);
                }
                a.content.addView(row);
            }
        });
    }

    private void addEmail() {
        LinearLayout form = k.form();
        final EditText email = k.field(form, "name@example.com", "", false);
        k.form("Новый адрес", "Добавить", form, "Email addresses", "Адрес добавлен, GitHub пришлёт письмо с подтверждением", this::emails, () -> {
            final String v = email.getText().toString().trim();
            if (!v.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new IllegalArgumentException("Неверный адрес");
            return () -> a.api.postJson("https://api.github.com/user/emails", new JSONObject().put("emails", new JSONArray().put(v)), true);
        });
    }

    // ---- SSH, GPG, signing keys ---------------------------------------------------------------------------------

    private void keys(String title, String path, String nameField, String keyField, String nameHint, String keyHint, String permission) {
        if (!begin(title, () -> keys(title, path, nameField, keyField, nameHint, keyHint, permission))) return;
        final Runnable self = () -> keys(title, path, nameField, keyField, nameHint, keyHint, permission);
        k.action("+  Добавить", () -> {
            LinearLayout form = k.form();
            final EditText name = k.field(form, nameHint, "", false);
            final EditText key = k.field(form, keyHint, "", true);
            key.setMinLines(4);
            k.form(title, "Добавить", form, permission, "Ключ добавлен", self, () -> {
                final String n = name.getText().toString().trim(), v = key.getText().toString().trim();
                if (n.isEmpty() || v.isEmpty()) throw new IllegalArgumentException("Заполните название и ключ");
                if (v.contains("PRIVATE KEY")) throw new IllegalArgumentException("Это приватный ключ. Нужен только публичный.");
                final JSONObject body = new JSONObject();
                try { body.put(nameField, n).put(keyField, v); } catch (org.json.JSONException impossible) { throw new IllegalArgumentException("Не удалось собрать запрос"); }
                return () -> a.api.postJson("https://api.github.com/user/" + path, body, true);
            });
        });
        k.load(permission, () -> Gh.array(a.api, "https://api.github.com/user/" + path + "?per_page=100"), list -> {
            if (list.length() == 0) k.note("Ключей пока нет.");
            for (int i = 0; i < list.length(); i++) {
                final JSONObject key = list.optJSONObject(i);
                if (key == null) continue;
                LinearLayout row = k.entry();
                k.line(row, s(key, nameField).isEmpty() ? "Ключ " + key.optLong("id") : s(key, nameField), 15, true, a.TEXT);
                String extra = s(key, "key_id");
                k.line(row, (extra.isEmpty() ? "" : extra + " · ") + SettingsKit.date(s(key, "created_at")), 12, false, a.MUTED);
                final long id = key.optLong("id");
                final Button del = k.small(k.buttons(row), "Удалить", () -> k.confirm("Удалить ключ?", "Доступ по этому ключу пропадёт.", "Удалить",
                    () -> k.run(permission, "Ключ удалён", self, () -> a.api.delete("https://api.github.com/user/" + path + "/" + id))));
                del.setTextColor(0xFFC34F48);
                a.content.addView(row);
            }
        });
    }

    // ---- Social links -------------------------------------------------------------------------------------------

    void social() {
        if (!begin("Соцсети в профиле", this::social)) return;
        k.action("+  Добавить ссылку", () -> {
            LinearLayout form = k.form();
            final EditText url = k.field(form, "https://…", "", false);
            k.form("Ссылка", "Добавить", form, "Profile", "Ссылка добавлена", this::social, () -> {
                final String v = url.getText().toString().trim();
                if (!v.startsWith("https://")) throw new IllegalArgumentException("Нужна ссылка, начинающаяся с https://");
                return () -> a.api.postJson("https://api.github.com/user/social_accounts", new JSONObject().put("account_urls", new JSONArray().put(v)), true);
            });
        });
        k.load("Profile", () -> Gh.array(a.api, "https://api.github.com/user/social_accounts"), list -> {
            if (list.length() == 0) k.note("Ссылок пока нет.");
            for (int i = 0; i < list.length(); i++) {
                final JSONObject x = list.optJSONObject(i);
                if (x == null) continue;
                LinearLayout row = k.entry();
                k.line(row, s(x, "provider"), 14, true, a.TEXT);
                k.line(row, s(x, "url"), 12, false, a.MUTED);
                final Button del = k.small(k.buttons(row), "Удалить", () -> k.run("Profile", "Ссылка удалена", this::social,
                    () -> a.api.executeJson("DELETE", "https://api.github.com/user/social_accounts", new JSONObject().put("account_urls", new JSONArray().put(s(x, "url"))), true)));
                del.setTextColor(0xFFC34F48);
                a.content.addView(row);
            }
        });
    }

    // ---- Gists --------------------------------------------------------------------------------------------------

    private boolean needGistToken(GitHubApiClient c) {
        if (c != null) return false;
        k.note("Gists недоступны токену GitHub App, это ограничение GitHub. Сохраните классический токен со scope gist (тот же, что для уведомлений), и раздел заработает.");
        k.action("Указать токен", a::openTokenDialog);
        return true;
    }

    void gists() {
        if (!begin("Gists", this::gists)) return;
        final GitHubApiClient c = a.gistClient();
        if (needGistToken(c)) return;
        k.action("+  Новый Gist", this::newGist);
        k.load(GIST_RIGHT, () -> Gh.array(c, "https://api.github.com/gists?per_page=50"), list -> {
            if (list.length() == 0) k.note("Gists пока нет.");
            for (int i = 0; i < list.length(); i++) {
                final JSONObject g = list.optJSONObject(i);
                if (g == null) continue;
                JSONObject files = g.optJSONObject("files");
                String first = files != null && files.keys().hasNext() ? files.keys().next() : "";
                String title = s(g, "description").isEmpty() ? first : s(g, "description");
                LinearLayout row = k.entry();
                k.line(row, title.isEmpty() ? s(g, "id") : title, 15, true, a.TEXT);
                k.line(row, (g.optBoolean("public") ? "Публичный" : "Секретный") + " · файлов " + (files == null ? 0 : files.length()) + " · " + SettingsKit.date(s(g, "updated_at")), 12, false, a.MUTED);
                LinearLayout buttons = k.buttons(row);
                final String id = s(g, "id");
                k.small(buttons, "Открыть", () -> a.navigate(() -> gist(id)));
                k.small(buttons, "На сайте", () -> a.openWeb(s(g, "html_url")));
                final Button del = k.small(buttons, "Удалить", () -> k.confirm("Удалить Gist?", "Это действие нельзя отменить.", "Удалить",
                    () -> k.run(GIST_RIGHT, "Gist удалён", this::gists, () -> c.delete("https://api.github.com/gists/" + id))));
                del.setTextColor(0xFFC34F48);
                a.content.addView(row);
            }
        });
    }

    private void newGist() {
        final GitHubApiClient c = a.gistClient();
        if (c == null) { a.toast("Нужен токен со scope gist"); return; }
        LinearLayout form = k.form();
        final EditText description = k.field(form, "Описание", "", false);
        final EditText file = k.field(form, "Имя файла, например notes.md", "", false);
        final EditText content = k.field(form, "Содержимое", "", true);
        content.setMinLines(6);
        final CheckBox pub = k.check(form, "Публичный (виден всем)", false);
        k.form("Новый Gist", "Создать", form, GIST_RIGHT, "Gist создан", this::gists, () -> {
            final String d = description.getText().toString().trim(), n = file.getText().toString().trim(), t = content.getText().toString();
            if (n.isEmpty() || t.trim().isEmpty()) throw new IllegalArgumentException("Нужны имя файла и содержимое");
            final boolean open = pub.isChecked();
            return () -> c.postJson("https://api.github.com/gists", new JSONObject().put("description", d).put("public", open)
                .put("files", new JSONObject().put(n, new JSONObject().put("content", t))), true);
        });
    }

    void gist(String id) {
        if (!begin("Gist", () -> gist(id))) return;
        final GitHubApiClient c = a.gistClient();
        if (needGistToken(c)) return;
        final Runnable self = () -> gist(id);
        k.load(GIST_RIGHT, () -> c.getJsonFresh("https://api.github.com/gists/" + id), g -> {
            LinearLayout head = k.entry();
            k.line(head, s(g, "description").isEmpty() ? "Без описания" : s(g, "description"), 15, true, a.TEXT);
            LinearLayout hb = k.buttons(head);
            k.small(hb, "Описание", () -> {
                LinearLayout form = k.form();
                final EditText d = k.field(form, "Описание", s(g, "description"), false);
                k.form("Описание Gist", "Сохранить", form, GIST_RIGHT, "Описание обновлено", self, () -> {
                    final String v = d.getText().toString().trim();
                    return () -> c.patchJson("https://api.github.com/gists/" + id, new JSONObject().put("description", v));
                });
            });
            k.small(hb, "+ Файл", () -> editFile(c, id, "", "", self));
            a.content.addView(head);
            JSONObject files = g.optJSONObject("files");
            if (files == null) return;
            final int count = files.length();
            java.util.Iterator<String> it = files.keys();
            while (it.hasNext()) {
                final String name = it.next();
                final JSONObject f = files.optJSONObject(name);
                if (f == null) continue;
                LinearLayout row = k.entry();
                k.line(row, name, 14, true, a.TEXT);
                String text = s(f, "content");
                final boolean cut = f.optBoolean("truncated");
                k.line(row, text.length() > 3000 ? text.substring(0, 3000) + "…" : text, 12, false, a.TEXT);
                if (cut) k.line(row, "Файл большой: в приложении он показан не полностью, правка отключена.", 12, false, 0xFFB07010);
                LinearLayout buttons = k.buttons(row);
                if (!cut) k.small(buttons, "Править", () -> editFile(c, id, name, text, self));
                if (count > 1) {
                    final Button del = k.small(buttons, "Удалить файл", () -> k.confirm("Удалить файл «" + name + "»?", "Он пропадёт из Gist.", "Удалить",
                        () -> k.run(GIST_RIGHT, "Файл удалён", self, () -> c.patchJson("https://api.github.com/gists/" + id, new JSONObject().put("files", new JSONObject().put(name, JSONObject.NULL))))));
                    del.setTextColor(0xFFC34F48);
                }
                a.content.addView(row);
            }
        });
    }

    private void editFile(GitHubApiClient c, String id, String name, String text, Runnable then) {
        LinearLayout form = k.form();
        final EditText fileName = name.isEmpty() ? k.field(form, "Имя файла", "", false) : null;
        final EditText content = k.field(form, "Содержимое", text, true);
        content.setMinLines(8);
        k.form(name.isEmpty() ? "Новый файл" : name, "Сохранить", form, GIST_RIGHT, "Gist обновлён", then, () -> {
            final String n = fileName == null ? name : fileName.getText().toString().trim(), t = content.getText().toString();
            if (n.isEmpty() || t.trim().isEmpty()) throw new IllegalArgumentException("Нужны имя файла и содержимое");
            return () -> c.patchJson("https://api.github.com/gists/" + id, new JSONObject().put("files", new JSONObject().put(n, new JSONObject().put("content", t))));
        });
    }
}

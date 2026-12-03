package app.githubble.mobile;

import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import app.githubble.mobile.build.NotificationRules;
import app.githubble.mobile.controller.CommitDetailController;
import app.githubble.mobile.ui.SettingsScreen;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Practical tools the official client does not have: repository health and capture from "Share". */
final class ToolsScreens {
    private final MainActivity a;
    private final SettingsKit k;
    private String healthFilter = "all";

    ToolsScreens(MainActivity activity) { this.a = activity; this.k = new SettingsKit(activity); }

    void root() {
        a.setCurrentScreen(this::root);
        a.shell("Инструменты", false);
        List<SettingsScreen.Section> sections = new ArrayList<>();
        SettingsScreen.Section s = new SettingsScreen.Section("Репозитории");
        s.add(SettingsScreen.Item.action(R.drawable.ic_repository, "Здоровье репозиториев",
                "Какие репозитории заброшены, без описания или лицензии", "здоровье репозитории заброшены архив уборка",
                () -> a.navigate(this::health)));
        sections.add(s);
        SettingsScreen.Section c = new SettingsScreen.Section("Быстрый захват");
        c.add(SettingsScreen.Item.action(R.drawable.ic_issue, "Сохранить текст в GitHub",
                "Создать Issue или заметку в репозитории из любого текста", "поделиться заметка issue захват",
                () -> a.navigate(() -> share("", ""))));
        c.note("Любую ссылку или текст в другом приложении можно отправить сюда через «Поделиться → GitHubble».");
        sections.add(c);
        SettingsScreen.Section n = new SettingsScreen.Section("Правила уведомлений");
        n.add(SettingsScreen.Item.toggle(R.drawable.ic_bell, "Тихие часы",
                NotificationRules.quietEnabled(a)
                        ? "Без уведомлений с " + NotificationRules.time(NotificationRules.quietStart(a)) + " до " + NotificationRules.time(NotificationRules.quietEnd(a))
                        : "Не беспокоить в выбранное время", "тихие часы ночь не беспокоить уведомления",
                new SettingsScreen.Toggle() {
                    public boolean get() { return NotificationRules.quietEnabled(a); }
                    public void set(boolean on) { NotificationRules.setQuietEnabled(a, on); root(); }
                }));
        n.add(SettingsScreen.Item.action(R.drawable.ic_history, "Время тихих часов",
                NotificationRules.time(NotificationRules.quietStart(a)) + " – " + NotificationRules.time(NotificationRules.quietEnd(a)),
                "тихие часы время начало конец", this::pickQuietRange));
        String[] modes = {"Все результаты", "Ошибки и готовые файлы", "Только ошибки"};
        n.add(SettingsScreen.Item.action(R.drawable.ic_android, "Уведомления о сборках",
                modes[NotificationRules.buildMode(a)], "сборки уведомления ошибки только",
                () -> k.choose("Что присылать о сборках", modes, i -> { NotificationRules.setBuildMode(a, i); root(); })));
        n.note("Во время тихих часов уведомления не показываются. Всё, что произошло, остаётся в ленте «Активность».");
        sections.add(n);
        SettingsScreen.Section t = new SettingsScreen.Section("Вне приложения");
        t.add(SettingsScreen.Item.info(R.drawable.ic_android, "Плитка «Сборки»",
                "Добавьте в шторку быстрых настроек", "плитка шторка сборки статус"));
        t.note("Потяните шторку вниз, нажмите карандаш и перетащите плитку GitHubble. Она показывает, идёт ли сборка или упала ли последняя.");
        sections.add(t);
        new SettingsScreen(a, a.content, a.settingsPalette()).renderPage(null, a.tileColors[6], sections);
    }

    private void pickQuietRange() {
        final int start = NotificationRules.quietStart(a), end = NotificationRules.quietEnd(a);
        new android.app.TimePickerDialog(a, (v1, h1, m1) -> {
            final int from = h1 * 60 + m1;
            new android.app.TimePickerDialog(a, (v2, h2, m2) -> {
                NotificationRules.setQuietRange(a, from, h2 * 60 + m2);
                root();
            }, end / 60, end % 60, true).show();
        }, start / 60, start % 60, true).show();
    }

    // ---------------------------------------------------------------- health

    private static final class Health {
        final String full; final int score; final List<String> reasons; final boolean archived;
        Health(String full, int score, List<String> reasons, boolean archived) {
            this.full = full; this.score = score; this.reasons = reasons; this.archived = archived;
        }
    }

    static Health assess(JSONObject repo, Instant now) {
        String full = repo.optString("full_name", "");
        boolean archived = repo.optBoolean("archived", false);
        List<String> reasons = new ArrayList<>();
        int score = 100;
        if (archived) return new Health(full, 100, reasons, true);
        String pushed = repo.optString("pushed_at", "");
        if (!pushed.isEmpty() && !"null".equals(pushed)) {
            try {
                long days = ChronoUnit.DAYS.between(Instant.parse(pushed), now);
                if (days > 365) { score -= 40; reasons.add("не обновлялся " + (days / 30) + " мес."); }
                else if (days > 180) { score -= 20; reasons.add("не обновлялся " + (days / 30) + " мес."); }
                else if (days > 90) { score -= 8; reasons.add("тихо " + (days / 30) + " мес."); }
            } catch (Exception ignored) { }
        }
        if (repo.optLong("size", 1) == 0) { score -= 25; reasons.add("пустой"); }
        String description = repo.isNull("description") ? "" : repo.optString("description", "").trim();
        if (description.isEmpty()) { score -= 10; reasons.add("нет описания"); }
        if (!repo.optBoolean("fork", false) && repo.isNull("license")) { score -= 10; reasons.add("нет лицензии"); }
        int issues = repo.optInt("open_issues_count", 0);
        if (issues > 20) { score -= 10; reasons.add(issues + " открытых задач и PR"); }
        return new Health(full, Math.max(0, score), reasons, false);
    }

    private JSONArray fetched;

    private JSONArray cachedRepos() {
        JSONArray cached = a.cachedRepositories();
        if (cached != null && cached.length() > 0) return cached;
        return fetched == null ? new JSONArray() : fetched;
    }

    void health() {
        a.setCurrentScreen(this::health);
        a.shell("Здоровье репозиториев", false);
        JSONArray repos = cachedRepos();
        if (repos.length() == 0) {
            a.card(a.text("Список репозиториев ещё не загружен. Откройте раздел «Репозитории», затем вернитесь сюда.", 14, false));
            return;
        }
        Instant now = Instant.now();
        List<Health> all = new ArrayList<>();
        for (int i = 0; i < repos.length(); i++) {
            JSONObject r = repos.optJSONObject(i);
            if (r != null && !r.optString("full_name", "").isEmpty()) all.add(assess(r, now));
        }
        int good = 0, warn = 0, bad = 0, archived = 0;
        for (Health h : all) {
            if (h.archived) archived++;
            else if (h.score >= 80) good++;
            else if (h.score >= 50) warn++;
            else bad++;
        }
        a.sectionTitle("Состояние репозиториев", "Всего " + all.size() + " · в порядке " + good + " · внимание " + warn
                + " · заброшены " + bad + (archived > 0 ? " · в архиве " + archived : ""));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        String[][] filters = {{"all", "Все"}, {"warn", "Внимание"}, {"bad", "Заброшены"}};
        for (String[] f : filters) {
            Button b = a.button(f[1]);
            b.setAlpha(f[0].equals(healthFilter) ? 1f : .55f);
            b.setOnClickListener(v -> { healthFilter = f[0]; health(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(44), 1);
            lp.setMargins(a.dp(2), 0, a.dp(2), a.dp(8));
            row.addView(b, lp);
        }
        a.content.addView(row);
        List<Health> shown = new ArrayList<>();
        for (Health h : all) {
            if (h.archived) continue;
            if ("warn".equals(healthFilter) && !(h.score >= 50 && h.score < 80)) continue;
            if ("bad".equals(healthFilter) && h.score >= 50) continue;
            shown.add(h);
        }
        Collections.sort(shown, (x, y) -> Integer.compare(x.score, y.score));
        if (shown.isEmpty()) a.card(a.text("В этой категории репозиториев нет.", 14, false));
        for (int i = 0; i < Math.min(80, shown.size()); i++) {
            final Health h = shown.get(i);
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            LinearLayout head = new LinearLayout(a);
            head.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = a.text(h.full, 15, true);
            name.setSingleLine(true);
            head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView badge = a.text(String.valueOf(h.score), 15, true);
            badge.setTextColor(h.score >= 80 ? a.GREEN : h.score >= 50 ? 0xFFC46A12 : 0xFFC93B3B);
            head.addView(badge);
            box.addView(head);
            TextView why = a.text(h.reasons.isEmpty() ? "Всё в порядке" : join(h.reasons), 12, false);
            why.setTextColor(a.MUTED);
            box.addView(why);
            box.setOnClickListener(v -> a.openRepositoryScreen(h.full));
            a.card(box);
        }
        TextView note = a.text("Оценка считается по данным списка репозиториев: давность обновлений, описание, лицензия, число открытых задач. Репозитории в архиве не учитываются.", 12, false);
        note.setTextColor(a.MUTED);
        a.card(note);
    }

    private static String join(List<String> parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) { if (b.length() > 0) b.append(" · "); b.append(p); }
        return b.toString();
    }

    // ----------------------------------------------------------------- share

    void share(String subject, String text) {
        a.setCurrentScreen(() -> share(subject, text));
        a.shell("Сохранить в GitHub", false);
        if (!a.isSignedIn()) { a.errorCard("Нужен вход", "Подключите GitHub, чтобы сохранять текст в репозитории."); return; }
        final JSONArray repos = cachedRepos();
        if (repos.length() == 0) { loadAndShare(subject, text); return; }
        final List<String> names = new ArrayList<>();
        for (int i = 0; i < repos.length() && names.size() < 40; i++) {
            JSONObject r = repos.optJSONObject(i);
            if (r != null && !r.optBoolean("archived", false) && r.optJSONObject("permissions") != null
                    && (r.optJSONObject("permissions").optBoolean("push", false))) names.add(r.optString("full_name", ""));
        }
        if (names.isEmpty()) { a.errorCard("Нет репозиториев", "Нет репозиториев, в которые у вас есть право записи."); return; }
        String last = a.prefs.getString("share_repo", "");
        final String[] repo = {names.contains(last) ? last : names.get(0)};

        LinearLayout form = new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
        String firstLine = text.trim().split("\n", 2)[0];
        if (firstLine.length() > 80) firstLine = firstLine.substring(0, 80);
        final EditText title = k.field(form, "Заголовок", subject.isEmpty() ? firstLine : subject, false);
        final EditText body = k.field(form, "Текст", text, true);
        body.setMinLines(6);
        final Button repoButton = a.button("Репозиторий: " + repo[0]);
        repoButton.setOnClickListener(v -> k.choose("Куда сохранить", names.toArray(new String[0]), i -> {
            repo[0] = names.get(i); repoButton.setText("Репозиторий: " + repo[0]);
        }));
        form.addView(repoButton, new LinearLayout.LayoutParams(-1, a.dp(50)));
        a.card(form);

        Button issue = a.button("Создать Issue");
        issue.setOnClickListener(v -> {
            final String t = title.getText().toString().trim(), b = body.getText().toString();
            if (t.isEmpty()) { a.toast("Укажите заголовок"); return; }
            a.prefs.edit().putString("share_repo", repo[0]).apply();
            final String target = repo[0];
            k.run("issues", "Issue создана", a::finish, () -> {
                a.api.postJson("https://api.github.com/repos/" + target + "/issues",
                        new JSONObject().put("title", t).put("body", b), true);
            });
        });
        Button note = a.button("Сохранить заметкой в notes/");
        note.setOnClickListener(v -> {
            final String t = title.getText().toString().trim(), b = body.getText().toString();
            if (t.isEmpty() && b.trim().isEmpty()) { a.toast("Пусто"); return; }
            a.prefs.edit().putString("share_repo", repo[0]).apply();
            final String target = repo[0];
            final String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd-HHmmss", java.util.Locale.US).format(new java.util.Date());
            final String path = "notes/" + stamp + ".md";
            final String markdown = (t.isEmpty() ? "" : "# " + t + "\n\n") + b + "\n";
            k.run("contents", "Заметка сохранена: " + path, a::finish, () -> {
                if (!CommitDetailController.validRepository(target)) throw new IllegalArgumentException("Некорректный репозиторий");
                a.api.putJson("https://api.github.com/repos/" + target + "/contents/" + path,
                        new JSONObject().put("message", "Заметка из GitHubble: " + (t.isEmpty() ? stamp : t))
                                .put("content", android.util.Base64.encodeToString(
                                        markdown.getBytes(java.nio.charset.StandardCharsets.UTF_8), android.util.Base64.NO_WRAP)));
            });
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, a.dp(50));
        lp.setMargins(0, a.dp(6), 0, 0);
        a.content.addView(issue, lp);
        a.content.addView(note, lp);
    }

    private void loadAndShare(String subject, String text) {
        a.content.addView(new android.widget.ProgressBar(a));
        final long generation = a.screenGeneration.get();
        a.io.execute(() -> {
            try {
                JSONArray list = new JSONArray();
                for (app.githubble.mobile.repository.RepoList.Item item : app.githubble.mobile.repository.RepoList.load(a.api, 40)) {
                    list.put(new JSONObject().put("full_name", item.full).put("archived", item.archived)
                            .put("permissions", new JSONObject().put("push", true)));
                }
                a.runOnUiThread(() -> {
                    if (generation != a.screenGeneration.get()) return;
                    fetched = list;
                    share(subject, text);
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> a.errorCard("Не удалось загрузить репозитории", e.getMessage()));
            }
        });
    }
}

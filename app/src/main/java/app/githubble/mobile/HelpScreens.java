package app.githubble.mobile;

import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import app.githubble.mobile.ui.SettingsScreen;
import java.util.ArrayList;
import java.util.List;

/** Built-in manual: chapters, topics and a search across all of them. */
final class HelpScreens {
    private final MainActivity a;
    private final SettingsKit k;

    HelpScreens(MainActivity activity) { this.a = activity; this.k = new SettingsKit(activity); }

    private int icon(String chapter) {
        switch (chapter) {
            case "repos": return R.drawable.ic_repository;
            case "work": return R.drawable.ic_pull_request;
            case "auto": return R.drawable.ic_tools;
            case "profile": return R.drawable.ic_profile;
            case "search": return R.drawable.ic_bell;
            case "ai": return R.drawable.ic_ai;
            case "safe": return R.drawable.ic_lock;
            case "fix": return R.drawable.ic_settings;
            default: return R.drawable.ic_history;
        }
    }

    /** Entries for the global settings search: every topic is findable from the settings root. */
    List<SettingsScreen.Section> searchSections() {
        List<SettingsScreen.Section> list = new ArrayList<>();
        SettingsScreen.Section section = new SettingsScreen.Section("Справка");
        for (HelpContent.Chapter c : HelpContent.chapters()) {
            for (HelpContent.Topic t : c.topics) {
                section.add(SettingsScreen.Item.action(icon(c.id), t.title, c.title + " · " + t.summary,
                        "справка помощь инструкция " + t.title + " " + t.summary, () -> a.navigate(() -> topic(c, t))));
            }
        }
        list.add(section);
        return list;
    }

    void root() {
        a.setCurrentScreen(this::root);
        a.shell("Справка", false);
        List<SettingsScreen.Section> sections = new ArrayList<>();
        SettingsScreen.Section find = new SettingsScreen.Section("Поиск");
        find.add(SettingsScreen.Item.action(R.drawable.ic_search, "Найти в справке",
                "Слово или фраза: например «токен», «ветка», «уведомления»", "поиск справка найти", this::askQuery));
        sections.add(find);
        SettingsScreen.Section chapters = new SettingsScreen.Section("Разделы");
        for (HelpContent.Chapter c : HelpContent.chapters()) {
            chapters.add(SettingsScreen.Item.action(icon(c.id), c.title, c.summary, c.title + " " + c.summary,
                    () -> a.navigate(() -> chapter(c))));
        }
        sections.add(chapters);
        sections.get(1).note("Новичкам лучше начать с раздела «Первые шаги» и читать по порядку.");
        new SettingsScreen(a, a.content, a.settingsPalette()).renderPage(null, a.tileColors[4], sections);
    }

    private void askQuery() {
        final EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setHint("Что найти?");
        new AlertDialog.Builder(a).setTitle("Поиск по справке").setView(input)
            .setPositiveButton("Найти", (d, w) -> {
                final String q = input.getText().toString().trim();
                if (!q.isEmpty()) a.navigate(() -> results(q));
            }).setNegativeButton("Отмена", null).show();
    }

    private void results(String query) {
        a.setCurrentScreen(() -> results(query));
        a.shell("Справка: " + query, false);
        List<SettingsScreen.Section> sections = new ArrayList<>();
        SettingsScreen.Section found = new SettingsScreen.Section("Найдено");
        int count = 0;
        for (HelpContent.Chapter c : HelpContent.chapters()) {
            for (HelpContent.Topic t : c.topics) {
                if (!t.matches(query)) continue;
                count++;
                found.add(SettingsScreen.Item.action(icon(c.id), t.title, c.title + " · " + t.summary,
                        t.title, () -> a.navigate(() -> topic(c, t))));
            }
        }
        if (count == 0) found.note("Ничего не найдено. Попробуйте другое слово или откройте разделы справки вручную.");
        sections.add(found);
        new SettingsScreen(a, a.content, a.settingsPalette()).renderPage(null, a.tileColors[4], sections);
    }

    private void chapter(HelpContent.Chapter c) {
        a.setCurrentScreen(() -> chapter(c));
        a.shell(c.title, false);
        List<SettingsScreen.Section> sections = new ArrayList<>();
        SettingsScreen.Section topics = new SettingsScreen.Section(c.summary);
        int n = 0;
        for (HelpContent.Topic t : c.topics) {
            n++;
            topics.add(SettingsScreen.Item.action(icon(c.id), n + ". " + t.title, t.summary, t.title,
                    () -> a.navigate(() -> topic(c, t))));
        }
        sections.add(topics);
        new SettingsScreen(a, a.content, a.settingsPalette()).renderPage(null, a.tileColors[4], sections);
    }

    private void topic(HelpContent.Chapter c, HelpContent.Topic t) {
        a.setCurrentScreen(() -> topic(c, t));
        a.shell(t.title, false);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(8));
        a.content.addView(box);
        k.line(box, c.title, 12, false, a.MUTED);
        for (String line : t.lines) {
            if (line.startsWith("## ")) {
                TextView h = a.text(line.substring(3), 17, true);
                h.setPadding(0, a.dp(16), 0, a.dp(4));
                box.addView(h);
            } else if (line.startsWith("• ")) {
                TextView b = a.text("•  " + line.substring(2), 15, false);
                b.setPadding(a.dp(6), a.dp(3), 0, a.dp(3));
                b.setLineSpacing(0, 1.12f);
                box.addView(b);
            } else if (line.startsWith("Совет: ")) {
                TextView tip = a.text(line, 14, false);
                tip.setTextColor(a.GREEN);
                tip.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));
                tip.setBackground(a.round(a.SUBTLE, 12, a.BORDER, 1));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, a.dp(12), 0, a.dp(4));
                box.addView(tip, lp);
            } else {
                TextView p = a.text(line, 15, false);
                p.setPadding(0, a.dp(6), 0, a.dp(4));
                p.setLineSpacing(0, 1.15f);
                box.addView(p);
            }
        }
        int index = c.topics.indexOf(t);
        if (index + 1 < c.topics.size()) {
            final HelpContent.Topic next = c.topics.get(index + 1);
            android.widget.Button go = a.button("Дальше: " + next.title);
            go.setOnClickListener(v -> a.navigate(() -> topic(c, next)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, a.dp(50));
            lp.setMargins(0, a.dp(20), 0, 0);
            a.content.addView(go, lp);
        }
    }
}

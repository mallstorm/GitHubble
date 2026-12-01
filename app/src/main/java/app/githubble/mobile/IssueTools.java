package app.githubble.mobile;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import app.githubble.mobile.repository.IssueActions;
import java.util.List;

/** Issue and Pull Request actions that used to need the website: state, lock, comments, reviewers, draft, auto-merge, review threads. */
final class IssueTools {
    private final MainActivity a;
    private final SettingsKit k;

    IssueTools(MainActivity activity) { this.a = activity; this.k = new SettingsKit(activity); }

    private static String perm(boolean pr) { return pr ? "Pull requests" : "Issues"; }

    void setState(String full, int number, boolean open, boolean pr, Runnable refresh) {
        if (open) { k.run(perm(pr), pr ? "PR открыт снова" : "Issue открыта снова", refresh, () -> IssueActions.setState(a.api, full, number, true, "")); return; }
        LinearLayout form = k.form();
        final RadioGroup why = pr ? null : k.radios(form, new String[]{"Выполнена", "Не будет сделано"}, 0);
        if (pr) k.line(form, "Pull Request будет закрыт без слияния.", 13, false, a.TEXT);
        k.form(pr ? "Закрыть PR?" : "Закрыть Issue?", "Закрыть", form, perm(pr), pr ? "PR закрыт" : "Issue закрыта", refresh, () -> {
            final String reason = pr ? "" : (SettingsKit.selected(why) == 1 ? "not_planned" : "completed");
            return () -> IssueActions.setState(a.api, full, number, false, reason);
        });
    }

    void lock(String full, int number, boolean locked, boolean pr, Runnable refresh) {
        if (locked) { k.run(perm(pr), "Обсуждение разблокировано", refresh, () -> IssueActions.unlock(a.api, full, number)); return; }
        LinearLayout form = k.form();
        final RadioGroup reasons = k.radios(form, new String[]{"Без причины", "Не по теме", "Слишком эмоционально", "Решено", "Спам"}, 0);
        k.form("Заблокировать обсуждение?", "Заблокировать", form, perm(pr), "Обсуждение заблокировано", refresh, () -> {
            final String reason = IssueActions.LOCK_REASONS[SettingsKit.selected(reasons)];
            return () -> IssueActions.lock(a.api, full, number, reason);
        });
    }

    void editComment(String full, long id, String body, boolean pr, Runnable refresh) {
        LinearLayout form = k.form();
        final EditText text = k.field(form, "Комментарий в Markdown", body, true);
        text.setMinLines(4);
        k.form("Изменить комментарий", "Сохранить", form, perm(pr), "Комментарий изменён", refresh, () -> {
            final String value = text.getText().toString().trim();
            if (value.isEmpty()) throw new IllegalArgumentException("Комментарий пустой");
            return () -> IssueActions.editComment(a.api, full, id, value);
        });
    }

    void deleteComment(String full, long id, boolean pr, Runnable refresh) {
        k.confirm("Удалить комментарий?", "Это действие нельзя отменить.", "Удалить",
            () -> k.run(perm(pr), "Комментарий удалён", refresh, () -> IssueActions.deleteComment(a.api, full, id)));
    }

    void reviewers(String full, int number, Runnable refresh) {
        LinearLayout form = k.form();
        final EditText names = k.field(form, "Логины через запятую", "", false);
        k.form("Запросить ревью", "Запросить", form, "Pull requests", "Ревью запрошено", refresh, () -> {
            final List<String> list = IssueActions.logins(names.getText().toString());
            return () -> IssueActions.requestReviewers(a.api, full, number, list);
        });
    }

    void updateBranch(String full, int number, Runnable refresh) {
        k.confirm("Обновить ветку PR?", "В ветку Pull Request будет влита базовая ветка.", "Обновить",
            () -> k.run("Contents", "Ветка обновляется", refresh, () -> IssueActions.updateBranch(a.api, full, number)));
    }

    void ready(String nodeId, boolean draft, Runnable refresh) {
        k.run("Pull requests", draft ? "PR стал черновиком" : "PR готов к ревью", refresh, () -> IssueActions.setDraft(a.api, nodeId, draft));
    }

    void autoMerge(String nodeId, boolean enabled, Runnable refresh) {
        if (enabled) { k.run("Pull requests", "Автослияние выключено", refresh, () -> IssueActions.autoMerge(a.api, nodeId, false, "")); return; }
        LinearLayout form = k.form();
        k.line(form, "Pull Request сольётся сам, когда пройдут обязательные проверки и ревью.", 13, false, a.TEXT);
        final RadioGroup method = k.radios(form, new String[]{"Squash", "Merge commit", "Rebase"}, 0);
        k.form("Автослияние", "Включить", form, "Pull requests", "Автослияние включено", refresh, () -> {
            final String m = IssueActions.MERGE_METHODS[SettingsKit.selected(method)];
            return () -> IssueActions.autoMerge(a.api, nodeId, true, m);
        });
    }

    void threads(String full, int number) {
        a.setCurrentScreen(() -> threads(full, number));
        a.shell("Ветки ревью", true);
        a.repoSectionHeader(full, "Ветки ревью", "#" + number, R.drawable.ic_pull_request);
        if (!a.isSignedIn()) { a.accountRequiredCard("Подключите GitHub, чтобы видеть ветки ревью."); return; }
        k.load("Pull requests", () -> IssueActions.threads(a.api, full, number), list -> {
            if (list.isEmpty()) { k.note("В этом Pull Request нет обсуждений кода."); return; }
            for (IssueActions.Thread t : list) {
                LinearLayout row = k.entry();
                k.line(row, t.path + (t.line > 0 ? ":" + t.line : ""), 14, true, a.TEXT);
                k.line(row, (t.resolved ? "Решено" : "Открыто") + (t.outdated ? " · устарело" : "") + " · " + t.author, 12, false, t.resolved ? a.MUTED : 0xFFB07010);
                if (!t.body.isEmpty()) k.line(row, t.body, 13, false, a.TEXT);
                LinearLayout buttons = k.buttons(row);
                k.small(buttons, t.resolved ? "Вернуть в работу" : "Решено", () -> k.run("Pull requests", null, () -> threads(full, number), () -> IssueActions.resolveThread(a.api, t.id, !t.resolved)));
                k.small(buttons, "Ответить", () -> reply(full, number, t));
                a.content.addView(row);
            }
        });
    }

    private void reply(String full, int number, IssueActions.Thread t) {
        LinearLayout form = k.form();
        final EditText text = k.field(form, "Ответ в Markdown", "", true);
        text.setMinLines(4);
        k.form("Ответить в ветке", "Отправить", form, "Pull requests", "Ответ отправлен", () -> threads(full, number), () -> {
            final String value = text.getText().toString().trim();
            if (value.isEmpty()) throw new IllegalArgumentException("Ответ пустой");
            return () -> IssueActions.replyToThread(a.api, full, number, t.commentId, value);
        });
    }
}

package app.githubble.mobile.locale;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import app.githubble.mobile.ui.SheetDialog;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

public final class LocaleChooser {
    private final Activity activity;
    private final InterfaceLocales locales;
    private final Executor io;
    private final Runnable redraw;
    private boolean busy;
    private SheetDialog displayedPicker;
    private boolean triedCatalogue;

    public LocaleChooser(Activity activity, InterfaceLocales locales, Executor io, Runnable redraw) {
        this.activity=activity; this.locales=locales; this.io=io; this.redraw=redraw;
    }
    static String label(String source) { return InterfaceLocales.text(source); }
    public void open() {
        if (busy) { toast("Скачивание…"); return; }
        picker();
        if (!triedCatalogue && locales.options().size()<=2) {
            triedCatalogue=true;
            final SheetDialog original=displayedPicker;
            io.execute(()->{
                try { locales.refresh(); }
                catch (Exception ex) { return; }
                activity.runOnUiThread(()->{
                    if (live() && !busy && original==displayedPicker && original.isShowing()) {
                        original.dismiss();
                        picker();
                    }
                });
            });
        }
    }
    private void picker() {
        if (!live()) return;
        List<InterfaceLocales.Entry> items=locales.options();
        String[] labels=new String[items.size()];
        for (int i=0;i<labels.length;i++) {
            InterfaceLocales.Entry e=items.get(i);
            String status=locales.active().equals(e.id) ? "Выбранный язык"
                    :e.builtin()?"Встроенный":locales.installed(e)?"Доступно офлайн":"Нужно скачать";
            labels[i]=e.name+" · "+label(status);
        }
        displayedPicker=new SheetDialog.Builder(activity).setTitle(label("Язык приложения"))
                .setMessage(label("Сохранённый пакет применяется без интернета")+"\n"
                        +label("Часть экранов пока использует базовый язык"))
                .setItems(labels,(dialog,which)->{dialog.dismiss(); choose(items.get(which));})
                .setPositiveButton(label("Скачать языки"),(d,w)->batch())
                .setNeutralButton(label("Обновить каталог"),(d,w)->refresh())
                .setNegativeButton(label("Закрыть"),null).show();
    }
    public void source() {
        try { activity.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(InterfaceLocales.sourcePage()))); }
        catch (android.content.ActivityNotFoundException ex) { toast("Ошибка"); }
    }
    private void choose(InterfaceLocales.Entry entry) {
        if (busy || locales.active().equals(entry.id)) return;
        boolean fetch=!locales.installed(entry);
        busy=true;
        if (fetch) toast("Скачивание…");
        io.execute(()->{
            boolean ok;
            try { if (fetch) locales.download(entry); locales.select(entry.id); ok=true; }
            catch (Exception ex) { ok=false; }
            final boolean success=ok;
            activity.runOnUiThread(()->{
                busy=false;
                if (!live()) return;
                if (success) redraw.run();
                else { toast(fetch?"Не удалось скачать языковой пакет":"Язык не изменён"); picker(); }
            });
        });
    }
    private void refresh() {
        if (busy) return;
        busy=true; toast("Скачивание…");
        io.execute(()->{
            boolean ok;
            try { locales.refresh(); ok=true; }
            catch (Exception ex) { ok=false; }
            final boolean success=ok;
            activity.runOnUiThread(()->{
                busy=false;
                if (!live()) return;
                if (!success) toast("Не удалось обновить каталог");
                picker();
            });
        });
    }
    private void batch() {
        if (busy || !live()) return;
        List<InterfaceLocales.Entry> available=new ArrayList<>();
        for (InterfaceLocales.Entry entry:locales.options())
            if (!entry.builtin() && !locales.installed(entry)) available.add(entry);
        if (available.isEmpty()) { if (locales.options().size()<=2) refresh(); else { toast("Доступно офлайн"); picker(); } return; }
        String[] names=new String[available.size()];
        boolean[] checked=new boolean[names.length];
        for (int i=0;i<names.length;i++) names[i]=available.get(i).name;
        new SheetDialog.Builder(activity).setTitle(label("Выберите языки"))
                .setMessage(label("Загрузка не меняет выбранный язык"))
                .setMultiChoiceItems(names,checked,(d,w,c)->checked[w]=c)
                .setPositiveButton(label("Скачать"),(d,w)->{
                    List<InterfaceLocales.Entry> selected=new ArrayList<>();
                    for (int i=0;i<checked.length;i++) if(checked[i]) selected.add(available.get(i));
                    if (selected.isEmpty()) picker(); else downloadBatch(selected);
                })
                .setNegativeButton(label("Отмена"),(d,w)->picker()).show();
    }
    private void downloadBatch(List<InterfaceLocales.Entry> entries) {
        busy=true; toast("Скачивание…");
        io.execute(()->{
            int failures=0;
            for (InterfaceLocales.Entry entry:entries) {
                try { locales.download(entry); } catch (Exception ex) { failures++; }
            }
            final boolean success=failures==0;
            activity.runOnUiThread(()->{
                busy=false;
                if (!live()) return;
                toast(success?"Языки скачаны":"Некоторые языки не скачались"); picker();
            });
        });
    }
    private boolean live() { return !activity.isFinishing()&&!activity.isDestroyed(); }
    private void toast(String key) { if(live()) Toast.makeText(activity,label(key),Toast.LENGTH_SHORT).show(); }
}

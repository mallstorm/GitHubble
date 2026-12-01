package app.githubble.mobile;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs against the actual minified Release. No test-only keep rules or app-class references. */
public final class R8SmokeInstrumentation extends Instrumentation {
  @Override
  public void onCreate(Bundle arguments) {
    super.onCreate(arguments);
    start();
  }

  @Override
  public void onStart() {
    Bundle result = new Bundle();
    Activity activity = null;
    int code = 0;
    try {
      stage("Launch minified MainActivity");
      seedMarkdown();
      Intent launch =
          new Intent()
              .setClassName(
                  getTargetContext().getPackageName(), "app.githubble.mobile.MainActivity")
              .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
      activity = startActivitySync(launch);
      waitForIdleSync();
      final Activity app = activity;
      assertVisible(app, "Главная");
      click(app, "Настройки");
      assertVisible(app, "Hubble Agent");
      click(app, "Чат");
      assertVisible(app, "Hubble Agent");
      assertVisible(app, "Проверка Markdown");
      assertVisible(app, "Результат");
      runOnMainSync(()->{if(find(app.getWindow().getDecorView(),"План")!=null)throw new AssertionError("Plan control remains in Release");});
      result.putString("result", "PASS: minified Release UI");

    } catch (Throwable error) {
      android.util.Log.e("AndroidRuntime", "R8 Release smoke failed", error);
      Throwable cause = error;
      while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
      StackTraceElement[] frames = cause.getStackTrace();
      result.putString("result", "FAIL: " + cause + " at " + Arrays.toString(frames));
      code = -1;
    } finally {
      if (activity != null) {
        final Activity app = activity;
        runOnMainSync(app::finish);
      }
    }
    finish(code, result);
  }

  private void stage(String message) {
    Bundle status = new Bundle();
    status.putString("stage", message);
    sendStatus(1, status);
  }

  /** Seed the persisted user-data contract without referencing renamed application classes. */
  private void seedMarkdown() throws Exception {
    String thread="r8-markdown-fixture";
    String prefix="account_"+android.util.Base64.encodeToString("guest".getBytes(StandardCharsets.UTF_8),android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING)+"_";
    String source="# Проверка Markdown\n\n| Раздел | Результат |\n| --- | --- |\n| R8 | Сохранён |\n\n- [x] Таблица\n\n```java\nreturn true;\n```\n";
    JSONArray messages=new JSONArray().put(new JSONObject().put("role","agent").put("body",source).put("at",1));
    getTargetContext().getSharedPreferences("githubble_ai_workspace_v1",0).edit()
        .putString(prefix+"active_thread",thread)
        .putString(prefix+"thread_index",new JSONArray().put(new JSONObject().put("id",thread).put("title","Новый диалог").put("updated",1)).toString())
        .putString(prefix+"thread_"+thread,messages.toString()).commit();
  }

  private void assertVisible(Activity app, String text) throws Exception {
    for (int i = 0; i < 60; i++) {
      final boolean[] found = {false};
      runOnMainSync(() -> found[0] = find(app.getWindow().getDecorView(), text) != null);
      if (found[0]) return;
      Thread.sleep(100);
    }
    throw new AssertionError("Minified UI missing: " + text);
  }

  private void click(Activity app, String text) throws Exception {
    assertVisible(app, text);
    runOnMainSync(
        () -> {
          View node = find(app.getWindow().getDecorView(), text);
          while (node != null && !node.isClickable())
            node = node.getParent() instanceof View ? (View) node.getParent() : null;
          if (node == null || !node.performClick())
            throw new AssertionError("Cannot click: " + text);
        });
    waitForIdleSync();
  }

  private static View find(View view, String text) {
    if (view.getVisibility() != View.VISIBLE) return null;
    if (view instanceof TextView && text.equals(((TextView) view).getText().toString()))
      return view;
    if (view.getContentDescription() != null
        && text.equals(view.getContentDescription().toString())) return view;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) {
        View hit = find(group.getChildAt(i), text);
        if (hit != null) return hit;
      }
    }
    return null;
  }
}

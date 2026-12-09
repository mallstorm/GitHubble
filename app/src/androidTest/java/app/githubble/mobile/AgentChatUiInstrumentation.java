package app.githubble.mobile;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;
import app.githubble.mobile.agent.*;
import app.githubble.mobile.ui.AgentRunView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Credential-free Android integration and screenshots of the actual production chat components. */
public final class AgentChatUiInstrumentation extends Instrumentation {
  @Override
  public void onCreate(Bundle args) {
    super.onCreate(args);
    start();
  }

  @Override
  public void onStart() {
    Bundle result = new Bundle();
    int status = 0;
    AgentChatPreviewActivity app = null;
    try {
      if (!new app.githubble.mobile.security.SecureStore(getTargetContext())
          .get("github_token")
          .isEmpty()) throw new AssertionError("Clean test profile required");
      verifyRepositoryQuestionDispatch();
      storage(); // Creates the legacy v3 archive fixture before any test opens its v4 database.
      UnifiedAgentUiChecks.run(getTargetContext());
      File directory = getTargetContext().getExternalFilesDir("agent-ui");
      if (directory == null || (!directory.isDirectory() && !directory.mkdirs()))
        throw new AssertionError("Screenshot directory unavailable");
      for (String theme : new String[] {"light", "dark", "beige", "blue"})
        for (String scale : new String[] {"1.0", "1.5"}) {
          shell("settings put system font_scale " + scale);
          shell("settings put secure show_ime_with_hard_keyboard 1");
          for (int i = 0;
              i < 100
                  && Math.abs(
                          getTargetContext().getResources().getConfiguration().fontScale
                              - Float.parseFloat(scale))
                      > .05f;
              i++) SystemClock.sleep(50);
          app =
              (AgentChatPreviewActivity)
                  startActivitySync(
                      new Intent()
                          .setClassName(
                              getTargetContext().getPackageName(),
                              "app.githubble.mobile.AgentChatPreviewActivity")
                          .putExtra("theme", theme)
                          .addFlags(
                              Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
          waitForIdleSync();
          SystemClock.sleep(350);
          if (theme.equals("light") && scale.equals("1.0")) {
            verifyDnsRoutingScreen(app);
            verifyNativeTools(app);ChangeReviewUiChecks.run(this,app);
          Stage3UiChecks.run(this,app);}
          if(theme.equals("blue")&&scale.equals("1.0"))ThemeUiChecks.run(this,app);
          if(theme.equals("light")||theme.equals("blue"))RepositoryUiChecks.run(this,app);
          AgentChatPreviewActivity current = app;
          main(
              () -> {
                View root = current.getWindow().getDecorView();
                check(find(root, "План") == null, "Plan button remains visible");
                check(input(root) != null, "Composer missing");
              });
          capture(directory, theme, scale, "empty");
          main(current::showActive);
          waitForIdleSync();
          SystemClock.sleep(300);
          main(
              () -> {
                View root = current.getWindow().getDecorView();
                AgentRunView run = findClass(root, AgentRunView.class);
                check(run != null, "Task disclosure missing");
                run.requestRectangleOnScreen(new Rect(0, 0, run.getWidth(), run.getHeight()), true);
                check(
                    find(root, " +150") != null && find(root, " −0") != null,
                    "Actual file line counts missing");
                input(root).setText("Сохранённый черновик");
                EditText edit = input(root);
                current.refreshFixture();
                check(edit == input(root), "Task refresh replaced the composer");
                check(
                    edit.getText().toString().equals("Сохранённый черновик"),
                    "Draft lost during update");
              });
          waitForIdleSync();
          SystemClock.sleep(220);
          capture(directory, theme, scale, "active");
          long elapsed = app.run.snapshot().getLong("elapsed_ms");
          SystemClock.sleep(1100);
          check(app.run.snapshot().getLong("elapsed_ms") >= elapsed + 900, "Task clock stopped");
          if (theme.equals("light") && scale.equals("1.0")) {
            String id = app.run.id;
            ActivityMonitor monitor =
                addMonitor(AgentChatPreviewActivity.class.getName(), null, false);
            main(app::recreate);
            Activity restored = monitor.waitForActivityWithTimeout(8000);
            removeMonitor(monitor);
            check(restored instanceof AgentChatPreviewActivity, "Activity did not restore");
            app = (AgentChatPreviewActivity) restored;
            waitForIdleSync();
            check(
                app.run.id.equals(id) && app.run.snapshot().getLong("elapsed_ms") >= elapsed,
                "Task reset after Activity recreation");
          }
          AgentChatPreviewActivity active = app;
          main(
              () -> {
                View stop = findDescription(active.getWindow().getDecorView(), "Остановить запрос");
                check(stop != null && stop.performClick(), "Stop control missing");
                check(
                    active.run.snapshot().optString("state").equals("cancelled"),
                    "Stop did not update task state");
              });
          main(active::showReport);
          waitForIdleSync();
          SystemClock.sleep(220);
          main(active::document);
          waitForIdleSync();
          SystemClock.sleep(250);
          check(accessible("Сопоставление"), "Markdown heading not rendered");
          check(accessible("Стало"), "Table header missing");
          capture(directory, theme, scale, "document");
          clickAccessible("Markdown");
          SystemClock.sleep(220);
          check(accessible("# Отчёт"), "Markdown source unavailable");
          capture(directory, theme, scale, "source");
          clickAccessible("Закрыть");
          SystemClock.sleep(200);
          main(() -> active.openDiff(""));
          waitForIdleSync();
          SystemClock.sleep(250);
          check(accessible("Изменения"), "Diff tabs missing");
          capture(directory, theme, scale, "diff");
          clickAccessible("После");
          SystemClock.sleep(150);
          check(accessible("Строка отчёта 150"), "Full after-version truncated");
          clickAccessible("Закрыть");
          SystemClock.sleep(200);
          main(active::showEmpty);
          waitForIdleSync();
          main(
              () -> {
                EditText edit = input(active.getWindow().getDecorView());
                edit.requestFocus();
                edit.performClick();
              });
          for (int i = 0; i < 50 && !imeVisible(active); i++) SystemClock.sleep(100);
          check(imeVisible(active), "Keyboard did not open");
          main(
              () -> {
                View root = active.getWindow().getDecorView();
                View send = findDescription(root, "Отправить");
                check(send != null, "Send control missing");
                Rect visible = new Rect();
                check(send.getGlobalVisibleRect(visible), "Composer hidden by keyboard");
                Rect window = new Rect();
                root.getWindowVisibleDisplayFrame(window);
                check(
                    visible.bottom <= window.bottom + 4 && visible.height() >= send.getHeight() - 4,
                    "Send control overlaps keyboard");
              });
          // Insets can become visible before the IME publishes its first rendered buffer.
          SystemClock.sleep(1500);
          capture(directory, theme, scale, "keyboard");
          shell("input keyevent 4");
          main(active::finish);
          app = null;
          waitForIdleSync();
        }
      result.putString(
          "result",
          "PASS: agent chat UI; storage migration; native tools; 4 themes; 2 font scales; timer;"
              + " recreation; composer; Markdown; diff; IME");
    } catch (Throwable e) {
      android.util.Log.e("AndroidRuntime", "Agent chat UI failed", e);
      result.putString("result", "FAIL: " + e);
      status = -1;
    } finally {
      if (app != null) {
        Activity current = app;
        main(current::finish);
      }
    }
    finish(status, result);
  }

  private void storage() throws Exception {
    File path = getTargetContext().getDatabasePath("git-agent-chat-archive.db");
    path.getParentFile().mkdirs();
    android.database.sqlite.SQLiteDatabase db =
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null);
    if (db.getVersion() == 0) {
      db.execSQL(
          "CREATE TABLE archived_messages(id TEXT PRIMARY KEY,owner TEXT NOT NULL,thread TEXT NOT"
              + " NULL,at INTEGER NOT NULL,role TEXT NOT NULL,body TEXT NOT NULL,operations TEXT"
              + " NOT NULL DEFAULT '[]',attachments TEXT NOT NULL DEFAULT '[]')");
      db.execSQL(
          "INSERT INTO archived_messages(id,owner,thread,at,role,body)"
              + " VALUES('old','migration','old-thread',1,'agent','preserved legacy message')");
      db.setVersion(3);
    }
    db.close();
    AgentConversationArchive archive = new AgentConversationArchive(getTargetContext());
    check(
        archive
            .read("migration", "old-thread", 10)
            .getJSONObject(0)
            .getString("body")
            .equals("preserved legacy message"),
        "Archive migration lost history");
    archive.close();
    AgentProjectStore store = new AgentProjectStore(getTargetContext());
    String owner = "storage-preview", thread = store.newConversation(owner);
    String longReply = "  Длинный отчёт  \n\n" + "данные ".repeat(1800) + "\n\n";
    store.appendToConversation(owner, thread, "agent", longReply);
    check(
        store.messages(owner, thread).getJSONObject(0).getString("body").equals(longReply),
        "Long Markdown report changed during storage");
    AgentRun run = new AgentRun(owner, thread, SystemClock::elapsedRealtime);
    run.model("fixture");
    run.finish("succeeded", "Готово");
    store.upsertRun(owner, thread, run.snapshot());
    for (int i = 0; i < 81; i++)
      store.appendToConversation(owner, thread, "user", "Archive fixture " + i);
    JSONArray history = store.fullHistory(owner, thread, 1000);
    boolean found = false;
    for (int i = 0; i < history.length(); i++) {
      JSONObject r = history.getJSONObject(i).optJSONObject("run");
      if (r != null && run.id.equals(r.optString("id"))) found = true;
    }
    check(found, "Archived task metadata lost");
    AgentDiffStore diffs = new AgentDiffStore(getTargetContext());
    String removed = diffs.save(owner, thread, "removed.txt", "old", "new");
    String otherThread = store.newConversation(owner);
    String retained = diffs.save(owner, otherThread, "retained.txt", null, "keep");
    store.deleteConversation(owner, thread);
    AgentProjectStore lateWorker = new AgentProjectStore(getTargetContext());
    lateWorker.upsertRun(owner, thread, run.snapshot());
    lateWorker.appendToConversation(owner, thread, "agent", "late response");
    check(
        store.messages(owner, thread).length() == 0,
        "Late worker resurrected deleted conversation history");
    boolean unreadable = false, lateWriteRejected = false;
    try {
      new AgentDiffStore(getTargetContext()).read(owner, thread, removed);
    } catch (IllegalStateException expected) {
      unreadable = true;
    }
    try {
      new AgentDiffStore(getTargetContext()).save(owner, thread, "late.txt", null, "late");
    } catch (IllegalStateException expected) {
      lateWriteRejected = true;
    }
    check(unreadable && lateWriteRejected, "Deleted conversation diff was retained or resurrected");
    check(
        diffs.read(owner, otherThread, retained).getString("after").equals("keep"),
        "Deleting a conversation affected another conversation");
    File[] snapshotFiles = new File(getTargetContext().getFilesDir(), "agent-diffs").listFiles();
    boolean removedFileExists = false;
    if (snapshotFiles != null)
      for (File directory : snapshotFiles)
        if (new File(directory, removed + ".json").exists()) removedFileExists = true;
    check(!removedFileExists, "Deleted snapshot bytes remain on disk");
    store.deleteConversation(owner, otherThread);
    // Regression: an empty draft can have a Workspace binding. "New chat" must
    // re-use the draft without re-attaching agent-sandbox.
    String isolated = "workspace-regression-" + java.util.UUID.randomUUID();
    WorkspaceHub hub = new WorkspaceHub(getTargetContext());
    String sandbox = hub.create(isolated, "agent-sandbox").getString("id");
    String retainedWorkspace = hub.create(isolated, "do-not-delete").getString("id");
    String firstChat = store.activeConversation(isolated);
    store.save(new AgentProjectStore.Project(isolated, "agent-sandbox", "", "main", sandbox));
    check(firstChat.equals(store.newConversation(isolated)),
        "New-chat reused an empty draft with a stale Workspace binding");
    check(store.project(isolated).workspaceId.isEmpty(),
        "Agent-sandbox was re-attached when creating a project-free chat");

    store.save(new AgentProjectStore.Project(isolated, "agent-sandbox",
        "owner/remote-repo", "main", sandbox));
    store.appendToConversation(isolated, firstChat, "user", "Preserved chat history");
    String secondChat = store.newConversation(isolated);
    store.save(new AgentProjectStore.Project(isolated, "agent-sandbox", "", "main", sandbox));
    store.appendToConversation(isolated, secondChat, "user", "Second chat remains");
    String unrelated = "workspace-foreign-" + java.util.UUID.randomUUID();
    String foreignChat = store.activeConversation(unrelated);
    store.save(new AgentProjectStore.Project(unrelated, "foreign", "", "main", sandbox));
    check(store.detachWorkspaceEverywhere(isolated, sandbox) == 2,
        "Deletion did not unlink every chat referencing the selected Workspace");
    check(store.projectForChat(isolated, firstChat).workspaceId.isEmpty()
        && store.projectForChat(isolated, secondChat).workspaceId.isEmpty(),
        "Workspace association resurrected after bulk detachment");
    check("owner/remote-repo".equals(store.projectForChat(isolated, firstChat).repository),
        "Unlinking local files also disconnected the GitHub repository");
    check(store.messages(isolated, firstChat).length() == 1
        && store.messages(isolated, secondChat).length() == 1,
        "Unlinking Workspace destroyed conversation history");
    check(sandbox.equals(store.projectForChat(unrelated, foreignChat).workspaceId),
        "Workspace detachment crossed account boundaries");
    app.githubble.mobile.memory.MemoryHub memories =
        new app.githubble.mobile.memory.MemoryHub(getTargetContext());
    memories.add(isolated, sandbox, firstChat, "Sandbox project memory", "project", "sandbox", false, 80);
    memories.add(isolated, "", firstChat, "Global memory unaffected", "fact", "global", false, 80);
    check(memories.clearWorkspace(isolated, sandbox) == 1,
        "Full deletion did not remove the selected Workspace memory");
    check(memories.list(isolated, "").length() == 1,
        "Full deletion removed global account memory");
    memories.clear(isolated);
    memories.close();
    hub.deleteLocal(isolated, sandbox);
    check(hub.list(isolated).length() == 1 &&
        retainedWorkspace.equals(hub.list(isolated).getJSONObject(0).getString("id")),
        "Local deletion removed another Workspace or failed to remove the selected one");
  }

  public void verifyNativeTools(AgentChatPreviewActivity activity) throws Exception {
    AgentProjectStore store = new AgentProjectStore(getTargetContext());
    WorkspaceHub workspace = new WorkspaceHub(getTargetContext());
    String owner = "tools-preview-" + java.util.UUID.randomUUID(),
        thread = store.activeConversation(owner);
    AgentRun run = new AgentRun(owner, thread, SystemClock::elapsedRealtime);
    NativeAgentToolHost host =
        new NativeAgentToolHost(
                activity,
                null,
                null,
                workspace,
                store,
                owner,
                thread,
                store.project(owner),
                false,
                true,
                false,
                () -> AgentPermissionPolicy.LOCAL_AUTO,
                () -> {},
                () -> {})
            .withRun(run);
    check(!host.catalog().contains("\nLOCAL READ"), "Unavailable Workspace tools advertised");
    java.util.concurrent.atomic.AtomicInteger turns =
        new java.util.concurrent.atomic.AtomicInteger();
    String reply =
        ProjectRuntime.analyze(
            prompt -> {
              int turn = turns.getAndIncrement();
              if (turn == 0)
                return new JSONObject()
                    .put(
                        "tools",
                        new JSONArray()
                            .put(
                                new JSONObject()
                                    .put("name", "create_workspace")
                                    .put("args", new JSONObject().put("name", "Fixture"))))
                    .toString();
              if (turn == 1) {
                JSONObject file =
                    new JSONObject()
                        .put("path", "docs/report.md")
                        .put("content", AgentChatPreviewActivity.source());
                JSONObject args =
                    new JSONObject()
                        .put("summary", "Fixture")
                        .put("files", new JSONArray().put(file));
                JSONObject call = new JSONObject().put("name", "write_files").put("args", args);
                return new JSONObject().put("tools", new JSONArray().put(call)).toString();
              }
              return "{\"answer\":\"Готово\"}";
            },
            null,
            workspace,
            owner,
            "",
            "main",
            "",
            "Create fixture",
            "",
            false,
            true,
            () -> {},
            host,
            new ProjectRuntime.Listener() {
              public void round(int n) {
                run.round(n);
              }

              public String started(String name, JSONObject args) {
                return run.begin(name, args);
              }

              public void completed(String id, String state, String error) {
                run.result(id, state, error);
              }
            });
    run.finish("succeeded", "Готово");
    check(reply.equals("Готово"), "Native tool loop incomplete");
    String id = store.project(owner).workspaceId;
    check(
        new TaskGitService(new File(activity.getFilesDir(),"task-changes"),store,workspace,owner,thread,null,true,()->{}).tools()
            .snapshot("docs/report.md").text.equals(AgentChatPreviewActivity.source()),
        "Host did not apply the task overlay");
    check(!workspace.file(owner,id,"docs/report.md").exists(),"Agent wrote a shared Workspace file instead of its overlay");
    JSONObject file =
        run.snapshot()
            .getJSONArray("operations")
            .getJSONObject(1)
            .getJSONArray("files")
            .getJSONObject(0);
    check(file.getInt("added") == 150 && file.getInt("removed") == 0, "Host line counts incorrect");
    check(
        new AgentDiffStore(activity)
            .read(owner, thread, file.getString("diff_id"))
            .getString("after")
            .equals(AgentChatPreviewActivity.source()),
        "Diff snapshot differs from actual write");
  }

  private void main(Runnable action) {
    AtomicReference<Throwable> failure = new AtomicReference<>();
    runOnMainSync(
        () -> {
          try {
            action.run();
          } catch (Throwable e) {
            failure.set(e);
          }
        });
    if (failure.get() != null) throw new AssertionError(failure.get());
  }

  /** Exercise the actual pre-send classifier on Android ICU, not only on a host JVM. */
  private void verifyDnsRoutingScreen(Activity activity) {
    main(() -> {
      app.githubble.mobile.network.AiNetwork.initialize(activity);
      app.githubble.mobile.network.DnsSettings previous = app.githubble.mobile.network.AiNetwork.dnsSettings();
      String name = "DNS Emulator Fixture";
      String endpoint = "https://dns.example.com/dns-query";
      java.util.ArrayDeque<Runnable> tasks = new java.util.ArrayDeque<>();
      android.app.Dialog dialog = null;
      app.githubble.mobile.network.AiNetwork.save("system","");
      app.githubble.mobile.network.AiNetwork.upsertDns("",name,"doh",endpoint,"","");
      try {
        dialog = new app.githubble.mobile.ui.DnsRoutingScreen(activity,
            new app.githubble.mobile.ui.GitAgentUi(activity, android.graphics.Color.WHITE),
            tasks::addLast).show();
        View root = dialog.getWindow().getDecorView();
        tasks.removeFirst().run(); // Local snapshot only.
        check(find(root, "Текущий DNS") != null, "DNS current section missing");
        check(find(root, "Мои DNS") != null && find(root, "Добавить свой профиль") != null,
            "DNS local profiles section missing");
        check(find(root,"Источник каталога") == null, "Catalogue not collapsed initially");
        clickDns(root,"Каталог");
        check(find(root,"Источник каталога") != null, "Catalogue section did not open");
        clickDns(root,"Диагностика");
        check(find(root,"Проверить домен") != null, "Diagnostics section did not open");
        clickDns(root,name);
        TextView checkButton = (TextView) find(root,"Проверить этот DNS");
        check(checkButton != null && checkButton.getMinHeight() >=
            Math.round(48 * activity.getResources().getDisplayMetrics().density),
            "DNS check button is missing or too small");
        clickDns(root,"Применить");
        check(endpoint.equals(app.githubble.mobile.network.AiNetwork.dnsSettings().getEndpoint()),
            "Apply did not pin the resolver");
        check(find(root,"DOH · Применён") != null, "Applied profile is not marked");
        app.githubble.mobile.network.AiNetwork.save("system","");
        int queued = tasks.size();
        clickDns(root,"Проверить этот DNS");
        check(tasks.size() == queued + 1, "Checking did not enqueue a resolver request");
        check("system".equals(app.githubble.mobile.network.AiNetwork.dnsSettings().getMode()),
            "Checking unexpectedly changed active DNS");
        tasks.clear(); // No live network in this instrumented UI test.
      } finally {
        if(dialog != null)dialog.dismiss();
        for(app.githubble.mobile.network.DnsProfile profile:app.githubble.mobile.network.AiNetwork.dnsProfiles().getLocalProfiles())
          if(name.equals(profile.getName()))app.githubble.mobile.network.AiNetwork.removeDns(profile.getId());
        app.githubble.mobile.network.AiNetwork.save(previous.getMode(),previous.getEndpoint());
      }
    });
  }

  private static void clickDns(View root,String label) {
    View target=find(root,label);
    while(target!=null&&!target.isClickable()&&target.getParent() instanceof View)
      target=(View)target.getParent();
    check(target!=null&&target.isClickable()&&target.performClick(),"DNS control not clickable: "+label);
  }

  private static void verifyRepositoryQuestionDispatch() {
    String cotton = "Репозиторий Cotton видишь?";
    check(cotton.equals(DirectAnswers.repositoryQuery(cotton, new JSONArray())),
        "Exact Android repository lookup did not route");
    check(DirectAnswers.isRepositoryLookup(cotton), "Exact lookup fell back to inventory");
    check(DirectAnswers.handles("Сколько репозиториев видно?"),
        "Android classifier did not recognise Russian inventory");
    check(!DirectAnswers.isRepositoryLookup("Покажи все репозитории"),
        "Inventory was incorrectly classified as a single repo");
    check(DirectAnswers.repositoryQuery("Привет", new JSONArray()) == null,
        "Ordinary chat was intercepted by GitHub lookup");
    android.util.Log.i("GitHubbleAgent", "PASS: Android ICU repository lookup and ordinary chat");
  }

  private static void check(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  private void shell(String command) throws Exception {
    try (ParcelFileDescriptor p = getUiAutomation().executeShellCommand(command);
        java.io.InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(p)) {
      while (in.read() != -1) {}
    }
  }

  private void capture(File dir, String theme, String scale, String mode) throws Exception {
    Bitmap image = getUiAutomation().takeScreenshot();
    check(image != null, "No screenshot");
    try (FileOutputStream out =
        new FileOutputStream(new File(dir, theme + "-" + scale + "-" + mode + ".png"))) {
      check(image.compress(Bitmap.CompressFormat.PNG, 100, out), "PNG failed");
    } finally {
      image.recycle();
    }
  }

  private boolean accessible(String text) {
    AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
    return root != null && !root.findAccessibilityNodeInfosByText(text).isEmpty();
  }

  private void clickAccessible(String text) {
    AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
    check(root != null, "No active window");
    for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(text)) {
      if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
    }
    throw new AssertionError("Action unavailable: " + text);
  }

  private boolean imeVisible(Activity activity) {
    AtomicReference<Boolean> visible = new AtomicReference<>(false);
    main(
        () -> {
          WindowInsets insets = activity.getWindow().getDecorView().getRootWindowInsets();
          visible.set(insets != null && insets.isVisible(WindowInsets.Type.ime()));
        });
    return visible.get();
  }

  private static View find(View view, String text) {
    if (view instanceof TextView && ((TextView) view).getText().toString().equals(text))
      return view;
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        View v = find(g.getChildAt(i), text);
        if (v != null) return v;
      }
    }
    return null;
  }

  private static View findDescription(View view, String text) {
    if (text.equals(
        view.getContentDescription() == null ? "" : view.getContentDescription().toString()))
      return view;
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        View v = findDescription(g.getChildAt(i), text);
        if (v != null) return v;
      }
    }
    return null;
  }

  private static EditText input(View view) {
    return findClass(view, EditText.class);
  }

  private static <T extends View> T findClass(View view, Class<T> type) {
    if (type.isInstance(view)) return type.cast(view);
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        T found = findClass(g.getChildAt(i), type);
        if (found != null) return found;
      }
    }
    return null;
  }
}

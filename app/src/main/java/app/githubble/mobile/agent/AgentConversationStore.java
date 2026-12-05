package app.githubble.mobile.agent;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Native OmniChat-style conversation repository, account isolated. Phase 1 chat is migrated once
 * into the first thread. All later messages are written to their pinned conversation ID.
 * Credentials and third-party tokens must never enter this store.
 */
public final class AgentConversationStore {
  private static final Object STORE_LOCK = new Object();
  private static final int MAX_THREADS = 60;
  private static final int MAX_MESSAGES = 80;
  private static final int MAX_BODY = 80000;
  private final SharedPreferences prefs;
  private final AgentConversationArchive archive;
  private final AgentDiffStore diffs;

  public AgentConversationStore(Context context) {
    prefs =
        context
            .getApplicationContext()
            .getSharedPreferences("githubble_ai_workspace_v1", Context.MODE_PRIVATE);
    archive = new AgentConversationArchive(context);
    diffs = new AgentDiffStore(context);
  }

  private static String account(String value) {
    if (value == null || value.trim().isEmpty())
      throw new IllegalArgumentException("Нет GitHub-аккаунта");
    return "account_"
        + Base64.encodeToString(
            value.getBytes(StandardCharsets.UTF_8),
            Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING)
        + "_";
  }

  private static String safeId(String id) {
    if (id == null || !id.matches("[a-zA-Z0-9_-]{8,64}"))
      throw new IllegalArgumentException("Некорректный ID диалога");
    return id;
  }

  private String key(String owner, String suffix) {
    return account(owner) + suffix;
  }

  private String transcriptKey(String owner, String id) {
    return key(owner, "thread_" + safeId(id));
  }

  private JSONArray readIndex(String owner) {
    try {
      return new JSONArray(prefs.getString(key(owner, "thread_index"), "[]"));
    } catch (Exception ignored) {
      return new JSONArray();
    }
  }

  private static String freshId() {
    return UUID.randomUUID().toString().replace("-", "");
  }

  /** Materializes an empty first thread, migrating legacy conversation without dropping text. */
  private void ensure(String owner) {
    String active = prefs.getString(key(owner, "active_thread"), "");
    JSONArray known = readIndex(owner);
    if (!active.isEmpty()
        && (contains(known, active) || prefs.getBoolean(key(owner, "pending_" + active), false)))
      return;
    if (known.length() > 0) {
      JSONObject newest = known.optJSONObject(0);
      if (newest != null) {
        prefs.edit().putString(key(owner, "active_thread"), newest.optString("id")).commit();
        return;
      }
    }
    String id = freshId();
    long now = System.currentTimeMillis();
    JSONArray index = new JSONArray();
    String legacy = prefs.getString(key(owner, "messages"), "[]");
    boolean hasLegacy = false;
    try {
      hasLegacy = new JSONArray(legacy).length() > 0;
    } catch (Exception ignored) {
    }
    if (hasLegacy) index.put(new JSONObjectBuilder(id, "Новый диалог", now).toJson());
    prefs
        .edit()
        .putString(key(owner, "thread_index"), index.toString())
        .putString(key(owner, "active_thread"), id)
        .putString(transcriptKey(owner, id), legacy)
        .putBoolean(key(owner, "pending_" + id), !hasLegacy)
        .putString(key(owner, "draft_thread"), hasLegacy ? "" : id)
        .remove(key(owner, "messages"))
        .commit();
  }

  private static boolean contains(JSONArray arr, String id) {
    for (int i = 0; i < arr.length(); i++) {
      JSONObject item = arr.optJSONObject(i);
      if (item != null && id.equals(item.optString("id"))) return true;
    }
    return false;
  }

  private static final class JSONObjectBuilder {
    final String id, title;
    final long at;

    JSONObjectBuilder(String id, String title, long at) {
      this.id = id;
      this.title = title;
      this.at = at;
    }

    JSONObject toJson() {
      try {
        return new JSONObject().put("id", id).put("title", title).put("updated", at);
      } catch (Exception error) {
        throw new IllegalStateException(error);
      }
    }
  }

  public String activeId(String owner) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      return prefs.getString(key(owner, "active_thread"), "");
    }
  }

  public JSONArray list(String owner) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      JSONArray visible = new JSONArray(), index = readIndex(owner);
      for (int i = 0; i < index.length(); i++) {
        JSONObject entry = index.optJSONObject(i);
        if (entry == null) continue;
        // Hide historical auto-created placeholders without deleting their stored data.
        if ("Новый диалог".equals(entry.optString("title"))
            && messages(owner, entry.optString("id")).length() == 0) continue;
        visible.put(entry);
      }
      return visible;
    }
  }

  public String newConversation(String owner) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      String current = activeId(owner);
      if (messages(owner, current).length() == 0) return current;
      String draft = prefs.getString(key(owner, "draft_thread"), "");
      if (!draft.isEmpty() && prefs.getBoolean(key(owner, "pending_" + draft), false)) {
        prefs.edit().putString(key(owner, "active_thread"), draft).commit();
        return draft;
      }
      if (list(owner).length() >= MAX_THREADS)
        throw new IllegalStateException("Достигнут лимит диалогов (" + MAX_THREADS + ")");
      String id = freshId();
      prefs
          .edit()
          .putString(key(owner, "active_thread"), id)
          .putBoolean(key(owner, "pending_" + id), true)
          .putString(key(owner, "draft_thread"), id)
          .putString(transcriptKey(owner, id), "[]")
          .commit();
      return id;
    }
  }

  /** A task always gets a fresh identity, even when the current conversation is an empty draft. */
  public String createTaskThread(String owner, String title, String id) {
    synchronized (STORE_LOCK) {
      ensure(owner);safeId(id);
      JSONArray index = readIndex(owner);
      index.put(new JSONObjectBuilder(id, title, System.currentTimeMillis()).toJson());
      if (!prefs.edit().putString(key(owner, "thread_index"), index.toString())
          .putString(key(owner, "active_thread"), id).putString(transcriptKey(owner, id), "[]").commit())
        throw new IllegalStateException("Не удалось создать обсуждение задачи");
      return id;
    }
  }

  public void openTaskThread(String owner,String id,String title) {
    synchronized(STORE_LOCK) {
      ensure(owner);safeId(id);
      JSONArray index=readIndex(owner);
      if(!contains(index,id)) {
        index.put(new JSONObjectBuilder(id,title,System.currentTimeMillis()).toJson());
        if(!prefs.edit().putString(key(owner,"thread_index"),index.toString()).commit())
          throw new IllegalStateException("Не удалось открыть задачу");
      }
      open(owner,id);
    }
  }

  public void open(String owner, String id) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      safeId(id);
      if (!contains(readIndex(owner), id)) throw new IllegalArgumentException("Диалог не найден");
      prefs.edit().putString(key(owner, "active_thread"), id).commit();
    }
  }

  public void rename(String owner, String id, String title) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      safeId(id);
      String value = title == null ? "" : title.trim();
      if (value.isEmpty()) throw new IllegalArgumentException("Введите название диалога");
      if (value.length() > 96) value = value.substring(0, 96);
      JSONArray existing = readIndex(owner), next = new JSONArray();
      boolean found = false;
      for (int i = 0; i < existing.length(); i++) {
        JSONObject entry = existing.optJSONObject(i);
        if (entry == null) continue;
        if (id.equals(entry.optString("id"))) {
          try {
            entry.put("title", value);
          } catch (Exception error) {
            throw new IllegalStateException(error);
          }
          found = true;
        }
        next.put(entry);
      }
      if (!found) throw new IllegalArgumentException("Диалог не найден");
      prefs.edit().putString(key(owner, "thread_index"), next.toString()).commit();
    }
  }

  public void delete(String owner, String id) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      safeId(id);
      diffs.deleteThread(owner, id);
      JSONArray existing = readIndex(owner), next = new JSONArray();
      for (int i = 0; i < existing.length(); i++) {
        JSONObject entry = existing.optJSONObject(i);
        if (entry != null && !id.equals(entry.optString("id"))) next.put(entry);
      }
      String selected = prefs.getString(key(owner, "active_thread"), "");
      SharedPreferences.Editor edit = prefs.edit();
      if (next.length() == 0) {
        String draft = prefs.getString(key(owner, "draft_thread"), "");
        if (!selected.equals(id) && prefs.getBoolean(key(owner, "pending_" + selected), false)) {
          // Keep the active unsent draft when deleting the last saved conversation.
        } else if (!draft.isEmpty()
            && !draft.equals(id)
            && prefs.getBoolean(key(owner, "pending_" + draft), false)) selected = draft;
        else selected = freshId();
        edit.putBoolean(key(owner, "pending_" + selected), true)
            .putString(key(owner, "draft_thread"), selected)
            .putString(transcriptKey(owner, selected), "[]");
      } else if (selected.equals(id)) selected = next.optJSONObject(0).optString("id");
      edit.putString(key(owner, "thread_index"), next.toString())
          .putString(key(owner, "active_thread"), selected)
          .remove(transcriptKey(owner, id))
          .remove(key(owner, "pending_" + id))
          .commit();
      archive.delete(owner, id);
    }
  }

  public JSONArray messages(String owner) {
    synchronized (STORE_LOCK) {
      return messages(owner, activeId(owner));
    }
  }

  public JSONArray messages(String owner, String id) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      safeId(id);
      if (!contains(readIndex(owner), id) && !prefs.getBoolean(key(owner, "pending_" + id), false))
        return new JSONArray();
      try {
        return new JSONArray(prefs.getString(transcriptKey(owner, id), "[]"));
      } catch (Exception error) {
        return new JSONArray();
      }
    }
  }

  /** Full local history includes archived older messages and the active fast transcript. */
  public JSONArray fullHistory(String owner, String id, int max) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      safeId(id);
      int limit = Math.max(1, Math.min(10000, max));
      JSONArray result = new JSONArray();
      try {
        JSONArray older = archive.read(owner, id, limit);
        JSONArray recent = messages(owner, id);
        int start = Math.max(0, older.length() + recent.length() - limit);
        for (int i = start; i < older.length(); i++) result.put(older.opt(i));
        for (int i = Math.max(0, start - older.length()); i < recent.length(); i++)
          result.put(recent.opt(i));
        return result;
      } catch (Exception e) {
        throw new IllegalStateException("Не удалось прочитать историю", e);
      }
    }
  }

  public JSONArray searchHistory(String owner, String query, int limit) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      JSONArray result = new JSONArray();
      if (query == null || query.trim().length() < 2) return result;
      try {
        JSONArray archived = archive.search(owner, query, limit);
        for (int i = 0; i < archived.length(); i++) result.put(archived.getJSONObject(i));
        JSONArray threads = list(owner);
        for (int i = 0; i < threads.length(); i++) {
          String id = threads.getJSONObject(i).optString("id");
          JSONArray live = messages(owner, id);
          for (int j = live.length() - 1;
              j >= 0 && result.length() < Math.max(1, Math.min(100, limit));
              j--) {
            JSONObject message = live.optJSONObject(j);
            if (message != null
                && message
                    .optString("body")
                    .toLowerCase(java.util.Locale.ROOT)
                    .contains(query.trim().toLowerCase(java.util.Locale.ROOT)))
              result.put(new JSONObject(message.toString()).put("thread", id));
          }
        }
        return result;
      } catch (Exception e) {
        throw new IllegalStateException("Поиск истории недоступен", e);
      }
    }
  }

  public long archivedCount(String owner) {
    synchronized (STORE_LOCK) {
      return archive.count(owner);
    }
  }

  public void append(String owner, String role, String content) {
    synchronized (STORE_LOCK) {
      append(owner, activeId(owner), role, content);
    }
  }

  public void append(String owner, String id, String role, String content) {
    synchronized (STORE_LOCK) {
      appendEvent(owner, id, role, content, null);
    }
  }

  public void appendEvent(
      String owner, String id, String role, String content, JSONArray operations) {
    synchronized (STORE_LOCK) {
      appendRich(owner, id, role, content, operations, null);
    }
  }

  /** Update one host-authored task card without appending tool messages to the conversation. */
  public void upsertRun(String owner, String thread, JSONObject run) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      safeId(thread);
      if (!owner.equals(run.optString("account")) || !thread.equals(run.optString("conversation")))
        throw new SecurityException("Контекст задачи изменился");
      if (!contains(readIndex(owner), thread)
          && !prefs.getBoolean(key(owner, "pending_" + thread), false)) return;
      JSONArray entries = messages(owner, thread);
      JSONObject found = null;
      for (int i = 0; i < entries.length(); i++) {
        JSONObject item = entries.optJSONObject(i),
            value = item == null ? null : item.optJSONObject("run");
        if (value != null && run.optString("id").equals(value.optString("id"))) {
          found = item;
          break;
        }
      }
      try {
        if (found == null) {
          append(owner, thread, "system", "Работа агента");
          entries = messages(owner, thread);
          found = entries.getJSONObject(entries.length() - 1);
        }
        found.put("run", new JSONObject(run.toString()));
        prefs.edit().putString(transcriptKey(owner, thread), entries.toString()).commit();
      } catch (Exception e) {
        throw new IllegalStateException("Не удалось сохранить задачу", e);
      }
    }
  }

  /**
   * Cuts the conversation back to just before the user message at {@code index}: that message and everything
   * after it is removed, so the thread can continue from there. Returns how many entries were removed, or -1
   * when the message is not where the caller saw it (the transcript changed meanwhile).
   */
  public int truncateFrom(String owner, String id, int index, long at) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      safeId(id);
      JSONArray old = messages(owner, id);
      JSONObject target = index >= 0 && index < old.length() ? old.optJSONObject(index) : null;
      if (target == null || !"user".equals(target.optString("role"))) return -1;
      if (at > 0 && target.optLong("at") != at) return -1;
      JSONArray kept = new JSONArray();
      for (int i = 0; i < index; i++) kept.put(old.opt(i));
      prefs.edit().putString(transcriptKey(owner, id), kept.toString()).commit();
      return old.length() - index;
    }
  }

  public void appendRich(
      String owner,
      String id,
      String role,
      String content,
      JSONArray operations,
      JSONArray attachments) {
    appendRich(owner,id,role,content,operations,attachments,"");
  }

  public void appendPlainReply(String owner,String id,String body,String route) {
    appendRich(owner,id,"agent",body,null,null,route);
  }

  /** Only explicitly unscoped chat turns under this API connection can be replayed. */
  public JSONArray markPlainUserAndRead(String owner,String id,String body,String route) {
    synchronized(STORE_LOCK){
      JSONArray all=messages(owner,id);
      JSONObject last=all.optJSONObject(all.length()-1);
      if(last==null||!"user".equals(last.optString("role"))||!body.equals(last.optString("body")))
        return PlainChatHistory.current(body);
      try {
        last.put("plainChatRoute",route);
        if(!prefs.edit().putString(transcriptKey(owner,id),all.toString()).commit())
          return PlainChatHistory.current(body);
        return PlainChatHistory.scopedTurns(all,route);
      } catch(Exception failure) { return PlainChatHistory.current(body); }
    }
  }

  private void appendRich(String owner,String id,String role,String content,
      JSONArray operations,JSONArray attachments,String route) {
    synchronized (STORE_LOCK) {
      ensure(owner);
      safeId(id);
      if (!contains(readIndex(owner), id) && !prefs.getBoolean(key(owner, "pending_" + id), false))
        return; // deleted while a request was running
      String body = content == null ? "" : content;
      if (body.trim().isEmpty()) return;
      if (body.length() > MAX_BODY)
        throw new IllegalArgumentException("Ответ превышает лимит истории 80 000 символов");
      if (!"user".equals(role) && !"agent".equals(role) && !"system".equals(role))
        throw new IllegalArgumentException("Недопустимая роль");
      try {
        JSONArray old = messages(owner, id), next = new JSONArray();
        int discarded = Math.max(0, old.length() - MAX_MESSAGES + 1);
        long retained = body.length();
        for (int i = discarded; i < old.length(); i++) {
          JSONObject entry = old.optJSONObject(i);
          if (entry != null) retained += entry.optString("body").length();
        }
        while (retained > 600000 && discarded < old.length()) {
          JSONObject entry = old.optJSONObject(discarded++);
          if (entry != null) retained -= entry.optString("body").length();
        }
        // Archive evicted messages first. Never silently discard an old conversation.
        for (int i = 0; i < discarded; i++) {
          JSONObject archived = old.optJSONObject(i);
          if (archived != null) archive.archive(owner, id, archived);
        }
        for (int i = discarded; i < old.length(); i++) {
          JSONObject item = old.optJSONObject(i);
          if (item != null) next.put(item);
        }
        next.put(
            new JSONObject()
                .put("role", role)
                .put("body", body)
                .put("at", System.currentTimeMillis())
                .put("plainChatRoute", route)
                .put(
                    "operations",
                    "system".equals(role) && operations != null
                        ? new JSONArray(operations.toString())
                        : new JSONArray())
                .put(
                    "attachments",
                    attachments == null ? new JSONArray() : new JSONArray(attachments.toString())));
        JSONArray index = readIndex(owner), order = new JSONArray();
        JSONObject active = null;
        for (int i = 0; i < index.length(); i++) {
          JSONObject entry = index.optJSONObject(i);
          if (entry == null) continue;
          if (id.equals(entry.optString("id"))) active = entry;
          else order.put(entry);
        }
        if (active == null)
          active = new JSONObjectBuilder(id, "Новый диалог", System.currentTimeMillis()).toJson();
        if ("user".equals(role) && "Новый диалог".equals(active.optString("title"))) {
          String title = body.replace('\n', ' ').replace('\r', ' ').trim();
          active.put("title", title.substring(0, Math.min(title.length(), 58)));
        }
        active.put("updated", System.currentTimeMillis());
        JSONArray reordered = new JSONArray().put(active);
        for (int i = 0; i < order.length(); i++) reordered.put(order.opt(i));
        prefs
            .edit()
            .putString(transcriptKey(owner, id), next.toString())
            .putString(key(owner, "thread_index"), reordered.toString())
            .remove(key(owner, "pending_" + id))
            .commit();
      } catch (Exception error) {
        throw new IllegalStateException("Не удалось сохранить сообщение", error);
      }
    }
  }
}

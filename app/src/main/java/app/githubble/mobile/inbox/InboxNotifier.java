package app.githubble.mobile.inbox;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import app.githubble.mobile.MainActivity;
import app.githubble.mobile.R;
import app.githubble.mobile.network.GitHubApiClient;
import app.githubble.mobile.security.SecureStore;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;

/**
 * Background push for Issues and Pull Requests that need attention. Uses the official notifications feed when a
 * classic token is saved in the Inbox, otherwise the search-based list that works with GitHub App tokens.
 * Delivery is driven by JobScheduler, so it is periodic (about every 15 minutes), not instant.
 */
public final class InboxNotifier {
    public static final String PREF_ENABLED = "inbox_push_enabled";
    public static final String OPEN_ACTION = "app.githubble.mobile.OPEN_INBOX";
    public static final String CHANNEL = "githubble_inbox_v1";
    private static final int MAX_SEEN = 400;
    private static final int MAX_SINGLE = 4;

    private InboxNotifier() {}

    public static SharedPreferences prefs(Context context) { return context.getSharedPreferences("githubble", Context.MODE_PRIVATE); }

    public static boolean enabled(Context context) { return prefs(context).getBoolean(PREF_ENABLED, false); }

    public static void setEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(PREF_ENABLED, on).apply();
        InboxJobService.reschedule(context);
    }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Issues и Pull Requests", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("Новые комментарии, ревью, упоминания и назначения в Issues и Pull Requests");
        nm.createNotificationChannel(channel);
    }

    private static boolean canPost(Context context) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        return nm != null && nm.areNotificationsEnabled();
    }

    private static Set<String> seen(SharedPreferences p, String key) {
        Set<String> out = new LinkedHashSet<>();
        try {
            JSONArray array = new JSONArray(p.getString(key, "[]"));
            for (int i = 0; i < array.length(); i++) out.add(array.optString(i));
        } catch (Exception ignored) { }
        return out;
    }

    /** Fetches, compares with what was already shown and posts notifications for the rest. Returns how many were new. */
    public static synchronized int poll(Context context) throws Exception {
        if (!enabled(context)) return 0;
        SecureStore store = new SecureStore(context);
        String login = store.get("github_login").trim();
        if (login.isEmpty()) return 0;
        new app.githubble.mobile.auth.OAuthManager(context, store).refreshIfNeeded(app.githubble.mobile.BuildConfig.GITHUB_CLIENT_ID);
        GitHubApiClient client = new GitHubApiClient(store).bindCurrentSession();
        String scope = client.accountScope();
        String token = store.get("inbox_token_" + scope);
        List<InboxItem> items = null;
        if (!token.isEmpty()) {
            try { items = InboxService.fetchOfficial(new GitHubApiClient(store, null, token), false); }
            catch (Exception failure) { if (!InboxService.tokenNotSupported(failure)) throw failure; }
        }
        if (items == null) items = InboxService.fetchSearch(client, login);
        List<InboxItem> relevant = new ArrayList<>();
        for (InboxItem item : items) {
            if (!item.unread) continue;
            if (!"Issue".equals(item.type) && !"PullRequest".equals(item.type)) continue;
            relevant.add(item);
        }
        SharedPreferences p = prefs(context);
        String key = "inbox_push_seen_" + scope.toLowerCase(Locale.ROOT);
        boolean baseline = !p.contains(key);
        Set<String> known = seen(p, key);
        List<InboxItem> fresh = new ArrayList<>();
        for (InboxItem item : relevant) if (known.add(item.readKey())) fresh.add(item);
        JSONArray saved = new JSONArray();
        List<String> all = new ArrayList<>(known);
        for (int i = Math.max(0, all.size() - MAX_SEEN); i < all.size(); i++) saved.put(all.get(i));
        p.edit().putString(key, saved.toString()).apply();
        if (baseline || fresh.isEmpty()) return 0;
        post(context, fresh);
        return fresh.size();
    }

    private static void post(Context context, List<InboxItem> fresh) {
        if (!canPost(context)) return;
        if (app.githubble.mobile.build.NotificationRules.quietNow(context)) return;
        createChannel(context);
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        PendingIntent open = PendingIntent.getActivity(context, 214,
            new Intent(context, MainActivity.class).setAction(OPEN_ACTION).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (fresh.size() <= MAX_SINGLE) {
            for (InboxItem item : fresh) {
                String kind = "PullRequest".equals(item.type) ? "PR" : "Issue";
                nm.notify("githubble-inbox-" + item.key, 21050, builder(context)
                    .setContentTitle(kind + " #" + item.number + " · " + item.repo)
                    .setContentText(item.title + " — " + item.reasonText())
                    .setStyle(new Notification.BigTextStyle().bigText(item.title + "\n" + item.reasonText()))
                    .setContentIntent(open).setAutoCancel(true).build());
            }
            return;
        }
        Notification.InboxStyle style = new Notification.InboxStyle();
        for (int i = 0; i < Math.min(6, fresh.size()); i++) style.addLine(fresh.get(i).repo + " #" + fresh.get(i).number + " " + fresh.get(i).title);
        if (fresh.size() > 6) style.setSummaryText("Ещё " + (fresh.size() - 6));
        nm.notify("githubble-inbox-summary", 21051, builder(context)
            .setContentTitle("Issues и Pull Requests: " + fresh.size() + " новых")
            .setContentText("Откройте уведомления GitHubble").setStyle(style)
            .setContentIntent(open).setAutoCancel(true).build());
    }

    private static Notification.Builder builder(Context context) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(context, CHANNEL) : new Notification.Builder(context);
        b.setSmallIcon(R.drawable.ic_bell).setColor(0xFF4EA839).setCategory(Notification.CATEGORY_SOCIAL)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setWhen(System.currentTimeMillis()).setShowWhen(true);
        return b;
    }
}

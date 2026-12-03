package app.githubble.mobile.build;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Calendar;
import org.json.JSONObject;

/** User rules for background notifications: quiet hours and which build results are worth a ping. */
public final class NotificationRules {
    private NotificationRules() {}

    public static final int BUILDS_ALL = 0, BUILDS_FAILURES_AND_READY = 1, BUILDS_FAILURES = 2;
    private static final String FILE = "githubble_notification_rules";

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static boolean quietEnabled(Context c) { return prefs(c).getBoolean("quiet", false); }
    public static void setQuietEnabled(Context c, boolean on) { prefs(c).edit().putBoolean("quiet", on).apply(); }
    /** Minutes after midnight. */
    public static int quietStart(Context c) { return prefs(c).getInt("quiet_start", 23 * 60); }
    public static int quietEnd(Context c) { return prefs(c).getInt("quiet_end", 7 * 60); }
    public static void setQuietRange(Context c, int start, int end) {
        prefs(c).edit().putInt("quiet_start", start).putInt("quiet_end", end).apply();
    }
    public static int buildMode(Context c) { return prefs(c).getInt("build_mode", BUILDS_ALL); }
    public static void setBuildMode(Context c, int mode) { prefs(c).edit().putInt("build_mode", mode).apply(); }

    public static String time(int minutes) {
        return String.format(java.util.Locale.US, "%02d:%02d", minutes / 60, minutes % 60);
    }

    static boolean inRange(int now, int start, int end) {
        if (start == end) return false;
        return start < end ? now >= start && now < end : now >= start || now < end;
    }

    /** True while quiet hours are on and the clock is inside them. */
    public static boolean quietNow(Context c) {
        if (!quietEnabled(c)) return false;
        Calendar now = Calendar.getInstance();
        return inRange(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE), quietStart(c), quietEnd(c));
    }

    /** Whether a build notification must be skipped under the current rules. */
    public static boolean suppressBuild(Context c, JSONObject run, boolean ready) {
        if (quietNow(c)) return true;
        int mode = buildMode(c);
        if (mode == BUILDS_ALL) return false;
        boolean failure = "failure".equals(run.optString("conclusion", ""))
                || "timed_out".equals(run.optString("conclusion", ""));
        if (failure) return false;
        return mode == BUILDS_FAILURES || !ready;
    }
}

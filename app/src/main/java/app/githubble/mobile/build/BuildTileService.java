package app.githubble.mobile.build;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import app.githubble.mobile.MainActivity;
import org.json.JSONArray;
import org.json.JSONObject;

/** Quick-settings tile: is a build running, did the latest one fail. Tap opens the Build Center. */
public final class BuildTileService extends TileService {
    @Override public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Override public void onClick() {
        super.onClick();
        Intent open = new Intent(this, MainActivity.class).setAction(BuildMonitor.OPEN_ACTION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } else {
            //noinspection deprecation
            legacyCollapse(open);
        }
    }

    @SuppressWarnings({"deprecation", "StartActivityAndCollapseDeprecated"})
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private void legacyCollapse(Intent open) {
        startActivityAndCollapse(open);
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        int running = 0;
        String label = "Сборки";
        String subtitle = "нет данных";
        int state = Tile.STATE_INACTIVE;
        try {
            JSONArray runs = BuildMonitor.recent(this);
            for (int i = 0; i < runs.length(); i++) {
                JSONObject run = runs.optJSONObject(i);
                if (run != null && !"completed".equals(run.optString("status", ""))) running++;
            }
            JSONObject latest = null;
            for (int i = 0; i < runs.length(); i++) {
                JSONObject run = runs.optJSONObject(i);
                if (run != null && "completed".equals(run.optString("status", ""))) { latest = run; break; }
            }
            if (running > 0) { subtitle = "идёт: " + running; state = Tile.STATE_ACTIVE; }
            else if (latest != null) {
                boolean ok = "success".equals(latest.optString("conclusion", ""));
                subtitle = ok ? "последняя успешна" : "последняя: ошибка";
                state = ok ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE;
            }
        } catch (Exception ignored) { }
        tile.setLabel(label);
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(subtitle);
        tile.setState(state);
        tile.updateTile();
    }
}

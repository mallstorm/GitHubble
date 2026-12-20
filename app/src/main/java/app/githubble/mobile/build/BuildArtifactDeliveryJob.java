package app.githubble.mobile.build;

import android.app.DownloadManager;
import android.app.job.*;
import android.content.ComponentName;
import android.content.Context;
import android.database.Cursor;
import android.os.PersistableBundle;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Keeps extraction out of the system broadcast's short execution window. */
public final class BuildArtifactDeliveryJob extends JobService {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final ConcurrentHashMap<Integer, FutureTask<Void>> active = new ConcurrentHashMap<>();

    static void schedule(Context context, long id) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null || id <= 0) return;
        int jobId = 300000 + (int)(id % 1_000_000_000L);
        if (scheduler.getPendingJob(jobId) != null) return;
        PersistableBundle extras = new PersistableBundle();
        extras.putLong("download_id", id);
        scheduler.schedule(new JobInfo.Builder(jobId, new ComponentName(context, BuildArtifactDeliveryJob.class))
                .setExtras(extras).setMinimumLatency(500).setPersisted(true).build());
    }

    /** Reconcile completed transfers if the OS killed the app before the broadcast was handled. */
    public static void recover(Context c) {
        DownloadManager dm=c.getSystemService(DownloadManager.class);
        if(dm==null)return;
        for(var e:BuildMonitor.prefs(c).getAll().entrySet()){
            if(!e.getKey().startsWith("build_download_")||!(e.getValue() instanceof String))continue;
            try{
                JSONObject info=new JSONObject((String)e.getValue());
                if(!info.optBoolean("automatic")||info.optString("folder").isEmpty()
                        ||!info.optString("account").equals(BuildMonitor.account(c)))continue;
                long id=Long.parseLong(e.getKey().substring("build_download_".length()));
                try(Cursor q=dm.query(new DownloadManager.Query().setFilterById(id))){
                    if(q!=null&&q.moveToFirst()){
                        int state=q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                        if(state==DownloadManager.STATUS_SUCCESSFUL||state==DownloadManager.STATUS_FAILED) schedule(c,id);
                    }else if(info.optInt("queue_policy")==4) schedule(c,id);
                }
            }catch(Exception ignored){}
        }
    }

    @Override public boolean onStartJob(JobParameters params) {
        FutureTask<Void> task = new FutureTask<>(() -> {
            boolean retry = false;
            try { BuildArtifactAutoDelivery.finish(getApplicationContext(), params.getExtras().getLong("download_id")); }
            catch (InterruptedException stopped) { retry = true; Thread.currentThread().interrupt(); }
            finally {
                active.remove(params.getJobId());
                if(!Thread.currentThread().isInterrupted()) jobFinished(params,retry);
            }
            return null;
        });
        active.put(params.getJobId(),task);
        IO.execute(task);
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        FutureTask<Void> task=active.remove(params.getJobId());
        if(task!=null)task.cancel(true);
        return true;
    }
}

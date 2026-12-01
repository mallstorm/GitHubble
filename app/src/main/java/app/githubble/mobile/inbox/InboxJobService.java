package app.githubble.mobile.inbox;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Periodic check for new Issue and Pull Request activity; see {@link InboxNotifier}. */
public final class InboxJobService extends JobService {
    private static final int JOB_ID = 21061;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private volatile Future<?> running;

    @Override public boolean onStartJob(JobParameters params) {
        running = WORK.submit(() -> {
            boolean retry = false;
            try { InboxNotifier.poll(getApplicationContext()); }
            catch (Exception error) { retry = true; }
            finally { jobFinished(params, retry); }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        Future<?> task = running;
        if (task != null) task.cancel(true);
        return true;
    }

    public static void reschedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        scheduler.cancel(JOB_ID);
        if (!InboxNotifier.enabled(context)) return;
        long period = Math.max(JobInfo.getMinPeriodMillis(), TimeUnit.MINUTES.toMillis(15));
        long flex = Math.max(JobInfo.getMinFlexMillis(), TimeUnit.MINUTES.toMillis(5));
        scheduler.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(context, InboxJobService.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(period, Math.min(period, flex)).build());
    }
}

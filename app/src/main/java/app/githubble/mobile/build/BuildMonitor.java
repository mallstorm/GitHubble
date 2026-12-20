package app.githubble.mobile.build;

import android.Manifest;
import android.app.Notification;
import android.app.DownloadManager;
import android.database.Cursor;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import app.githubble.mobile.MainActivity;
import app.githubble.mobile.R;
import app.githubble.mobile.network.GitHubApiClient;
import app.githubble.mobile.security.SecureStore;

/** Account-scoped Actions monitor. A completed build is not "APK ready" until artifacts exist. */
public final class BuildMonitor {
    public static final String PREF_ENABLED="build_monitor_enabled";
    public static final String AUTO_METERED="build_auto_metered";
    public static final String CHANNEL="githubble_build_updates_v1";
    public static final String OPEN_ACTION="app.githubble.mobile.OPEN_BUILDS";
    private BuildMonitor(){}
    private static final long AUTO_RETRY_DELAY_MS=30L*60L*1000L;

    public static SharedPreferences prefs(Context context){
        return context.getSharedPreferences("githubble",Context.MODE_PRIVATE);
    }
    public static String account(Context context){
        return new SecureStore(context).get("github_login").trim().toLowerCase(Locale.ROOT);
    }
    private static String scope(Context context){return "build_"+account(context)+"_";}
    private static boolean valid(String full){
        return full!=null&&full.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")
                &&full.length()<=190;
    }
    public static Set<String> watched(Context context){
        if(account(context).isEmpty())return new LinkedHashSet<>();
        Set<String> result=new LinkedHashSet<>();
        String raw=prefs(context).getString(scope(context)+"watched","[]");
        try{
            JSONArray array=new JSONArray(raw);
            for(int i=0;i<array.length()&&result.size()<30;i++){
                String full=array.optString(i,"");
                if(valid(full))result.add(full);
            }
        }catch(Exception ignored){}
        return result;
    }
    public static boolean isWatched(Context context,String full){
        return watched(context).contains(full);
    }
    public static void setWatched(Context context,String full,boolean enabled){
        if(!valid(full)||account(context).isEmpty())return;
        Set<String> updated=watched(context);
        boolean previouslyWatched=updated.contains(full);
        if(enabled&&updated.size()<30)updated.add(full);
        else if(!enabled)updated.remove(full);
        JSONArray array=new JSONArray();
        for(String repo:updated)array.put(repo);
        SharedPreferences.Editor editor=prefs(context).edit()
                .putString(scope(context)+"watched",array.toString())
                .putBoolean(PREF_ENABLED,!updated.isEmpty());
        if(previouslyWatched!=updated.contains(full)){
            editor.remove(scope(context)+"auto_v2_baseline_"+full)
                    .remove(scope(context)+"auto_v2_queued_run_"+full)
                    .remove(scope(context)+"auto_v2_retry_at_"+full)
                    .remove(scope(context)+"auto_error_"+full);
            if(updated.contains(full)&&prefs(context).getBoolean("build_auto_apk",false))
                editor.putLong(scope(context)+"auto_enabled_at_"+full,System.currentTimeMillis());
            else editor.remove(scope(context)+"auto_enabled_at_"+full);
        }
        editor.apply();
        BuildMonitorJobService.reschedule(context);
    }
    public static void clearAccount(Context context){
        // Do not erase downloaded archives; remove only account-specific monitoring state.
        SharedPreferences p=prefs(context);
        String prefix=scope(context);
        SharedPreferences.Editor editor=p.edit();
        for(String key:p.getAll().keySet())if(key.startsWith(prefix))editor.remove(key);
        editor.apply();
        BuildMonitorJobService.reschedule(context);
    }
    /** Last scan error for a watched repository, or empty. */
    public static String lastError(Context context,String repo){
        return prefs(context).getString(scope(context)+"error_"+repo,"");
    }
    public static JSONArray recent(Context context){
        JSONArray merged=new JSONArray();
        List<JSONObject> all=new ArrayList<>();
        for(String repo:watched(context)){
            try{
                JSONArray rows=new JSONArray(prefs(context).getString(
                        scope(context)+"rows_"+repo,"[]"));
                for(int i=0;i<rows.length();i++){
                    JSONObject run=rows.optJSONObject(i);
                    if(run!=null)all.add(run);
                }
            }catch(Exception ignored){}
        }
        all.sort((left,right)->right.optString("created_at","")
                .compareTo(left.optString("created_at","")));
        for(int i=0;i<Math.min(60,all.size());i++)merged.put(all.get(i));
        return merged;
    }
    public static void createChannel(Context context){
        if(Build.VERSION.SDK_INT<26)return;
        NotificationManager nm=context.getSystemService(NotificationManager.class);
        if(nm==null)return;
        NotificationChannel channel=new NotificationChannel(CHANNEL,
                "Сборки и артефакты GitHub",NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("Новые коммиты, результаты GitHub Actions и готовые APK/ZIP");
        nm.createNotificationChannel(channel);
    }
    /** Stable per-account/repository notification slot; independent of workflow run ID. */
    public static String notificationTag(String login,String repo){
        return "githubble-build-"+login.trim().toLowerCase(Locale.ROOT)+"-"+repo;
    }

    /** PR checks are visible in Actions history but are not installable updates. */
    public static boolean isReviewCheck(String workflowEvent){
        return "pull_request".equals(workflowEvent)
                || "pull_request_target".equals(workflowEvent);
    }

    private static boolean canNotify(Context context){
        if(!prefs(context).getBoolean("build_notifications",true))return false;
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
        NotificationManager nm=context.getSystemService(NotificationManager.class);
        return nm!=null&&(Build.VERSION.SDK_INT<24||nm.areNotificationsEnabled());
    }
    private static void notification(Context context,JSONObject run,boolean ready){
        if(!canNotify(context))return;
        if(NotificationRules.suppressBuild(context,run,ready))return;
        createChannel(context);
        NotificationManager nm=context.getSystemService(NotificationManager.class);
        if(nm==null)return;
        String repo=run.optString("repository","");
        String label=run.optString("name","GitHub Actions");
        boolean failure="failure".equals(run.optString("conclusion",""));
        String title=ready?"Артефакты готовы: "+repo:
                !"completed".equals(run.optString("status",""))?"Новая сборка: "+repo:
                failure?"Сборка завершилась с ошибкой: "+repo:
                "Сборка завершена: "+repo;
        String detail=label+" · "+run.optString("head_sha","");
        Intent open=new Intent(context,MainActivity.class).setAction(OPEN_ACTION)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        // One Android notification slot per watched repository, not per commit.
        // A later run replaces an earlier notification instead of flooding the tray.
        String notificationTag=notificationTag(account(context),repo);
        int id=repo.hashCode()&0x7fffffff;
        PendingIntent pi=PendingIntent.getActivity(context,id,open,
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder n=Build.VERSION.SDK_INT>=26?
                new Notification.Builder(context,CHANNEL):new Notification.Builder(context);
        n.setSmallIcon(R.drawable.ic_repository).setColor(0xFF33964B)
                .setContentTitle(title).setContentText(detail)
                .setStyle(new Notification.BigTextStyle().bigText(detail))
                .setContentIntent(pi).setAutoCancel(true)
                .setCategory(Notification.CATEGORY_STATUS);
        if(Build.VERSION.SDK_INT<26)n.setPriority(Notification.PRIORITY_DEFAULT);
        nm.notify(notificationTag,1,n.build());
    }

    /** The initial snapshot is a baseline, not a flood of notifications for historical runs. */
    public static synchronized int scan(Context context,boolean emitNotifications) throws Exception{
        if(account(context).isEmpty())return 0;
        if(!prefs(context).getBoolean(PREF_ENABLED,true))return 0;
        Set<String> repositories=watched(context);
        if(repositories.isEmpty())return 0;
        SecureStore store=new SecureStore(context);
        new app.githubble.mobile.auth.OAuthManager(context,store).refreshIfNeeded(app.githubble.mobile.BuildConfig.GITHUB_CLIENT_ID);
        GitHubApiClient api=new GitHubApiClient(store).bindCurrentSession();
        int changes=0;
        String prefix=scope(context);
        if(!prefs(context).getBoolean(prefix+"auto_v4_migrated",false)){
            // Drop pending legacy automatic work, but keep downloaded files and manual transfers.
            cancelAutomaticDownloads(context,true);
            SharedPreferences.Editor migration=prefs(context).edit().putBoolean(prefix+"auto_v4_migrated",true);
            for(String repo:repositories){
                migration.remove(prefix+"auto_v2_retry_at_"+repo).remove(prefix+"auto_error_"+repo);
                if(!prefs(context).contains(prefix+"auto_enabled_at_"+repo))
                    migration.putLong(prefix+"auto_enabled_at_"+repo,System.currentTimeMillis());
            }
            migration.commit();
        }
        BuildArtifactDeliveryJob.recover(context);
        for(String repo:repositories){
            api.requireCurrentSession();
            // Explicitly selected repos only. No public GitHub search or guessing account access.
            JSONArray response;
            try{
                JSONObject body=api.getJson("https://api.github.com/repos/"+repo+
                        "/actions/runs?per_page=15");
                response=body.optJSONArray("workflow_runs");
                if(response==null)throw new IllegalStateException("GitHub не вернул workflow_runs");
            }catch(Exception error){
                prefs(context).edit().putString(prefix+"error_"+repo,
                        error.getMessage()==null?"Ошибка сети":error.getMessage()).apply();
                continue;
            }
            String stateKey=prefix+"states_"+repo;
            String rowsKey=prefix+"rows_"+repo;
            boolean initialized=prefs(context).contains(stateKey);
            JSONObject previous;
            try{previous=new JSONObject(prefs(context).getString(stateKey,"{}"));}
            catch(Exception ignored){previous=new JSONObject();}
            JSONObject now=new JSONObject();
            JSONArray rows=new JSONArray();
            JSONObject newestChangedRun=null;
            boolean newestChangedReady=false;
            for(int i=0;i<response.length();i++){
                JSONObject original=response.optJSONObject(i);
                if(original==null)continue;
                long id=original.optLong("id",0);
                if(id<=0)continue;
                String status=original.optString("status","");
                String conclusion=original.optString("conclusion","");
                String workflowEvent=original.optString("event","");
                JSONArray artifacts=new JSONArray();
                // GitHub publishes artifacts after a run; inspect its latest completed runs.
                if("completed".equals(status)&&i<8){
                    try{
                        JSONObject listing=api.getJson("https://api.github.com/repos/"+repo+
                                "/actions/runs/"+id+"/artifacts?per_page=100");
                        JSONArray raw=listing.optJSONArray("artifacts");
                        if(raw!=null)for(int k=0;k<raw.length();k++){
                            JSONObject artifact=raw.optJSONObject(k);
                            if(artifact!=null&&!artifact.optBoolean("expired",false)
                                    &&artifact.optLong("id",0)>0)artifacts.put(artifact);
                        }
                    }catch(Exception ignored){
                        // Do not convert a temporary artifacts API failure into "no artifacts".
                        JSONArray older=oldArtifacts(context,rowsKey,id);
                        if(older!=null)artifacts=older;
                    }
                }else if("completed".equals(status)){
                    JSONArray older=oldArtifacts(context,rowsKey,id);
                    if(older!=null)artifacts=older;
                }
                JSONObject row=new JSONObject();
                row.put("id",id);
                row.put("repository",repo);
                row.put("name",original.optString("name","GitHub Actions"));
                row.put("status",status);
                row.put("conclusion",conclusion);
                row.put("head_sha",original.optString("head_sha",""));
                row.put("event",workflowEvent);
                row.put("head_branch",original.optString("head_branch",""));
                row.put("created_at",original.optString("created_at",""));
                row.put("run_started_at",original.optString("run_started_at",""));
                row.put("updated_at",original.optString("updated_at",""));
                row.put("html_url",original.optString("html_url",""));
                row.put("artifacts",artifacts);
                rows.put(row);
                String marker=status+":"+conclusion+":"+artifactIds(artifacts);
                String key=Long.toString(id);
                now.put(key,marker);
                if(initialized&&emitNotifications&&!isReviewCheck(workflowEvent)){
                    String old=previous.optString(key,"");
                    if(!marker.equals(old)){
                        boolean ready=artifacts.length()>0&&
                                (!old.contains(":"+conclusion+":")||
                                 !old.endsWith(":"+artifactIds(artifacts)));
                        boolean justFinished="completed".equals(status)&&
                                (old.isEmpty()||!old.startsWith("completed:"));
                        if(ready||justFinished||(old.isEmpty()&&!"completed".equals(status))){
                            // GitHub returns newest runs first. Notify only the newest
                            // changed run per repository and scan, even if 15 commits
                            // reached the server between two periodic checks.
                            if(newestChangedRun==null){
                                newestChangedRun=row;
                                newestChangedReady=ready;
                            }
                        }
                    }
                }
            }
            api.requireCurrentSession();
            if(newestChangedRun!=null){
                notification(context,newestChangedRun,newestChangedReady);
                changes++;
            }
            // Keep PR checks in history while selecting automatic downloads ONLY
            // from real build runs. A successful PR check has no installable APK
            // and must not hide the latest main-branch release.
            JSONArray installableRuns=new JSONArray();
            for(int i=0;i<rows.length();i++){
                JSONObject candidate=rows.optJSONObject(i);
                if(candidate!=null&&!isReviewCheck(candidate.optString("event","")))
                    installableRuns.put(candidate);
            }
            autoDownloadLatest(context,repo,installableRuns,prefix);
            prefs(context).edit().putString(rowsKey,rows.toString())
                    .putString(stateKey,now.toString()).remove(prefix+"error_"+repo)
                    .putLong(prefix+"last_check",System.currentTimeMillis()).apply();
        }
        return changes;
    }
    /**
     * Explicit opt-in. Record activation before starting the next scan so that
     * a run completed in the meantime is not lost in the baseline.
     * Turning it off cancels automatic downloads that have not yet completed.
     */
    public static void setAutoDownloadEnabled(Context context,boolean enabled){
        SharedPreferences p=prefs(context);
        String prefix=scope(context);
        SharedPreferences.Editor edit=p.edit().putBoolean("build_auto_apk",enabled);
        for(String repo:watched(context)){
            edit.remove(prefix+"auto_v2_baseline_"+repo);
            edit.remove(prefix+"auto_v2_queued_run_"+repo);
            edit.remove(prefix+"auto_v2_retry_at_"+repo).remove(prefix+"auto_error_"+repo)
                    .remove(prefix+"auto_v4_attempt_run_"+repo).remove(prefix+"auto_v4_attempt_count_"+repo);
            if(enabled)edit.putLong(prefix+"auto_enabled_at_"+repo,System.currentTimeMillis());
            else edit.remove(prefix+"auto_enabled_at_"+repo);
        }
        edit.commit();
        if(enabled)BuildMonitorJobService.checkNow(context,false);
        else cancelAutomaticDownloads(context,true);
    }

    public static void setAutoMetered(Context c,boolean on){
        SharedPreferences.Editor e=prefs(c).edit().putBoolean(AUTO_METERED,on);
        for(String repo:watched(c))
            e.remove(scope(c)+"auto_v2_retry_at_"+repo).remove(scope(c)+"auto_error_"+repo);
        e.apply();
        if(on)BuildMonitorJobService.checkNow(c,false);
    }

    public static String autoStatus(Context c,String repo){
        return prefs(c).getString(scope(c)+"auto_error_"+repo,"");
    }

    public static void downloadFinished(Context context,JSONObject info,boolean successful){
        finishAuto(context,info,successful,successful?"":"Не удалось скачать ZIP");
    }

    static void finishAuto(Context context,JSONObject info,boolean terminal,String detail){
        if(!info.optBoolean("automatic",false)||info.optInt("queue_policy")!=4)return;
        String repo=info.optString("repo","");
        String owner=info.optString("account","");
        long runId=info.optLong("run_id",0L);
        if(!valid(repo)||owner.isEmpty()||!owner.equals(account(context))||runId<=0)return;
        SharedPreferences p=prefs(context);
        String prefix="build_"+owner+"_";
        if(!p.getBoolean("build_auto_apk",false)||!isWatched(context,repo)
                ||p.getLong(prefix+"auto_v4_attempt_run_"+repo,0L)!=runId)return;
        SharedPreferences.Editor edit=p.edit();
        if(terminal){
            String done=prefix+"auto_v4_done_"+repo;
            edit.putLong(done,Math.max(runId,p.getLong(done,0L)))
                    .remove(prefix+"auto_v2_retry_at_"+repo);
        }else edit.putLong(prefix+"auto_v2_retry_at_"+repo,System.currentTimeMillis()+AUTO_RETRY_DELAY_MS);
        if(detail.isEmpty())edit.remove(prefix+"auto_error_"+repo);
        else{
            boolean exhausted=!terminal&&p.getInt(prefix+"auto_v4_attempt_count_"+repo,0)>=BuildAutoDownloadPolicy.MAX_ATTEMPTS;
            edit.putString(prefix+"auto_error_"+repo,exhausted?detail+" Скачайте вручную из истории.":detail);
        }
        edit.commit();
    }

    private static boolean hasQueuedMonitorDownload(Context context){
        String owner=account(context);
        for(var entry:prefs(context).getAll().entrySet()){
            if(!entry.getKey().startsWith("build_download_")||!(entry.getValue() instanceof String))continue;
            try{
                JSONObject info=new JSONObject((String)entry.getValue());
                if(info.optInt("queue_policy")==4&&owner.equals(info.optString("account")))return true;
            }catch(Exception ignored){}
        }
        return false;
    }

    private static void autoDownloadLatest(Context context,String repo,JSONArray runs,String prefix){
        SharedPreferences p=prefs(context);
        if(!p.getBoolean("build_auto_apk",false)||!isWatched(context,repo))return;
        JSONObject artifact=BuildAutoDownloadPolicy.latestAutomaticArtifact(runs,
                p.getLong(prefix+"auto_enabled_at_"+repo,0L),p.getLong(prefix+"auto_v4_done_"+repo,0L));
        if(artifact==null)return;
        long artifactId=artifact.optLong("id"), runId=artifact.optLong("owning_run");
        // Honour completed downloads from 4.2.121; the migration removes only unfinished IDs.
        if(p.contains(prefix+"auto_v3_artifact_"+artifactId))return;
        if(!BuildArtifactDownloads.autoNetworkAvailable(context)){
            p.edit().putString(prefix+"auto_error_"+repo,"Ожидает подтверждённое подключение или разрешение на мобильную сеть").apply();
            return;
        }
        if(hasQueuedMonitorDownload(context))return;
        String runKey=prefix+"auto_v4_attempt_run_"+repo, countKey=prefix+"auto_v4_attempt_count_"+repo;
        long previous=p.getLong(runKey,0L);
        int count=p.getInt(countKey,0);
        long now=System.currentTimeMillis();
        if(!BuildAutoDownloadPolicy.mayAttempt(runId,previous,count,p.getLong(prefix+"auto_v2_retry_at_"+repo,0L),now))return;
        // Reserve the attempt before opening a short-lived GitHub download URL.
        int attempt=runId==previous?count+1:1;
        if(!p.edit().putLong(runKey,runId).putInt(countKey,attempt)
                .putLong(prefix+"auto_v2_retry_at_"+repo,now+AUTO_RETRY_DELAY_MS).commit())return;
        try{
            BuildArtifactDownloads.enqueue(context,repo,artifact,true,runId);
            p.edit().remove(prefix+"auto_error_"+repo).apply();
        }catch(Exception error){
            String detail=error.getMessage()==null?"Ошибка загрузки ZIP":error.getMessage();
            if(attempt>=BuildAutoDownloadPolicy.MAX_ATTEMPTS)detail+=". Скачайте вручную из истории.";
            p.edit().putString(prefix+"auto_error_"+repo,detail).apply();
        }
    }

    private static void cancelAutomaticDownloads(Context context,boolean includeLegacy){
        DownloadManager dm=context.getSystemService(DownloadManager.class);
        if(dm==null)return;
        SharedPreferences prefs=prefs(context);
        String prefix=scope(context);
        for(java.util.Map.Entry<String,?> entry:prefs.getAll().entrySet()){
            String key=entry.getKey();
            if(!key.startsWith("build_download_")||!(entry.getValue() instanceof String))continue;
            JSONObject info;
            try{info=new JSONObject((String)entry.getValue());}
            catch(Exception ignored){continue;}
            String repo=info.optString("repo","");
            long artifactId=info.optLong("artifact_id",0L);
            boolean automatic=info.optBoolean("automatic",false);
            // Old releases recorded auto-artifact IDs but did not tag the
            // DownloadManager entry. Cancel only those matching this account.
            boolean legacy=includeLegacy&&valid(repo)&&artifactId>0
                    &&prefs.getBoolean(prefix+"auto_artifact_"+artifactId,false);
            if(!automatic&&!legacy)continue;
            String owner=info.optString("account","");
            if(automatic&&!owner.equals(account(context)))continue;
            if(legacy&&!BuildMonitor.watched(context).contains(repo))continue;
            long downloadId;
            try{downloadId=Long.parseLong(key.substring("build_download_".length()));}
            catch(NumberFormatException ignored){continue;}
            boolean incomplete=false;
            try(Cursor row=dm.query(new DownloadManager.Query().setFilterById(downloadId))){
                if(row!=null&&row.moveToFirst()){
                    int status=row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                    incomplete=status==DownloadManager.STATUS_PENDING||
                            status==DownloadManager.STATUS_RUNNING||
                            status==DownloadManager.STATUS_PAUSED;
                }
            }catch(Exception ignored){}
            if(incomplete){
                dm.remove(downloadId);
                prefs.edit().remove(key).remove(prefix+"auto_v3_artifact_"+artifactId).apply();
            }
        }
    }
    private static JSONArray oldArtifacts(Context context,String key,long runId){
        try{
            JSONArray rows=new JSONArray(prefs(context).getString(key,"[]"));
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);
                if(row!=null&&row.optLong("id")==runId)return row.optJSONArray("artifacts");
            }
        }catch(Exception ignored){}
        return null;
    }
    private static String artifactIds(JSONArray artifacts){
        StringBuilder b=new StringBuilder();
        for(int i=0;i<artifacts.length();i++){
            JSONObject a=artifacts.optJSONObject(i);
            if(a!=null)b.append(a.optLong("id",0L)).append(',');
        }
        return b.toString();
    }
}

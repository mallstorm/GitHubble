package app.githubble.mobile.build;

import android.app.DownloadManager;
import android.net.ConnectivityManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.IOException;
import org.json.JSONObject;
import app.githubble.mobile.security.SecureStore;

/** Resolve the one-minute Actions download URL on demand, never forward OAuth to CDN. */
public final class BuildArtifactDownloads {
    private BuildArtifactDownloads(){}
    static boolean autoNetworkAvailable(Context context) {
        ConnectivityManager connection=context.getSystemService(ConnectivityManager.class);
        if(connection==null)return false;
        android.net.Network active=connection.getActiveNetwork();
        android.net.NetworkCapabilities capabilities=active==null?null:connection.getNetworkCapabilities(active);
        return capabilities!=null&&capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                &&(capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                ||BuildMonitor.prefs(context).getBoolean(BuildMonitor.AUTO_METERED,false));
    }

    public static long enqueue(Context context,String repo,JSONObject artifact)throws Exception {
        return enqueue(context,repo,artifact,false);
    }
    public static long enqueue(Context context,String repo,JSONObject artifact,
                               boolean automatic)throws Exception {
        return enqueue(context,repo,artifact,automatic,0L);
    }
    public static long enqueue(Context context,String repo,JSONObject artifact,
                               boolean automatic,long runId)throws Exception {
        return enqueue(context,repo,artifact,automatic,runId,null);
    }
    /** @param expect optional identity the delivered APK must match (package, version_code, version_name) */
    public static long enqueue(Context context,String repo,JSONObject artifact,
                               boolean automatic,long runId,JSONObject expect)throws Exception {
        long id=artifact.optLong("id",0);
        if(id<=0||repo==null||!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))
            throw new IllegalArgumentException("Некорректный артефакт GitHub");
        if(automatic&&!autoNetworkAvailable(context))
            throw new IllegalStateException("Автосохранение ожидает Wi-Fi или разрешения на мобильную сеть");
        if(artifact.optBoolean("expired",false))throw new IllegalStateException(
                "Срок хранения артефакта истёк");
        long bytes=artifact.optLong("size_in_bytes",0L);
        if(bytes>BuildArtifactArchive.MAX_DOWNLOAD)throw new IllegalStateException("Архив превышает лимит 512 МиБ");
        final String account;
        final String token;
        synchronized(SecureStore.SESSION_LOCK){
            account=BuildMonitor.account(context);
            token=new SecureStore(context).get("github_token");
        }
        JSONObject workflow=artifact.optJSONObject("workflow_run");
        if(runId<=0&&workflow!=null)runId=workflow.optLong("id",0L);
        final long requestedAt=System.currentTimeMillis();
        final String folder=BuildArtifactArchive.folder(repo,runId,id,requestedAt);

        if(token.isEmpty())throw new IllegalStateException("Требуется вход в GitHub");
        URL api=new URL("https://api.github.com/repos/"+repo+
                "/actions/artifacts/"+id+"/zip");
        HttpURLConnection conn=(HttpURLConnection)api.openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("Accept","application/vnd.github+json");
        conn.setRequestProperty("Authorization","Bearer "+token);
        conn.setRequestProperty("User-Agent","GitHubble-Android");
        conn.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
        String signed;
        try{
            int code=conn.getResponseCode();
            if(code==410)throw new IllegalStateException("Артефакт удалён GitHub");
            if(code==401||code==403)throw new IllegalStateException(
                    "Нет доступа к Actions: необходимо разрешение Actions: Read");
            if(code!=302&&code!=301&&code!=307)
                throw new IllegalStateException("GitHub вернул HTTP "+code);
            signed=conn.getHeaderField("Location");
        }finally{conn.disconnect();}
        if(signed==null)throw new IllegalStateException("GitHub не выдал ссылку");
        Uri url=Uri.parse(signed);
        if(!"https".equalsIgnoreCase(url.getScheme())||url.getHost()==null||
                url.getHost().isEmpty()||url.getUserInfo()!=null)
            throw new IllegalStateException("Небезопасная ссылка загрузки");
        // GitHub's signed Actions URL is handed to DownloadManager WITHOUT credentials.
        String local=BuildArtifactArchive.safePart(artifact.optString("name","artifact"))+"-"+id+".zip";
        DownloadManager.Request request=new DownloadManager.Request(url);
        request.setTitle(local);
        request.setDescription(repo+" · GitHub Actions");
        request.setMimeType("application/zip");
        request.setNotificationVisibility(automatic?DownloadManager.Request.VISIBILITY_VISIBLE:
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        request.setAllowedOverMetered(!automatic||BuildMonitor.prefs(context).getBoolean(BuildMonitor.AUTO_METERED,false));
        request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                (automatic?folder:"GitHubble")+"/"+local);
        DownloadManager dm=(DownloadManager)context.getSystemService(Context.DOWNLOAD_SERVICE);
        if(dm==null)throw new IllegalStateException("Загрузки Android недоступны");
        synchronized(SecureStore.SESSION_LOCK){
            if(!account.equals(BuildMonitor.account(context))
                    || (automatic&&(!BuildMonitor.prefs(context).getBoolean("build_auto_apk",false)
                    ||!BuildMonitor.isWatched(context,repo))))
                throw new IllegalStateException("Настройки загрузки или аккаунт изменились");
            long downloadId=dm.enqueue(request);
            JSONObject info=new JSONObject().put("repo",repo).put("name",local).put("folder",automatic?folder:"")
                    .put("artifact_id",id).put("automatic",automatic).put("requested_at",requestedAt)
                    .put("run_id",runId).put("account",account)
                    .put("digest",artifact.optString("digest",""));
            if(automatic)info.put("queue_policy",4);
            if(expect!=null&&expect.length()>0)info.put("expect",expect);
            if(!BuildMonitor.prefs(context).edit().putString("build_download_"+downloadId,info.toString()).commit()){
                dm.remove(downloadId);
                throw new IOException("Не удалось сохранить очередь загрузки");
            }
            return downloadId;
        }
    }
}

package app.githubble.mobile.build;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import androidx.core.content.FileProvider;
import app.githubble.mobile.MainActivity;
import app.githubble.mobile.R;
import app.githubble.mobile.agent.ApkSignatureVerifier;
import app.githubble.mobile.agent.core.ArtifactVerifier;
import java.io.*;
import java.util.*;
import org.json.*;

public final class BuildArtifactAutoDelivery {
    public static final String OPEN = "app.githubble.mobile.OPEN_UNPACKED_ARTIFACT";
    private static final String RECORDS = "build_unpacked_artifacts_v1";
    private BuildArtifactAutoDelivery() {}

    public static JSONArray records(Context c) {
        try { return new JSONArray(BuildMonitor.prefs(c).getString(RECORDS,"[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    public static JSONObject find(Context c, long download) {
        JSONArray rows=records(c);
        String account=BuildMonitor.account(c);
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(row!=null&&row.optLong("download_id")==download&&account.equals(row.optString("account")))return row;
        }
        return null;
    }

    private static synchronized void remember(Context c, JSONObject info) throws IOException {
        JSONArray old=records(c), next=new JSONArray().put(info);
        for(int i=0;i<old.length()&&next.length()<100;i++){
            JSONObject row=old.optJSONObject(i);
            if(row!=null&&row.optLong("download_id")!=info.optLong("download_id"))next.put(row);
        }
        if(!BuildMonitor.prefs(c).edit().putString(RECORDS,next.toString()).commit())
            throw new IOException("Не удалось записать список скачанных сборок");
    }

    private static boolean sameAccount(Context c,JSONObject info){
        String owner=info.optString("account","");
        return !owner.isEmpty()&&owner.equals(BuildMonitor.account(c));
    }

    static void finish(Context c,long download) throws InterruptedException {
        String key="build_download_"+download;
        JSONObject info;
        try{info=new JSONObject(BuildMonitor.prefs(c).getString(key,""));}
        catch(Exception missing){return;}
        if(!sameAccount(c,info))return; // recovered the next time this account is active
        DownloadManager dm=c.getSystemService(DownloadManager.class);
        if(dm==null)return;
        File stage=null;
        List<Uri> created=new ArrayList<>();
        boolean finished=false, published=false;
        try{
            int status;
            try(Cursor row=dm.query(new DownloadManager.Query().setFilterById(download))){
                if(row==null||!row.moveToFirst()){
                    BuildMonitor.finishAuto(c,info,false,"Загрузка прервана, архив не получен");
                    finished=true;return;
                }
                status=row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                if(status!=DownloadManager.STATUS_SUCCESSFUL && status!=DownloadManager.STATUS_FAILED)return;
                long bytes=row.getLong(row.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                if (bytes>BuildArtifactArchive.MAX_DOWNLOAD) throw new IOException("Архив превышает лимит 512 МиБ");
            }
            if(status!=DownloadManager.STATUS_SUCCESSFUL){
                BuildMonitor.finishAuto(c,info,false,"Не удалось скачать ZIP. Проверьте сеть и срок хранения артефакта.");
                finished=true;return; // No extraction or notification for a failed transfer.
            }
            if(!BuildMonitor.prefs(c).getBoolean("build_auto_apk",false)
                    ||!BuildMonitor.isWatched(c,info.optString("repo"))){finished=true;return;}
            stage=java.nio.file.Files.createTempDirectory(c.getCacheDir().toPath(),"artifact-").toFile();
            verifyArchiveDigest(dm,download,info.optString("digest"));
            List<String> paths;
            try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(dm.openDownloadedFile(download))){
                paths=BuildArtifactArchive.unpack(in,stage);
            }
            String folder=info.optString("folder");
            JSONArray files=new JSONArray(), apks=new JSONArray();
            for(String path:paths){
                if(Thread.currentThread().isInterrupted()||!sameAccount(c,info))throw new InterruptedException();
                if(!BuildMonitor.prefs(c).getBoolean("build_auto_apk",false))throw new IOException("Автозагрузка выключена");
                File file=new File(stage,path);
                boolean apk=path.toLowerCase(Locale.ROOT).endsWith(".apk");
                JSONObject verdict=apk?verifiedApk(file,info.optJSONObject("expect")):null;
                if(apk&&verdict==null){
                    files.put(new JSONObject().put("name",path).put("error","APK не прошёл проверку подписи или версии"));
                    apks.put(new JSONObject().put("file",path).put("status","FAIL"));
                    continue;
                }
                int slash=path.lastIndexOf('/');
                String output=folder+"/files"+(slash<0?"":"/"+path.substring(0,slash));
                String name=slash<0?path:path.substring(slash+1);
                String mime=apk?"application/vnd.android.package-archive":mime(name);
                Uri saved=publish(c,file,output,name,mime);
                created.add(saved);
                files.put(new JSONObject().put("name",path).put("uri",saved.toString()).put("mime",mime).put("apk",apk));
                if(verdict!=null)apks.put(verdict.put("file",path));
            }
            if(!sameAccount(c,info))throw new InterruptedException();
            JSONObject record=new JSONObject(info.toString()).put("files",files).put("download_id",download)
                    .put("downloaded_at",System.currentTimeMillis()).put("unpacked",created.size());
            remember(c,record);
            published=true;
            saveVerdict(c,record,apks);
            boolean verifiedApkSaved=false;
            for(int i=0;i<apks.length();i++){
                JSONObject apk=apks.optJSONObject(i);
                if(apk!=null&&"PASS".equals(apk.optString("status"))){verifiedApkSaved=true;break;}
            }
            BuildMonitor.finishAuto(c,info,true,verifiedApkSaved?"":"ZIP распакован, но пригодный APK не найден");
            finished=true;
            if(verifiedApkSaved)notify(c,record,"Артефакт распакован");
        }catch(InterruptedIOException interrupted){
            throw new InterruptedException();
        }catch(InterruptedException stopped){throw stopped;
        }catch(Exception failure){
            finished=true;
            if(sameAccount(c,info)){
                try{
                    JSONObject row=new JSONObject(info.toString()).put("download_id",download)
                            .put("downloaded_at",System.currentTimeMillis()).put("error",
                                    failure instanceof IOException ? failure.getMessage() : "Автораспаковка не удалась");
                    remember(c,row);
                    BuildMonitor.finishAuto(c,info,true,"ZIP скачан, но не распакован: "+row.optString("error"));
                }catch(Exception ignored){}
            }
        }finally{
            if(!published)
                for(Uri uri:created) remove(c,uri);
            deleteTree(stage);
            if(finished)BuildMonitor.prefs(c).edit().remove(key).commit();
        }
    }

    private static void verifyArchiveDigest(DownloadManager dm,long id,String expected)throws Exception{
        if(expected==null||expected.isEmpty())return;
        if(!expected.matches("(?i)sha256:[a-f0-9]{64}"))throw new IOException("Некорректная контрольная сумма GitHub");
        java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(dm.openDownloadedFile(id))){
            byte[] buf=new byte[65536]; long bytes=0;
            for(int n;(n=in.read(buf))!=-1;){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if((bytes+=n)>BuildArtifactArchive.MAX_DOWNLOAD)throw new IOException("Архив превышает лимит загрузки");
                md.update(buf,0,n);
            }
        }
        StringBuilder actual=new StringBuilder("sha256:");
        for(byte b:md.digest())actual.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));
        if(!actual.toString().equalsIgnoreCase(expected))throw new IOException("Контрольная сумма ZIP не совпадает с GitHub");
    }

    private static void saveVerdict(Context c,JSONObject info,JSONArray apks){
        try{
            JSONObject row=app.githubble.mobile.agent.ApkVerdictStore.entry(info.optLong("artifact_id"),
                info.optString("account"),info.optString("repo"),info.optString("name"),
                info.optLong("run_id"),apks,info.optLong("downloaded_at"));
            String key=app.githubble.mobile.agent.ApkVerdictStore.KEY;
            android.content.SharedPreferences prefs=BuildMonitor.prefs(c);
            prefs.edit().putString(key,app.githubble.mobile.agent.ApkVerdictStore.add(prefs.getString(key,""),row)).apply();
        }catch(Exception ignored){}
    }

    private static JSONObject verifiedApk(File f,JSONObject expected) {
        try{
            // Bound the inner APK too before a verifier inflates its contents.
            try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(f)){
                long expanded=0; int entries=0;
                for(var all=zip.entries();all.hasMoreElements();){
                    long size=all.nextElement().getSize();
                    if(size<0||size>512L*1024*1024||++entries>50000
                            ||(expanded+=size)>1024L*1024*1024) return null;
                }
            }
            ArtifactVerifier.Expectation want=new ArtifactVerifier.Expectation();
            want.requireSignature=true;
            if(expected!=null){
                want.packageId=expected.optString("package","");
                want.versionCode=expected.optLong("version_code",-1);
                want.versionName=expected.optString("version_name","");
            }
            ArtifactVerifier.Report report=ArtifactVerifier.verify(f,want);
            for(ArtifactVerifier.Check check:report.checks)
                if(check.status!=ArtifactVerifier.Status.PASS)return null;
            JSONObject sig=ApkSignatureVerifier.verify(f);
            if(!sig.optBoolean("signature_verified")||report.identity==null)return null;
            return new JSONObject().put("status","PASS").put("sha256",report.sha256)
                    .put("signature_verified",true).put("certificate_sha256",sig.optString("certificate_sha256"))
                    .put("package",report.identity.packageName).put("version_name",report.identity.versionName)
                    .put("version_code",report.identity.versionCode);
        }catch(Exception invalid){return null;}
    }

    private static Uri publish(Context c,File from,String dir,String name,String mime)throws IOException{
        if(Build.VERSION.SDK_INT<29){
            File root=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File parent=new File(root,dir), dest=new File(parent,name);
            if((!parent.isDirectory()&&!parent.mkdirs())||!dest.createNewFile())throw new IOException("Нет доступа к папке загрузок");
            try(OutputStream out=new FileOutputStream(dest)){copy(from,out);}
            catch(IOException e){dest.delete();throw e;}
            return FileProvider.getUriForFile(c,c.getPackageName()+".agentmedia",dest);
        }
        ContentResolver resolver=c.getContentResolver();
        ContentValues meta=new ContentValues();
        meta.put(MediaStore.Downloads.DISPLAY_NAME,name);
        meta.put(MediaStore.Downloads.MIME_TYPE,mime);
        meta.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/"+dir+"/");
        meta.put(MediaStore.Downloads.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,meta);
        if(uri==null)throw new IOException("Не удалось создать файл в Download/GitHubble");
        try{
            try(OutputStream out=resolver.openOutputStream(uri)){
                if(out==null)throw new IOException("Не удалось открыть файл");
                copy(from,out);
            }
            ContentValues ready=new ContentValues();
            ready.put(MediaStore.Downloads.IS_PENDING,0);
            if(resolver.update(uri,ready,null,null)!=1)throw new IOException("Не удалось завершить запись файла");
            return uri;
        }catch(Exception failed){
            remove(c,uri);
            throw failed instanceof IOException?(IOException)failed:new IOException(failed);
        }
    }

    private static void copy(File from,OutputStream out)throws IOException{
        try(InputStream in=new FileInputStream(from)){
            byte[] buf=new byte[65536];
            for(int n;(n=in.read(buf))!=-1;){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                out.write(buf,0,n);
            }
        }
    }
    private static void remove(Context c,Uri uri){try{c.getContentResolver().delete(uri,null,null);}catch(Exception ignored){}}
    private static void deleteTree(File f){
        if(f==null)return;
        File[] children=f.listFiles();
        if(children!=null)for(File child:children)deleteTree(child);
        f.delete();
    }
    private static String mime(String name){
        int dot=name.lastIndexOf('.');
        String mime=dot<0?null:MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot+1).toLowerCase(Locale.ROOT));
        return mime==null?"application/octet-stream":mime;
    }

    private static void notify(Context c,JSONObject row,String title){
        if(!BuildMonitor.prefs(c).getBoolean("build_notifications",true))return;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                !=android.content.pm.PackageManager.PERMISSION_GRANTED)return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm==null)return;
        BuildMonitor.createChannel(c);
        long id=row.optLong("download_id");
        Intent open=new Intent(c,MainActivity.class).setAction(OPEN)
                .setData(Uri.parse("githubble-artifact://download/"+id)).putExtra("download_id",id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent target=PendingIntent.getActivity(c,(int)id,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        String subtitle=row.optString("repo")+" · сборка №"+row.optLong("run_id")+" · артефакт №"+row.optLong("artifact_id");
        nm.notify(BuildMonitor.notificationTag(BuildMonitor.account(c),row.optString("repo")),1,new Notification.Builder(c,BuildMonitor.CHANNEL)
                .setSmallIcon(R.drawable.ic_repository).setContentTitle(title+": "+row.optString("name"))
                .setContentText(subtitle).setContentIntent(target).setAutoCancel(true)
                .setStyle(new Notification.BigTextStyle().bigText(subtitle)).build());
    }
}

package app.githubble.mobile.agent;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** Writes no GitHub data: only hands off an existing run to a user-selected private service. */
public final class BackgroundCiClient {
    private BackgroundCiClient() {}

    public static String origin(String value) {
        URI uri = URI.create(value.trim());
        String host = uri.getHost(), path = uri.getRawPath();
        if (!"https".equals(uri.getScheme()) || host == null || uri.getRawUserInfo() != null ||
            uri.getRawQuery() != null || uri.getRawFragment() != null ||
            (!"".equals(path) && !"/".equals(path)) || uri.getPort() > 65535 || uri.getPort() == 0)
            throw new IllegalArgumentException("Нужен адрес HTTPS без пути, например https://runner.example.org");
        return "https://" + host + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    }

    public static JSONObject pin(String thread, JSONObject ci) throws Exception {
        String repo = ci.getString("repository"), branch = ci.getString("branch"), sha = ci.getString("sha");
        long run = ci.getLong("runId");
        String id = thread + "_" + run;
        if (!id.matches("[A-Za-z0-9_-]{8,64}") || !repo.matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}") ||
            repo.endsWith("/.") || repo.endsWith("/..") || !branch.matches("[A-Za-z0-9_./-]{1,240}") || branch.contains("..") ||
            branch.startsWith("/") || branch.endsWith("/") || branch.contains("//") || !sha.matches("[a-f0-9]{40}") || run <= 0 ||
            !java.util.Arrays.asList("TRACKING","COMPLETED").contains(ci.optString("state")))
            throw new IllegalArgumentException("Сначала нужен опознанный запуск Actions для этой задачи");
        return new JSONObject().put("task_id",id).put("repository",repo).put("branch",branch).put("sha",sha).put("run_id",run);
    }

    public static JSONObject request(String endpoint, String secret, JSONObject pin, String method) throws Exception {
        if (!secret.matches("[A-Za-z0-9_-]{43,128}")) throw new IllegalArgumentException("Некорректный ключ фонового исполнителя");
        if (!java.util.Arrays.asList("GET","POST","DELETE").contains(method)) throw new IllegalArgumentException("Unknown method");
        String id=pin.getString("task_id");
        if (!id.matches("[A-Za-z0-9_-]{8,64}")) throw new IllegalArgumentException("Invalid task identity");
        String path = "/v1/jobs" + ("POST".equals(method) ? "" : "/" + id);
        HttpsURLConnection conn = (HttpsURLConnection) URI.create(origin(endpoint) + path).toURL().openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setRequestMethod(method);
            conn.setRequestProperty("Authorization","Bearer " + secret);
            conn.setRequestProperty("Accept","application/json");
            if ("POST".equals(method)) {
                byte[] body=pin.toString().getBytes(StandardCharsets.UTF_8);
                conn.setRequestProperty("Content-Type","application/json");
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(body.length);
                try (java.io.OutputStream out=conn.getOutputStream()) { out.write(body); }
            }
            int status=conn.getResponseCode();
            if (status != ("POST".equals(method)?202:200)) throw new IOException("Исполнитель ответил HTTP " + status);
            JSONObject result;
            try (InputStream in=conn.getInputStream(); ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                byte[] buf=new byte[2048];
                for(int n;(n=in.read(buf))!=-1;) {
                    if(bytes.size()+n>100000) throw new IOException("Ответ слишком большой");
                    bytes.write(buf,0,n);
                }
                result=new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
            }
            verifyPin(pin,result);
            return result;
        } finally { conn.disconnect(); }
    }

    static void verifyPin(JSONObject expected, JSONObject actual) throws Exception {
        if (!expected.getString("task_id").equals(actual.getString("task_id")) ||
            !expected.getString("repository").equalsIgnoreCase(actual.getString("repository")) ||
            !expected.getString("branch").equals(actual.getString("branch")) ||
            !expected.getString("sha").equals(actual.getString("sha")) || expected.getLong("run_id")!=actual.getLong("run_id"))
            throw new IOException("Исполнитель вернул данные другого запуска; результат отклонён");
    }

    public static String status(JSONObject job) {
        switch(job.optString("state")) {
            case "QUEUED": return "Принято в очередь. Можно закрыть приложение.";
            case "TRACKING": return "GitHub Actions ещё выполняется.";
            case "RETRY": return "GitHub временно недоступен. Исполнитель проверит снова.";
            case "COMPLETED": return "Actions прошёл, GitHub опубликовал артефакты. Содержимое и подпись APK ещё не проверены.";
            case "NO_ARTIFACT": return "Actions прошёл, но исполнитель не смог привязать пригодный артефакт к этому запуску.";
            case "CI_FAILED": return "Actions завершился неуспешно. Детали доступны в GitHub; код не менялся.";
            case "MISMATCH": return "Commit, ветка, репозиторий или попытка изменились. Результат не принят.";
            case "ACCESS_BLOCKED": return "У исполнителя нет доступа к запуску или GitHub отказал в запросе.";
            case "CANCELLED": return "Наблюдение остановлено. Сам запуск Actions не отменён.";
            case "TIMED_OUT": return "Истекло время ожидания. Проверьте запуск в GitHub.";
            default: return "Состояние не распознано. Проверьте запуск в GitHub.";
        }
    }
}

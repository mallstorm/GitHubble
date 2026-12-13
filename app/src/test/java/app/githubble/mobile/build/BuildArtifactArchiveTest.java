package app.githubble.mobile.build;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class BuildArtifactArchiveTest {
    private static InputStream zip(String... entries)throws Exception{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(data)){
            for(String name:entries){
                zip.putNextEntry(new ZipEntry(name));
                zip.write(new byte[]{1,2,3});
                zip.closeEntry();
            }
        }
        return new ByteArrayInputStream(data.toByteArray());
    }
    @Test public void archivesKeepNestedFilesAndHaveDistinctRunFolders()throws Exception{
        File stage=Files.createTempDirectory("safe-artifact-test").toFile();
        assertEquals(List.of("release/app.apk","SHA256SUMS.txt"),
                BuildArtifactArchive.unpack(zip("release/app.apk","SHA256SUMS.txt"),stage));
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(stage.toPath().resolve("release/app.apk")));
        String a=BuildArtifactArchive.folder("mallstorm/GitHubble",35,117,1);
        assertTrue(a.startsWith("GitHubble/mallstorm/GitHubble/"));
        assertTrue(a.endsWith("_run-35_artifact-117"));
        assertNotEquals(a,BuildArtifactArchive.folder("mallstorm/GitHubble",36,118,1));
        assertNotEquals(a,BuildArtifactArchive.folder("mallstorm/GitHubble",35,117,2));
    }
    @Test public void rejectsUnsafeAndCollidingPaths()throws Exception{
        for(String[] names:new String[][]{{"../outside"},{"dir/../../outside"},{"/outside"},
                {"..\\outside"},{"C:/outside"},{"a:b"},{"a?","a*"},{"a","A"}}){
            assertThrows(IOException.class,()->BuildArtifactArchive.unpack(zip(names),
                    Files.createTempDirectory("unsafe-artifact-test").toFile()));
        }
    }
    @Test public void autosavesNewSuccessfulArtifactsWithoutReplayingHistory()throws Exception{
        JSONArray runs=new JSONArray();
        for(int run:new int[]{105,103,101}){
            JSONArray items=new JSONArray().put(new JSONObject().put("id",run*10).put("size_in_bytes",32))
                    .put(new JSONObject().put("id",run*10+1).put("size_in_bytes",48))
                    .put(new JSONObject().put("id",run*10+2).put("size_in_bytes",32).put("expired",true));
            runs.put(new JSONObject().put("id",run).put("status","completed")
                    .put("conclusion",run==105?"failure":"success").put("artifacts",items));
        }
        List<JSONObject> out=BuildAutoDownloadPolicy.eligible(runs,101);
        assertEquals(2,out.size());
        assertEquals(103L,out.get(0).optLong("owning_run"));
        assertEquals(1031L,out.get(1).optLong("id"));
    }
}

package app.githubble.mobile.preview;

import app.githubble.mobile.network.GitHubApiClient;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Loads repository contents safely and classifies them before rendering. */
public final class FilePreviewController {
    public enum Type { TEXT, IMAGE, SVG, PDF, BINARY, TOO_LARGE }
    public static final class Preview {
        public final Type type; public final String name; public final String mime; public final byte[] bytes; public final String text; public final long declaredSize; public final String htmlUrl;
        Preview(Type type,String name,String mime,byte[] bytes,String text,long declaredSize,String htmlUrl){this.type=type;this.name=name;this.mime=mime;this.bytes=bytes;this.text=text;this.declaredSize=declaredSize;this.htmlUrl=htmlUrl;}
    }
    private static final int MAX_INLINE_BYTES=12*1024*1024;
    private final GitHubApiClient api;
    public FilePreviewController(GitHubApiClient api){this.api=api;}

    public Preview load(String full,String branch,String path,String name,long declaredSize,String downloadUrl,String htmlUrl)throws Exception{
        if(declaredSize>MAX_INLINE_BYTES)return new Preview(Type.TOO_LARGE,name,mime(name),new byte[0],"",declaredSize,htmlUrl);
        Preview pinned=loadPinned(full,branch,path,name,declaredSize);
        return new Preview(pinned.type,pinned.name,pinned.mime,pinned.bytes,pinned.text,pinned.declaredSize,htmlUrl==null?"":htmlUrl);
    }

    public Preview loadPinned(String full,String ref,String path,String name,long declaredSize)throws Exception{
        String mime=mime(name);
        if(declaredSize>MAX_INLINE_BYTES)return new Preview(Type.TOO_LARGE,name,mime,new byte[0],"",declaredSize,"");
        byte[] data=api.readRepositoryFile(full,ref,path,MAX_INLINE_BYTES);
        Type type=classify(name,mime,data);
        String text=(type==Type.TEXT||type==Type.SVG)?new String(data,StandardCharsets.UTF_8):"";
        return new Preview(type,name,mime,data,text,data.length,"");
    }

    private static Type classify(String name,String mime,byte[] data){
        String lower=name==null?"":name.toLowerCase(Locale.ROOT);
        if(lower.endsWith(".svg")||mime.contains("svg"))return Type.SVG;
        if(lower.endsWith(".pdf")||mime.equals("application/pdf"))return Type.PDF;
        if(mime.startsWith("image/")||lower.matches(".*\\.(png|jpg|jpeg|webp|gif|bmp)$"))return Type.IMAGE;
        for(byte b:data)if(b==0)return Type.BINARY;
        if(isTextExtension(lower)||looksText(data))return Type.TEXT;
        return Type.BINARY;
    }
    private static boolean isTextExtension(String n){return n.matches(".*\\.(java|kt|kts|xml|json|md|txt|gradle|properties|yml|yaml|toml|sh|ps1|py|js|ts|tsx|jsx|c|cc|cpp|h|hpp|cs|go|rs|php|rb|html|css|scss|sql|ini|cfg|conf|gitignore)$");}
    private static boolean looksText(byte[] data){if(data.length==0)return true;int suspicious=0;int limit=Math.min(data.length,4096);for(int i=0;i<limit;i++){int b=data[i]&255;if(b<9||(b>13&&b<32))suspicious++;}return suspicious<Math.max(2,limit/40);}
    private static String mime(String name){String n=name==null?"":name.toLowerCase(Locale.ROOT);if(n.endsWith(".pdf"))return "application/pdf";if(n.endsWith(".svg"))return "image/svg+xml";if(n.matches(".*\\.(png)$"))return "image/png";if(n.matches(".*\\.(jpg|jpeg)$"))return "image/jpeg";if(n.endsWith(".webp"))return "image/webp";if(n.endsWith(".gif"))return "image/gif";return isTextExtension(n)?"text/plain":"application/octet-stream";}
}

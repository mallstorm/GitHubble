package app.githubble.mobile.navigation;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Parse only known GitHub resources; do not infer a ref boundary inside blob/tree paths. */
public final class GitHubDestination {
    public enum Kind { REPOSITORY, COMMIT, PULL, ISSUE, RUN, BLOB, TREE }
    public final Kind kind;
    public final String repository, sha, fragment;
    public final long id, job;
    public final List<String> tail;
    private GitHubDestination(Kind kind,String repo,String sha,long id,long job,String fragment,List<String> tail) {
        this.kind=kind; this.repository=repo; this.sha=sha; this.id=id; this.job=job;
        this.fragment=fragment==null?"":fragment; this.tail=Collections.unmodifiableList(new ArrayList<>(tail));
    }
    public static GitHubDestination parse(String url) {
        if(url==null || url.length()>8192) return null;
        try {
            URI u=new URI(url);
            if(!"https".equalsIgnoreCase(u.getScheme()) || !"github.com".equalsIgnoreCase(u.getHost()) ||
               u.getUserInfo()!=null || (u.getPort()!=-1&&u.getPort()!=443)) return null;
            String path=u.getRawPath();
            if(path==null || !path.startsWith("/")) return null;
            String[] pieces=path.substring(1).split("/",-1);
            List<String> parts=new ArrayList<>();
            for(int i=0;i<pieces.length;i++) {
                if(i==pieces.length-1 && pieces[i].isEmpty()) break;
                String part=URI.create("https://github.com/"+pieces[i]).getPath().substring(1);
                if(part.isEmpty()||part.equals(".")||part.equals("..")||part.contains("/")||part.contains("\\")||
                    part.chars().anyMatch(Character::isISOControl)) return null;
                parts.add(part);
            }
            if(parts.size()<2 || !parts.get(0).matches("[A-Za-z0-9][A-Za-z0-9-]*") ||
               !parts.get(1).matches("[A-Za-z0-9_.-]+")) return null;
            String owner=parts.get(0), name=parts.get(1), repo=owner+"/"+name;
            if(owner.matches("(?i)settings|apps|organizations|features|marketplace|topics|collections|sponsors|login|signup|search|notifications|orgs|users|codespaces|account|site|about|security|pricing|contact|readme|enterprise|events|customer-stories|solutions|resources|explore|trending")) return null;
            Kind k; String sha=""; long id=0,job=0; List<String> tail=Collections.emptyList();
            if(parts.size()==2) k=Kind.REPOSITORY;
            else {
                switch(parts.get(2)) {
                    case "commit":
                        if(parts.size()!=4 || !parts.get(3).matches("(?i)[0-9a-f]{7,40}"))return null;
                        k=Kind.COMMIT; sha=parts.get(3); break;
                    case "pull":
                    case "issues":
                        boolean pull="pull".equals(parts.get(2));
                        if(parts.size()<4||(!pull&&parts.size()!=4)||parts.size()>6)return null;
                        if(parts.size()>=5 && (!pull||!parts.get(4).matches("files|commits|checks")))return null;
                        if(parts.size()==6 && (!"commits".equals(parts.get(4))||!parts.get(5).matches("(?i)[0-9a-f]{7,40}")))return null;
                        id=number(parts.get(3)); if(id==0 || id>Integer.MAX_VALUE)return null;
                        k=pull?Kind.PULL:Kind.ISSUE; tail=parts.subList(4,parts.size()); break;
                    case "actions":
                        if((parts.size()!=5&&parts.size()!=7)||!"runs".equals(parts.get(3)))return null;
                        id=number(parts.get(4)); if(id==0)return null;
                        if(parts.size()==7) {if(!"job".equals(parts.get(5)))return null; job=number(parts.get(6));if(job==0)return null;}
                        k=Kind.RUN;break;
                    case "blob":
                    case "tree":
                        k="blob".equals(parts.get(2))?Kind.BLOB:Kind.TREE;
                        if(parts.size()<(k==Kind.BLOB?5:4)||parts.size()>45)return null;
                        tail=parts.subList(3,parts.size());break;
                    default:return null;
                }
            }
            return new GitHubDestination(k,repo,sha,id,job,u.getFragment(),tail);
        }catch(IllegalArgumentException|java.net.URISyntaxException e){return null;}
    }
    public int firstLine() {
        if(!fragment.matches("L[0-9]+(-L[0-9]+)?"))return 0;
        long l=number(fragment.substring(1).split("-")[0]);
        return l<=Integer.MAX_VALUE?(int)l:0;
    }
    private static long number(String s) {
        if(!s.matches("[1-9][0-9]{0,18}"))return 0;
        try{return Long.parseLong(s);}catch(NumberFormatException e){return 0;}
    }
}


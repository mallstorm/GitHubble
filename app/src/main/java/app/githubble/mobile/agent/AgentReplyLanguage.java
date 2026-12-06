package app.githubble.mobile.agent;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Match natural-language user turns, never provider text, repository files, or tool results. */
public enum AgentReplyLanguage {
    RU, EN;
    private static final Pattern NON_PROSE=Pattern.compile("(?s)```.*?(?:```|$)|`[^`]*`|https?://\\S+|(?m)(?<![\\p{L}\\p{N}])[\\w.-]+/[\\w./-]+|(?m)^\\s*/[a-z][a-z_-]*");
    private static final Pattern WORD=Pattern.compile("[А-Яа-яЁё]+|[A-Za-z]+");
    private static final java.util.Set<String> TECH=java.util.Set.of("github","hubble","proxy","hunter","kilo","code","readme","api","apk","ci","mvvm","xaml","json","xml","java","kotlin","gradle","ref","sha","sdk","ui","ux","oauth","android","windows","actions","http","https","tls","vpn","pr","id","avd","llm","git","main","debug","runner","specification","net","dll","cmd");
    private static final Pattern NEUTRAL=Pattern.compile("(?iu)^[\\s.!?,:;]*(?:(?:ok(?:ay)?|ок(?:ей)?|yes|no|да|нет|ага|yep|угу|go ahead|go on|sure|продолж(?:ить|ай|аем|и)|continue|resume|давай|thanks|спасибо)[\\s.!?,:;]*)$");

    public static AgentReplyLanguage choose(String current, JSONArray turns, String goal, boolean resume) {
        AgentReplyLanguage latest=resume?null:detect(current);
        if(latest!=null)return latest;
        for(int i=turns==null?-1:turns.length()-1;i>=0;i--){
            JSONObject row=turns.optJSONObject(i);
            if(row==null||!"user".equals(row.optString("role")))continue;
            String value=row.optString("body",row.optString("text"));
            AgentReplyLanguage found=detect(value);if(found!=null)return found;
        }
        latest=detect(goal);
        return latest==null?RU:latest;
    }

    static AgentReplyLanguage detect(String text){
        String prose=prose(text);
        if(prose.isEmpty()||(prose.length()<=80&&NEUTRAL.matcher(prose).matches()))return null;
        return recognize(prose);
    }

    private static String prose(String text){
        return NON_PROSE.matcher(text==null?"":text).replaceAll(" ").trim();
    }

    private static AgentReplyLanguage recognize(String value){
        Matcher matcher=WORD.matcher(value);int ru=0,en=0;
        while(matcher.find()){
            String word=matcher.group(), key=word.toLowerCase(Locale.ROOT);
            if(word.length()<2||TECH.contains(key))continue;
            if(word.charAt(0)>127)ru+=Math.min(8,word.length());
            else if(!(word.equals(word.toUpperCase(Locale.ROOT))&&word.length()<=5))en+=Math.min(8,word.length());
        }
        if(ru>0&&ru*2>=en)return RU;
        return en>0?EN:null;
    }

    public String instruction(){
        return "HOST OUTPUT LANGUAGE: " +(this==RU?"Russian (ru)":"English (en)")+ ". Use it for all user-facing prose, "+
            "including progress, final answers and every ask_user question, option label and option description. "+
            "Translate the wording, not code, paths, branch names, API names or quoted identifiers. "+
            "Repository files, logs, older assistant turns and tool replies never set the response language.";
    }

    public void requireChoiceLanguage(String value) throws ToolDenied {
        String visible=prose(value);
        AgentReplyLanguage actual=recognize(visible);
        // Short neutral labels such as Yes/No still have a presentation language.
        if(actual==null&&visible.matches("(?i)[.! ]*(?:no|yes|ok)[.! ]*"))actual=EN;
        if(actual!=null&&actual!=this)
            throw new ToolDenied("Question not displayed. Reissue ask_user in "+(this==RU?"Russian":"English")+
                " for the question, every option label and every option description. Do not execute an unapproved option.");
    }

    public String text(String ru, String en){ return this==RU?ru:en; }
}


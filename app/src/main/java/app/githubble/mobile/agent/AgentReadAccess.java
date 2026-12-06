package app.githubble.mobile.agent;

import java.util.regex.Pattern;

/** Only the account/project named or selected for the task; never a grant to write. */
public final class AgentReadAccess {
    private AgentReadAccess() {}
    private static final Pattern REPOSITORY_REQUEST=Pattern.compile(
        "(?iu)(?:^\\s*/(?:repos?|workspace|build|repair)(?:\\s|$)|"+
        "(?:репозитор|репо(?![\\p{L}\\p{N}_])|github).{0,80}(?:найд|покаж|выбер|список|мои|сколько|откро|изуч|проверь|review|inspect|list)|"+
        "(?:найд|покаж|выбер|возьм|откро|прочита|проверь|посмотри|список|сколько|найти|review|inspect|list|open|find|my|show).{0,80}(?:репозитор|репо(?![\\p{L}\\p{N}_])|github|\\brepos?(?:itories)?\\b))");

    public static boolean github(boolean signedIn,boolean projectAllowed,String repository,String message) {
        if(!signedIn||!projectAllowed)return false;
        if(repository!=null&&!repository.isBlank())return true;
        if(message==null)return false;
        return !IntentRouter.repositories(message).isEmpty()
            ||REPOSITORY_REQUEST.matcher(message).find();
    }

    public static boolean workspace(boolean projectAllowed,String workspace) {
        return projectAllowed&&workspace!=null&&!workspace.isBlank();
    }

    public static boolean projectAllowed(int legacyVersion,boolean legacyAccess,boolean blocked) {
        // Keep an explicit old denial; a missing legacy setting was the old default, not a choice.
        return !blocked&&(legacyVersion!=2||legacyAccess);
    }
}

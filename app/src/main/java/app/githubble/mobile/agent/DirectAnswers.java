package app.githubble.mobile.agent;

/** Metadata answers use actual GitHub facts without sending account data to an external model. */
public final class DirectAnswers {
    private DirectAnswers() {}
    public static boolean handles(String question) {
        if(!AgentInstructions.directAnswers())return false;
        if(question==null||question.length()>1500)return false;
        // An exact metadata check stays local, even if the repository is called e.g. "Build".
        if(!GitHubReadLoop.repositoryTarget(question).isEmpty())return true;
        String q=question.toLowerCase(java.util.Locale.ROOT);
        boolean changes=q.matches("(?s).*(?:исправ|измен|созда|добав|собер|сборк|удал|repair|fix|edit|build|create|delete).*");
        // Cross-check of all projects against all accounts is answered from the GitHub API, never guessed by a model.
        if(!changes&&GitHubReadLoop.wantsAccountMatrix(question)&&GitHubReadLoop.isDirectRepositoryQuestion(question))return true;
        if(question.length()>300)return false;
        IntentRouter.Kind kind=IntentRouter.classify(question);
        if(kind==IntentRouter.Kind.PICK_REPO||kind==IntentRouter.Kind.CONTINUE)return false;
        if(q.matches("(?s).*(?:исправ|измен|проанализ|анализ|созда|добав|собер|сборк|repair|fix|edit|build|review|analy).*"))return false;
        return GitHubReadLoop.isDirectRepositoryQuestion(question);
    }
    public static boolean isRepositoryLookup(String question) {
        return question!=null&&!GitHubReadLoop.repositoryTarget(question).isEmpty();
    }
    /** Resolve a short anaphora only from the immediately preceding user turn. Never use model text as authority. */
    public static String repositoryQuery(String question,org.json.JSONArray recent){
        if(handles(question))return question;
        if(!AgentInstructions.directAnswers()||question==null||recent==null)return null;
        if(!question.trim().matches("(?iu)^(?:перечисли(?:те)?|покажи(?:те)?|выведи(?:те)?|list|show)\\s+(?:вс[её]|их|поим[её]нно|all|them)[\\s.!?]*$"))
            return null;
        for(int i=recent.length()-1;i>=0;i--){
            org.json.JSONObject turn=recent.optJSONObject(i);
            if(turn==null||!"user".equals(turn.optString("role")))continue;
            String previous=turn.optString("body");
            if(!handles(previous)||previous.trim().equalsIgnoreCase("/github whoami"))return null;
            // A follow-up to an individual lookup stays scoped to that same repository.
            if(isRepositoryLookup(previous))return previous;
            return "Покажи список репозиториев по предыдущему запросу: "+previous;
        }
        return null;
    }
    public static String answer(GitHubAgentBridge github,String account,String question) throws Exception {
        return GitHubReadLoop.directAnswer(github,account,question);
    }
}

package app.githubble.mobile.agent;

import org.junit.Test;
import static org.junit.Assert.*;

public final class GitHubReadLoopTest {
    @Test public void detectsRepositoryQuestionsWithoutRunningAnAI(){
        assertTrue(GitHubReadLoop.isDirectRepositoryQuestion("сколько репозиториев ты видишь на аккаунте"));
        assertTrue(GitHubReadLoop.isDirectRepositoryQuestion("покажи мои репозитории"));
        assertTrue(GitHubReadLoop.isDirectRepositoryQuestion("what repositories can you see? list them"));
        assertTrue(GitHubReadLoop.isDirectRepositoryQuestion("/repos"));
        assertTrue(GitHubReadLoop.isDirectRepositoryQuestion("/github whoami"));
    }
    @Test public void doesNotInterceptMutatingCommandsOrNormalChat(){
        assertFalse(GitHubReadLoop.isDirectRepositoryQuestion("привет"));
        assertFalse(GitHubReadLoop.isDirectRepositoryQuestion("создай репозиторий test"));
        assertFalse(GitHubReadLoop.isDirectRepositoryQuestion("удали репозиторий user/test"));
        assertFalse(GitHubReadLoop.isDirectRepositoryQuestion("опубликуй workspace в github"));
        assertFalse(GitHubReadLoop.isDirectRepositoryQuestion(null));
    }
    @Test public void exactNamedRepositoryCheckTakesItsOwnRoute(){
        assertEquals("Cotton",GitHubReadLoop.repositoryTarget("Репозиторий Cotton видишь?"));
        assertTrue(DirectAnswers.handles("Репозиторий Cotton видишь?"));
        assertEquals("mallstorm/Cotton",GitHubReadLoop.repositoryTarget("Видишь ли ты репозиторий `mallstorm/Cotton`?"));
        assertEquals("org/topic-v2.0",GitHubReadLoop.repositoryTarget("Can you see the repository org/topic-v2.0?"));
        assertEquals("Build",GitHubReadLoop.repositoryTarget("Репозиторий Build видишь?"));
        assertTrue(DirectAnswers.handles("Репозиторий Build видишь?"));
        assertEquals("",GitHubReadLoop.repositoryTarget("покажи мои репозитории"));
        assertEquals("",GitHubReadLoop.repositoryTarget("Сопоставь репозитории по всем аккаунтам"));
        assertEquals("",GitHubReadLoop.repositoryTarget("сколько репозиториев ты видишь на аккаунте"));
    }
    @Test public void namedCodingTasksDoNotDegenerateIntoInventory(){
        for(String q:new String[]{
            "Репозиторий Cotton видишь? Исправь баг в приложении",
            "Покажи репозиторий org/Cotton и собери APK",
            "Проверь репозиторий Cotton",
            "Покажи файлы репозитория Cotton",
            "Покажи список веток репозитория Cotton",
            "Сравни репозитории owner/a и owner/b по коду на этих аккаунтах",
            "Show repositories and build Cotton", "Show repository owner/Cotton workflows",
            "Посмотри репозиторий Cotton видишь ли проблему в сборке?"
        }){
            assertEquals(q,"",GitHubReadLoop.repositoryTarget(q));
            assertFalse(q,DirectAnswers.handles(q));
            assertFalse(q,GitHubReadLoop.isDirectRepositoryQuestion(q));
        }
        assertEquals("",GitHubReadLoop.repositoryTarget("Покажи репозиторий owner/../other"));
        assertEquals("",GitHubReadLoop.repositoryTarget("Покажи репозиторий `owner/..`"));
    }
    @Test public void targetVisibilityAnswerNeverPrintsTheRestOf44Repositories()throws Exception{
        GitHubReadLoop.RepositoryMatches matches=new GitHubReadLoop.RepositoryMatches("Cotton");
        for(int i=0;i<43;i++)assertFalse(matches.include(repo("mallstorm/OtherRepo"+i,false)));
        assertFalse(matches.include(repo("mallstorm/Cotton-old",false)));
        assertTrue(matches.include(repo("mallstorm/Cotton",true)));
        assertTrue(matches.include(repo("Mallstorm/cotton",true)));
        String answer=matches.answer();
        assertTrue(answer,answer.startsWith("Да, вижу: [mallstorm/Cotton](https://github.com/mallstorm/Cotton)"));
        assertTrue(answer,answer.contains("приватный"));
        assertFalse(answer,answer.contains("OtherRepo"));
        assertFalse(answer,answer.contains("Cotton-old"));
        assertFalse(answer,answer.contains("несколько"));
    }
    @Test public void qualifiedAnswerRejectsOtherOwnersAndReportsMissesHonestly()throws Exception{
        GitHubReadLoop.RepositoryMatches matches=new GitHubReadLoop.RepositoryMatches("mallstorm/Cotton");
        assertFalse(matches.include(repo("other/Cotton",true)));
        assertTrue(matches.answer(),matches.answer().contains("не вижу"));
        assertFalse(matches.answer(),matches.answer().contains("не существует"));
        matches.incomplete=true;
        assertTrue(matches.answer(),matches.answer().contains("Не удалось полностью проверить"));
        assertTrue(matches.include(repo("Mallstorm/Cotton",true)));
        assertFalse(matches.answer(),matches.answer().contains("other/Cotton"));
    }
    @Test public void sameNameAcrossOwnersShowsAtMostFiveInStableOrder()throws Exception{
        GitHubReadLoop.RepositoryMatches matches=new GitHubReadLoop.RepositoryMatches("Cotton");
        for(int i=6;i>=1;i--)matches.include(repo("owner"+i+"/Cotton",false));
        String answer=matches.answer();
        assertTrue(answer,answer.indexOf("owner1/Cotton")<answer.indexOf("owner5/Cotton"));
        assertTrue(answer,answer.contains("Показаны первые 5 совпадений"));
        assertFalse(answer,answer.contains("owner6/Cotton"));
    }
    private static org.json.JSONObject repo(String fullName,boolean isPrivate)throws Exception{
        return new org.json.JSONObject().put("full_name",fullName).put("private",isPrivate);
    }
    private static org.json.JSONObject sample()throws Exception{
        org.json.JSONArray a=new org.json.JSONArray().put(new org.json.JSONObject().put("full_name","mallstorm/OmniChat").put("private",true))
            .put(new org.json.JSONObject().put("full_name","mallstorm/GitHubble").put("private",false));
        org.json.JSONArray b=new org.json.JSONArray().put(new org.json.JSONObject().put("full_name","marwell4/OmniChat").put("private",true))
            .put(new org.json.JSONObject().put("full_name","mallstorm/GitHubble").put("private",false));
        return new org.json.JSONObject().put("total_repositories",4).put("accounts",new org.json.JSONArray()
            .put(new org.json.JSONObject().put("login","mallstorm").put("active",true).put("count",2).put("repositories",a))
            .put(new org.json.JSONObject().put("login","marwell4").put("count",2).put("repositories",b)));
    }
    @Test public void comparisonIsAMarkdownTableOfProjectsByAccount()throws Exception{
        String text=GitHubReadLoop.allAccountsAnswer(sample(),false,true);
        assertTrue(text,text.contains("| Проект | mallstorm | marwell4 |"));
        assertTrue(text,text.contains("| OmniChat | ✅ | ✅ |"));
        assertTrue(text,text.contains("| GitHubble | ✅ | 🔗 |"));
        assertTrue(text,text.contains("| @mallstorm (активный) | 2 · приватных 1 |"));
    }
    @Test public void listingIsATablePerAccount()throws Exception{
        String text=GitHubReadLoop.allAccountsAnswer(sample(),false,false);
        assertTrue(text,text.contains("## @marwell4 — 2"));
        assertTrue(text,text.contains("| marwell4/OmniChat | приватный |"));
        assertFalse(text,text.contains("• "));
    }
    @Test public void recognisesComparisonWording(){
        assertTrue(GitHubReadLoop.wantsComparison("Сравни все репозитории и какие проекты на каком аккаунте есть. Табличный вид."));
        assertFalse(GitHubReadLoop.wantsComparison("покажи мои репозитории"));
    }
    @Test public void findsTheNamedAccountEvenWhenSpelledInRussian()throws Exception{
        org.json.JSONArray accounts=sample().getJSONArray("accounts");
        assertEquals("mallstorm",GitHubReadLoop.namedAccount("Сколько репозиториев на аккаунте Малстором?",accounts));
        assertEquals("mallstorm",GitHubReadLoop.namedAccount("сколько репозиториев у Малтсторм",accounts));
        assertEquals("marwell4",GitHubReadLoop.namedAccount("репозитории @marwell4",accounts));
        assertEquals("",GitHubReadLoop.namedAccount("Сколько репозиториев на аккаунте?",accounts));
        assertEquals("",GitHubReadLoop.namedAccount("Сравни все репозитории и какие проекты на каком аккаунте есть. Табличный вид.",accounts));
    }
    @Test public void accountMatrixIntentNeedsRepositoriesAndAccounts(){
        assertTrue(GitHubReadLoop.wantsAccountMatrix("Проанализируй сколько аккаунтов подключенных ты видишь и сопоставь все репозитории"));
        assertTrue(GitHubReadLoop.wantsAccountMatrix("Сравни все репозитории и какие проекты на каком аккаунте есть"));
        assertFalse(GitHubReadLoop.wantsAccountMatrix("Сравни репозитории owner/a и owner/b по коду"));
        assertFalse(GitHubReadLoop.wantsAccountMatrix("покажи мои репозитории"));
        assertTrue(GitHubReadLoop.isDirectRepositoryQuestion("Сопоставь репозитории по всем аккаунтам"));
        assertTrue(DirectAnswers.handles("Проанализируй сколько аккаунтов подключенных ты видишь и сопоставь все репозитории"));
    }
}

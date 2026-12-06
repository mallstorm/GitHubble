package app.githubble.mobile.agent;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class DirectAnswersFollowUpTest {
    @Test public void actualRussianDictationRoutesWithoutModel() throws Exception {
        assertEquals("перечисли репозиторию",DirectAnswers.repositoryQuery("перечисли репозиторию",new JSONArray()));
        JSONArray recent=new JSONArray()
            .put(new JSONObject().put("role","user").put("body","сколько репозиториев ты видишь на аккаунте @mallstorm"))
            .put(new JSONObject().put("role","agent").put("body","28 репозиториев"));
        String query=DirectAnswers.repositoryQuery("Перечисли все",recent);
        assertNotNull(query);
        assertTrue(query.contains("Покажи список репозиториев"));
        assertTrue(query.contains("@mallstorm"));
    }

    @Test public void singularLookupDoesNotTurnFollowUpIntoAccountInventory() throws Exception {
        String first="Репозиторий Cotton видишь?";
        JSONArray recent=new JSONArray()
            .put(new JSONObject().put("role","user").put("body",first))
            .put(new JSONObject().put("role","agent").put("body","Найден Cotton"));
        assertEquals(first,DirectAnswers.repositoryQuery(first,new JSONArray()));
        assertEquals(first,DirectAnswers.repositoryQuery("Покажи их",recent));
        assertTrue(DirectAnswers.isRepositoryLookup(first));
        assertFalse(DirectAnswers.isRepositoryLookup("Покажи все репозитории"));
    }

    @Test public void neverOverridesUnrelatedOrWriteRequests() throws Exception {
        JSONArray unrelated=new JSONArray()
            .put(new JSONObject().put("role","user").put("body","сколько репозиториев"))
            .put(new JSONObject().put("role","user").put("body","А какие есть варианты дизайна?"))
            .put(new JSONObject().put("role","agent").put("body","два варианта"));
        assertNull(DirectAnswers.repositoryQuery("перечисли все",unrelated));
        assertNull(DirectAnswers.repositoryQuery("перечисли репозитории и создай ветку",unrelated));
        assertNull(DirectAnswers.repositoryQuery("перечисли файлы",unrelated));
    }
}

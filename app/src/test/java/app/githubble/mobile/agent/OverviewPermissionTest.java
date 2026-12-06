package app.githubble.mobile.agent;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class OverviewPermissionTest {
    @Test public void selectedSourceIsOnWithoutGlobalSwitch() {
        assertTrue(AgentReadAccess.github(true,true,"owner/one","Расскажи о проекте"));
        assertTrue(AgentReadAccess.github(true,true,"","Прочитай README в owner/one"));
        assertTrue(AgentReadAccess.github(true,true,"","Сколько репо на аккаунте?"));
        assertTrue(AgentReadAccess.workspace(true,"bound-workspace"));
        assertFalse(AgentReadAccess.github(true,true,"","Что такое GitHub?"));
        assertFalse(AgentReadAccess.github(true,true,"","Привет!"));
        assertFalse(AgentReadAccess.github(false,true,"owner/one","Открой проект"));
        assertFalse(AgentReadAccess.github(true,false,"owner/one","Открой проект"));
        assertFalse(AgentReadAccess.workspace(true,""));
        assertFalse(AgentReadAccess.workspace(false,"bound-workspace"));
    }
    @Test public void pausingOneProjectDoesNotAffectOthers() throws Exception {
        UnifiedAgentStore s=new UnifiedAgentStore(new UnifiedAgentTestSupport.Memory());
        ProjectRegistry p=new ProjectRegistry(s);
        String one=p.create("a","one","owner/private","main").getString("projectId");
        String two=p.create("a","two","","main").getString("projectId");
        assertTrue(p.get("a",one).getBoolean("modelAccess"));
        p.modelAccess("a",one,false);
        assertFalse(p.get("a",one).getBoolean("modelAccess"));
        assertTrue(p.get("a",two).getBoolean("modelAccess"));
        p.modelAccess("a",one,true);
        assertTrue(p.get("a",one).getBoolean("modelAccess"));
    }
    @Test public void explicitOldDenialSurvivesAttachmentAndMigration() throws Exception {
        UnifiedAgentStore s=new UnifiedAgentStore(new UnifiedAgentTestSupport.Memory());
        ProjectRegistry p=new ProjectRegistry(s);
        String id=p.create("a","one","owner/private","main").getString("projectId");
        JSONObject legacy=s.read("a");
        legacy.getJSONObject("projects").getJSONObject(id).put("modelAccess",false).put("modelAccessVersion",2);
        s.save("a",legacy);
        assertFalse(p.get("a",id).getBoolean("modelAccess"));
        p.attachWorkspace("a",id,"other");
        assertFalse(p.list("a").getJSONObject(0).getBoolean("modelAccess"));
        p.modelAccess("a",id,true);
        assertTrue(p.get("a",id).getBoolean("modelAccess"));
    }
}

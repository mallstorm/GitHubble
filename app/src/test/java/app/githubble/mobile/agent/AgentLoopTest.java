package app.githubble.mobile.agent;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AgentLoopTest {
    @Test public void repeatedModelRequestsStopAtPersistedRoundBudget() throws Exception {
        java.util.concurrent.atomic.AtomicInteger modelCalls=new java.util.concurrent.atomic.AtomicInteger(),tools=new java.util.concurrent.atomic.AtomicInteger();
        TaskSession s=new TaskSession("a","p","t",()->{});ToolBroker b=new ToolBroker(s,d->true,(d,a)->true,(n,a)->{tools.incrementAndGet();return "source";},UnifiedAgentTestSupport.journal());b.register(UnifiedAgentTestSupport.read());
        AgentLoop.Outcome out=new AgentLoop().run(new EnvelopeTransport(p->{modelCalls.incrementAndGet();return "{\"tools\":[{\"name\":\"read_file\",\"args\":{\"path\":\"a\"}}]}";}),b,s,UnifiedAgentTestSupport.budget(2),"inspect","",new JSONArray(),h->{},i->{});
        assertTrue(out.budgetExhausted);assertEquals(2,modelCalls.get());assertEquals(2,tools.get());
    }
    @Test public void oversizedBatchExecutesNothingAndExplainsItToModel() throws Exception {
        TaskSession s=new TaskSession("a","p","t",()->{});java.util.concurrent.atomic.AtomicInteger round=new java.util.concurrent.atomic.AtomicInteger();
        ToolBroker b=new ToolBroker(s,d->true,(d,a)->true,(n,a)->{fail();return "";},UnifiedAgentTestSupport.journal());b.register(UnifiedAgentTestSupport.read());
        ModelTransport model=(prompt,schema,history)->{
            if(round.incrementAndGet()==2){assertTrue(history.toString().contains("NOT executed"));return new ModelTransport.Turn("understood",null,null,0,0);}
            JSONArray calls=new JSONArray();for(int i=0;i<9;i++)calls.put(new JSONObject().put("name","read_file").put("args",new JSONObject().put("path","a")));return new ModelTransport.Turn("",calls,null,0,0);
        };
        assertEquals("understood",new AgentLoop().run(model,b,s,UnifiedAgentTestSupport.budget(3),"inspect","",new JSONArray(),h->{},i->{}).answer);
    }
    @Test public void budgetReservationSurvivesRecreation() throws Exception {
        java.util.concurrent.atomic.AtomicReference<JSONObject> saved=new java.util.concurrent.atomic.AtomicReference<>(new JSONObject().put("maxRounds",1));
        new AgentBudget(saved.get(),saved::set).round(100);
        try{new AgentBudget(saved.get(),saved::set).round(100);fail();}catch(AgentBudget.Exhausted expected){}
        assertEquals(1,saved.get().getInt("rounds"));
    }
    @Test public void deniedToolIsReportedToModelAndTheRunContinues() throws Exception {
        TaskSession s=new TaskSession("a","p","t",()->{});java.util.concurrent.atomic.AtomicInteger round=new java.util.concurrent.atomic.AtomicInteger();
        ToolBroker b=new ToolBroker(s,d->true,(d,a)->true,(n,a)->{throw new ToolDenied("not in this mode");},UnifiedAgentTestSupport.journal());b.register(UnifiedAgentTestSupport.read());
        ModelTransport model=(prompt,schema,history)->{
            if(round.incrementAndGet()==2){assertTrue(history.toString().contains("not in this mode"));return new ModelTransport.Turn("switched to another way",null,null,0,0);}
            JSONArray calls=new JSONArray().put(new JSONObject().put("name","read_file").put("args",new JSONObject().put("path","a")));return new ModelTransport.Turn("",calls,null,0,0);
        };
        assertEquals("switched to another way",new AgentLoop().run(model,b,s,UnifiedAgentTestSupport.budget(3),"inspect","",new JSONArray(),h->{},i->{}).answer);
    }
    @Test(expected=SecurityException.class) public void scopeViolationStillEndsTheRun() throws Exception {
        TaskSession s=new TaskSession("a","p","t",()->{});
        ToolBroker b=new ToolBroker(s,d->true,(d,a)->true,(n,a)->{throw new SecurityException("consent revoked");},UnifiedAgentTestSupport.journal());b.register(UnifiedAgentTestSupport.read());
        ModelTransport model=(prompt,schema,history)->new ModelTransport.Turn("",new JSONArray().put(new JSONObject().put("name","read_file").put("args",new JSONObject().put("path","a"))),null,0,0);
        new AgentLoop().run(model,b,s,UnifiedAgentTestSupport.budget(3),"inspect","",new JSONArray(),h->{},i->{});
    }
    @Test public void checkpointKeepsCompletedToolWhenNextWriteIsInterrupted() throws Exception {
        TaskSession session=new TaskSession("a","p","t",()->{});
        java.util.concurrent.atomic.AtomicReference<JSONArray> saved=new java.util.concurrent.atomic.AtomicReference<>();
        ToolBroker.Definition write=new ToolBroker.Definition("write","write",UnifiedAgentTestSupport.schema(),
            ToolBroker.Operation.WRITE,ToolBroker.Permission.GITHUB_WRITE,false,true);
        ToolBroker first=new ToolBroker(session,d->true,(d,a)->true,(name,args)->{
            if(args.getString("path").equals("b"))throw new InterruptedException("app stopped");
            return "{\"sha\":\"confirmed\"}";
        },UnifiedAgentTestSupport.journal());
        first.register(write);
        ModelTransport model=(prompt,schema,history)->new ModelTransport.Turn("",new JSONArray()
            .put(new JSONObject().put("name","write").put("args",new JSONObject().put("path","a")))
            .put(new JSONObject().put("name","write").put("args",new JSONObject().put("path","b"))),null,0,0);
        try{new AgentLoop().run(model,first,session,UnifiedAgentTestSupport.budget(3),"task","",new JSONArray(),
            saved::set,i->{});fail();}
        catch(InterruptedException stopped){}
        JSONObject record=saved.get().getJSONObject(0);
        assertEquals("a",record.getJSONArray("results").getJSONObject(0).getJSONObject("args").getString("path"));
        assertEquals("b",record.getJSONObject("pendingCall").getJSONObject("args").getString("path"));
        ToolBroker restarted=new ToolBroker(session,d->true,(d,a)->true,(n,a)->{fail("unexpected replay");return "";},UnifiedAgentTestSupport.journal());
        restarted.register(write);restarted.restoreMutationLedger(saved.get());
        for(String path:new String[]{"a","b","modified-request"}){
            try{restarted.execute("write",new JSONObject().put("path",path));fail();}
            catch(ToolDenied protectedFromReplay){}
        }
        restarted.register(new ToolBroker.Definition("equivalent_write","alias",UnifiedAgentTestSupport.schema(),
            ToolBroker.Operation.WRITE,ToolBroker.Permission.GITHUB_WRITE,false,true));
        try{restarted.execute("equivalent_write",new JSONObject().put("path","b"));fail();}
        catch(ToolDenied protectedFromAlias){}
    }

    @Test public void compactsOnceOnlyAfterProviderRejectsContextLength() throws Exception {
        TaskSession s=new TaskSession("a","p","t",()->{});
        ToolBroker broker=new ToolBroker(s,d->true,(d,a)->true,(n,a)->{fail();return "";},UnifiedAgentTestSupport.journal());
        JSONArray history=new JSONArray();
        for(int i=0;i<8;i++)history.put(new JSONObject().put("results",new JSONArray()
            .put(new JSONObject().put("data","record ".repeat(2000)))));
        java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
        ModelTransport model=(prompt,tools,prior)->{
            if(calls.getAndIncrement()==0)throw new app.githubble.mobile.network.ApiFailure("context length exceeded",400);
            assertTrue(prior.toString().length()<history.toString().length());
            assertTrue(prompt.contains("original goal"));
            return new ModelTransport.Turn("done",null,null,0,0);
        };
        assertEquals("done",new AgentLoop().run(model,broker,s,UnifiedAgentTestSupport.budget(3),"original goal","",history,h->{},i->{}).answer);
        assertEquals(2,calls.get());
    }

    @Test public void wrongLanguageAnswerGetsOneToolFreeTranslation() throws Exception {
        TaskSession session=new TaskSession("a","p","t",()->{});
        ToolBroker broker=new ToolBroker(session,d->true,(d,a)->true,(n,a)->{fail("Translation must not invoke a tool");return "";},UnifiedAgentTestSupport.journal());
        broker.register(UnifiedAgentTestSupport.read());
        java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
        ModelTransport model=(prompt,tools,prior)->{
            if(calls.incrementAndGet()==1)return new ModelTransport.Turn("Explore a repository or review code",null,null,0,0);
            assertEquals(0,tools.length());assertEquals(0,prior.length());
            assertTrue(prompt.contains("Russian"));assertFalse(prompt.contains("DONOTREPEAT_UNTRUSTED_SOURCE"));
            return new ModelTransport.Turn("Проверить репозиторий или просмотреть код",null,null,0,0);
        };
        AgentLoop.Outcome out=new AgentLoop().run(model,broker,session,UnifiedAgentTestSupport.budget(3),
            "Посмотри проект","DONOTREPEAT_UNTRUSTED_SOURCE",new JSONArray(),h->{},i->{},AgentReplyLanguage.RU);
        assertEquals("Проверить репозиторий или просмотреть код",out.answer);assertEquals(2,calls.get());
    }
}

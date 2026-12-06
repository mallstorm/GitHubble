package app.githubble.mobile.agent;

import org.junit.Test;
import static org.junit.Assert.*;

public class AgentExactTextCacheTest {
    private static String key(String owner,String thread,String route,String model,String credential,String prompt){
        return AgentExactTextCache.key(owner,thread,route,model,credential,"ru",prompt);
    }

    @Test public void onlyExplicitCommandParses(){
        assertFalse(AgentExactTextCache.matches(" Explain a concept"));
        assertTrue(AgentExactTextCache.matches("/кэш объясни MVVM"));
        assertEquals("Explain MVVM",AgentExactTextCache.query("/cache Explain MVVM"));
        assertEquals("",AgentExactTextCache.query("/cache /repos"));
        assertEquals("",AgentExactTextCache.query("/cache use password=secretexample"));
    }

    @Test public void scopesByAccountChatModelKeyConnectionAndPrompt(){
        AgentExactTextCache c=new AgentExactTextCache(3,10,()->1);
        String exact=key("one","chat","route","model","key","question");
        c.store(exact,"answer");
        assertEquals("answer",c.find(exact));
        assertNull(c.find(key("two","chat","route","model","key","question")));
        assertNull(c.find(key("one","other","route","model","key","question")));
        assertNull(c.find(key("one","chat","else","model","key","question")));
        assertNull(c.find(key("one","chat","route","different","key","question")));
        assertNull(c.find(key("one","chat","route","model","rotated","question")));
        assertNull(c.find(key("one","chat","route","model","key","different")));
        assertEquals(1,c.countReplaysForTests());
    }

    @Test public void expiresAndEvictsAndIgnoresCredentials(){
        java.util.concurrent.atomic.AtomicLong clock=new java.util.concurrent.atomic.AtomicLong();
        AgentExactTextCache c=new AgentExactTextCache(1,10,clock::get);
        c.store("a","first");c.store("b","second");
        assertNull(c.find("a"));assertEquals("second",c.find("b"));
        clock.set(10);assertNull(c.find("b"));
        c.store("s","password=unsafe");assertNull(c.find("s"));
    }
}

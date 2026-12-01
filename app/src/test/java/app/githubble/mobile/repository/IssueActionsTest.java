package app.githubble.mobile.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;
import org.junit.Test;

public class IssueActionsTest {
    @Test public void loginsAreSplitCleanedAndDeduplicated() {
        List<String> out = IssueActions.logins("@octocat, hubot  octocat\nmona-lisa");
        assertEquals(3, out.size());
        assertEquals("octocat", out.get(0));
        assertEquals("mona-lisa", out.get(2));
    }

    @Test public void emptyOrInvalidLoginsAreRejected() {
        for (String bad : new String[]{"", " , ", "-bad", "a/b", "x".repeat(40)}) {
            try { IssueActions.logins(bad); fail("accepted: " + bad); }
            catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().length() > 0); }
        }
    }

    @Test public void lockReasonsMatchGitHubValues() {
        assertEquals("", IssueActions.LOCK_REASONS[0]);
        assertEquals("too heated", IssueActions.LOCK_REASONS[2]);
        assertEquals("SQUASH", IssueActions.MERGE_METHODS[0]);
    }
}

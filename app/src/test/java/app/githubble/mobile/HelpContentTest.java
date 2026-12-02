package app.githubble.mobile;

import static org.junit.Assert.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class HelpContentTest {
    @Test public void everyChapterAndTopicIsFilledAndUnique() {
        Set<String> ids = new HashSet<>();
        assertTrue(HelpContent.chapters().size() >= 8);
        for (HelpContent.Chapter c : HelpContent.chapters()) {
            assertTrue(c.id, ids.add(c.id));
            assertFalse(c.title.isEmpty());
            assertFalse(c.topics.isEmpty());
            for (HelpContent.Topic t : c.topics) {
                assertTrue(t.id, ids.add(c.id + "/" + t.id));
                assertFalse(t.title.isEmpty());
                assertFalse(t.summary.isEmpty());
                assertTrue(t.id, t.lines.size() >= 2);
            }
        }
    }

    @Test public void searchFindsTextInsideTopics() {
        boolean found = false;
        for (HelpContent.Chapter c : HelpContent.chapters())
            for (HelpContent.Topic t : c.topics) if (t.matches("ТОКЕН")) found = true;
        assertTrue(found);
    }
}

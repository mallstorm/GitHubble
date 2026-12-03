package app.githubble.mobile.build;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NotificationRulesTest {
    @Test public void nightRangeWrapsPastMidnight() {
        assertTrue(NotificationRules.inRange(23 * 60 + 30, 23 * 60, 7 * 60));
        assertTrue(NotificationRules.inRange(2 * 60, 23 * 60, 7 * 60));
        assertFalse(NotificationRules.inRange(12 * 60, 23 * 60, 7 * 60));
        assertFalse(NotificationRules.inRange(7 * 60, 23 * 60, 7 * 60));
    }

    @Test public void dayRangeAndEmptyRange() {
        assertTrue(NotificationRules.inRange(13 * 60, 12 * 60, 14 * 60));
        assertFalse(NotificationRules.inRange(15 * 60, 12 * 60, 14 * 60));
        assertFalse(NotificationRules.inRange(5, 600, 600));
    }

    @Test public void formatsTime() {
        assertEquals("07:05", NotificationRules.time(7 * 60 + 5));
    }
}

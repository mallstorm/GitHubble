package app.githubble.mobile.navigation;

import static org.junit.Assert.*;
import java.util.Arrays;
import org.junit.Test;
import app.githubble.mobile.navigation.GitHubDestination.Kind;

public class GitHubDestinationTest {
    @Test public void resolvesRepositoryCommitAndPullRoutes() {
        assertEquals("mallstorm/GitHubble", parse("/mallstorm/GitHubble/").repository);
        assertEquals(Kind.REPOSITORY, parse("/mallstorm/GitHubble").kind);
        GitHubDestination commit=parse("/org/repo/commit/0123456789abcdef#diff");
        assertEquals(Kind.COMMIT,commit.kind);
        assertEquals("0123456789abcdef",commit.sha);
        GitHubDestination pr=parse("/org/repo/pull/15?notification_referrer_id=2#issuecomment-123");
        assertEquals(Kind.PULL,pr.kind);
        assertEquals(15,pr.id);
        assertEquals("issuecomment-123",pr.fragment);
        assertEquals(Arrays.asList("commits","abc1234"),parse("/org/repo/pull/1/commits/abc1234").tail);
        assertEquals("files",parse("/org/repo/pull/1/files").tail.get(0));
        assertEquals(Kind.ISSUE,parse("/org/repo/issues/99").kind);
    }

    @Test public void preservesRunJobAndBlobContext() {
        GitHubDestination job=parse("/org/repo/actions/runs/4294967296/job/1234567890099");
        assertEquals(Kind.RUN,job.kind);
        assertEquals(4294967296L,job.id);
        assertEquals(1234567890099L,job.job);
        assertEquals(0,parse("/org/repo/actions/runs/12").job);
        GitHubDestination blob=parse("/org/repo/blob/feature/foo/my%20file.md#L12-L20");
        assertEquals(Kind.BLOB,blob.kind);
        assertEquals(Arrays.asList("feature","foo","my file.md"),blob.tail);
        assertEquals(12,blob.firstLine());
        assertEquals(Kind.TREE,parse("/org/repo/tree/ref").kind);
        assertEquals(0,parse("/org/repo/blob/main/a#L99999999999").firstLine());
    }

    @Test public void leavesExternalAmbiguousAndUnsafeUrlsUntouched() {
        for(String url:Arrays.asList(
                "https://example.org/org/repo/commit/abc1234", "https://github.com.example.org/org/repo",
                "https://account@github.com/org/repo", "http://github.com/org/repo",
                "https://github.com:8443/org/repo", "https://github.com/settings/apps",
                "https://github.com/org/repo/commit/nope", "https://github.com/org/repo/pull/0",
                "https://github.com/org/repo/pull/4294967296", "https://github.com/org/repo/pull/1/ship",
                "https://github.com/org/repo//pull/1", "https://github.com/org/repo/blob/main/%2e%2e/a",
                "https://github.com/org/repo/blob/main/a%2fb", "https://github.com/org/repo/blob/main/a%5cb",
                "https://github.com/org/repo/actions/runs/9999999999999999999", "mailto:dev@example.org")) {
            assertNull(url,GitHubDestination.parse(url));
        }
    }

    private GitHubDestination parse(String path) {
        GitHubDestination dest=GitHubDestination.parse("https://github.com"+path);
        assertNotNull(path,dest);
        return dest;
    }
}

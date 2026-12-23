package com.gxdevs.mindmint.Utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.Set;

public class SiteMatcherTest {
    private static final Set<String> NONE = Collections.emptySet();

    private static boolean domain(String bar, String entry) {
        return SiteMatcher.isBlocked(bar, Collections.singleton(entry), NONE, false);
    }

    private static boolean url(String bar, String entry, boolean barHidesPath) {
        return SiteMatcher.isBlocked(bar, NONE, Collections.singleton(entry), barHidesPath);
    }

    @Test
    public void domainCoversSubdomainsAndPages() {
        assertTrue(domain("instagram.com", "instagram.com"));
        assertTrue(domain("https://www.instagram.com/reels/", "instagram.com"));
        assertTrue(domain("m.instagram.com/x", "www.instagram.com"));
        assertTrue(domain("\u200EInstagram.com\u200E", "instagram.com"));
    }

    @Test
    public void domainDoesNotCoverLookalikesOrSearches() {
        assertFalse(domain("notinstagram.com", "instagram.com"));
        assertFalse(domain("example.com/?q=instagram.com", "instagram.com"));
        assertFalse(domain("how to leave instagram.com", "instagram.com"));
    }

    @Test
    public void wordMatchesAnywhere() {
        assertTrue(domain("news.site/casino-tips", "casino"));
        assertFalse(domain("news.site/weather", "casino"));
    }

    @Test
    public void urlCoversOnlyItsPath() {
        assertTrue(url("youtube.com/shorts/abc", "https://www.youtube.com/shorts/", false));
        assertFalse(url("youtube.com/watch?v=1", "youtube.com/shorts", false));
        assertFalse(url("youtube.com", "youtube.com/shorts", false));
    }

    @Test
    public void hostOnlyBarBlocksTheWholeHost() {
        assertTrue(url("youtube.com", "youtube.com/shorts", true));
        assertFalse(url("youtube.com/watch?v=1", "youtube.com/shorts", true));
    }

    @Test
    public void hostOfRejectsPlainText() {
        assertEquals("example.com", SiteMatcher.hostOf("https://www.example.com:8080/a"));
        assertNull(SiteMatcher.hostOf("Search or type web address"));
        assertNull(SiteMatcher.hostOf(""));
        assertNull(SiteMatcher.hostOf(null));
    }

    @Test
    public void appWebsiteCoversItsSubdomainsOnly() {
        assertTrue(SiteMatcher.isWebsiteOfApp("old.reddit.com/r/all", "com.reddit.frontpage"));
        assertTrue(SiteMatcher.isWebsiteOfApp("https://x.com/home", "com.twitter.android"));
        assertTrue(SiteMatcher.isWebsiteOfApp("m.youtube.com", "com.google.android.youtube"));
        assertFalse(SiteMatcher.isWebsiteOfApp("music.youtube.com", "com.google.android.youtube"));
        assertFalse(SiteMatcher.isWebsiteOfApp("netflix.com", "com.twitter.android"));
        assertFalse(SiteMatcher.isWebsiteOfApp("reddit.com", "com.instagram.android"));
        assertFalse(SiteMatcher.isWebsiteOfApp("reddit", "com.reddit.frontpage"));
    }
}

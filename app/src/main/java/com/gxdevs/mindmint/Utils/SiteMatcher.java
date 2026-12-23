package com.gxdevs.mindmint.Utils;

import androidx.annotation.Nullable;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.Locale;
import java.util.Set;

/** Compares the text in a browser's address bar with the user's blocked sites. */
public final class SiteMatcher {

    private SiteMatcher() {
    }

    /**
     * @param domains entries like "instagram.com", or a bare word that may appear anywhere in the address
     * @param urls    entries like "youtube.com/shorts"
     * @param barHidesPath true for browsers that show only the host. Such an address can't be told
     *                     apart from the blocked page, so the whole host counts as blocked.
     */
    public static boolean isBlocked(String barText, Set<String> domains, Set<String> urls, boolean barHidesPath) {
        URL address = parse(barText);
        String text = clean(barText);

        for (String entry : domains) {
            String domain = clean(entry);
            if (domain.isEmpty()) continue;
            if (!domain.contains(".")) {
                if (text.contains(domain)) return true;
            } else if (address != null && isSameOrSubdomain(host(address), withoutWww(domain))) {
                return true;
            }
        }
        if (address == null) return false;

        boolean pathUnknown = barHidesPath && path(address).isEmpty();
        for (String entry : urls) {
            URL blocked = parse(entry);
            if (blocked == null || !isSameOrSubdomain(host(address), host(blocked))) continue;
            if (pathUnknown || path(address).startsWith(path(blocked))) return true;
        }
        return false;
    }

    /**
     * @param packageName one of the apps in the blocker's list
     * @return true when the address belongs to that app's website
     */
    public static boolean isWebsiteOfApp(String barText, String packageName) {
        String host = hostOf(barText);
        if (host == null) return false;
        if (host.equals("music.youtube.com") || host.equals("studio.youtube.com")) return false; // Separate apps
        for (String domain : websitesOf(packageName)) {
            if (isSameOrSubdomain(host, domain)) return true;
        }
        return false;
    }

    private static String[] websitesOf(String packageName) {
        switch (packageName) {
            case "com.google.android.youtube": return new String[]{"youtube.com", "youtu.be"};
            case "com.instagram.android": return new String[]{"instagram.com"};
            case "com.snapchat.android": return new String[]{"snapchat.com"};
            case "com.facebook.katana": return new String[]{"facebook.com", "fb.com", "fb.watch"};
            case "com.linkedin.android": return new String[]{"linkedin.com"};
            case "com.reddit.frontpage": return new String[]{"reddit.com", "redd.it"};
            case "com.ss.android.ugc.trill": return new String[]{"tiktok.com"};
            case "com.twitter.android": return new String[]{"twitter.com", "x.com"};
            default: return new String[0];
        }
    }

    /** Host without "www.", or null when the text isn't an address. */
    @Nullable
    public static String hostOf(String text) {
        URL url = parse(text);
        return url == null ? null : host(url);
    }

    @Nullable
    private static URL parse(String text) {
        String s = clean(text);
        if (s.isEmpty() || s.contains(" ")) return null;
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://" + s;
        try {
            URL url = new URL(s);
            return url.getHost().contains(".") ? url : null;
        } catch (MalformedURLException e) {
            return null;
        }
    }

    /** Some browsers put invisible direction marks around the address. */
    private static String clean(String text) {
        return text == null ? "" : text.replaceAll("[\\p{Cf}]", "").trim().toLowerCase(Locale.ROOT);
    }

    private static String host(URL url) {
        String host = withoutWww(url.getHost());
        return host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
    }

    private static String withoutWww(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    /** Path and query without a trailing slash, empty for a site's front page. */
    private static String path(URL url) {
        String path = url.getFile();
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    private static boolean isSameOrSubdomain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }
}

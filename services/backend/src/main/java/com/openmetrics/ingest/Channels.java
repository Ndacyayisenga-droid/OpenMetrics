package com.openmetrics.ingest;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Classifies how a visitor arrived (docs/ARCHITECTURE.md, section 8.2, column {@code channel}), from the UTM
 * parameters of the page URL and the referrer. A basic classification for Phase 1; the acquisition reports of Phase 2
 * (feature A6) build on it. The first rule that applies wins:
 *
 * <ol>
 *   <li>{@code paid}: {@code utm_medium} names paid traffic ({@code cpc}, {@code ppc}, {@code paid…}, {@code cpm},
 *       {@code display}, {@code banner}).</li>
 *   <li>{@code email}: {@code utm_medium} or {@code utm_source} is an email medium, or the referrer is a webmail or
 *       mail app.</li>
 *   <li>{@code social}: {@code utm_medium} names social media, or the referrer (or {@code utm_source}) is a known
 *       social network.</li>
 *   <li>{@code organic_search}: {@code utm_medium} is {@code organic}, or the referrer is a known search engine.</li>
 *   <li>{@code referral}: any other external referrer, or any other {@code utm_source}.</li>
 *   <li>{@code direct}: no referrer, or a referrer on one of the site's own hostnames (internal navigation).</li>
 * </ol>
 */
final class Channels {

    static final String PAID = "paid";

    static final String EMAIL = "email";

    static final String SOCIAL = "social";

    static final String ORGANIC_SEARCH = "organic_search";

    static final String REFERRAL = "referral";

    static final String DIRECT = "direct";

    private static final Pattern PAID_MEDIUM = Pattern.compile("^(cpc|ppc|cpm|cpv|cpa|display|banner|paid.*)$");

    private static final Set<String> EMAIL_MEDIA = Set.of("email", "e-mail", "e_mail", "mail", "newsletter");

    private static final Set<String> SOCIAL_MEDIA = Set.of("social", "social-network", "social_network",
            "social-media", "social_media", "sm");

    /** Search engines, as registrable domains; {@code google.<country>} is matched separately. */
    private static final Set<String> SEARCH_ENGINES = Set.of("bing.com", "duckduckgo.com", "yahoo.com",
            "yandex.ru", "yandex.com", "baidu.com", "ecosia.org", "qwant.com", "startpage.com", "search.brave.com",
            "kagi.com", "naver.com", "seznam.cz", "ask.com", "yahoo.co.jp", "sogou.com", "so.com", "perplexity.ai",
            "com.google.android.googlequicksearchbox");

    private static final Pattern GOOGLE = Pattern.compile("^(www\\.)?google\\.(com?\\.)?[a-z]{2,3}$");

    private static final Set<String> SOCIAL_NETWORKS = Set.of("facebook.com", "fb.com", "instagram.com", "t.co",
            "twitter.com", "x.com", "linkedin.com", "lnkd.in", "reddit.com", "youtube.com", "youtu.be", "pinterest.com",
            "tiktok.com", "mastodon.social", "bsky.app", "threads.net", "threads.com", "snapchat.com", "tumblr.com",
            "vk.com", "weibo.com", "xing.com", "discord.com", "telegram.org", "t.me", "whatsapp.com",
            "com.facebook.katana", "com.instagram.android", "com.twitter.android", "com.linkedin.android",
            "com.reddit.frontpage", "com.zhiliaoapp.musically", "org.telegram.messenger");

    private static final Set<String> SOCIAL_SOURCES = Set.of("facebook", "fb", "instagram", "ig", "twitter", "x",
            "linkedin", "reddit", "youtube", "pinterest", "tiktok", "mastodon", "bluesky", "threads", "snapchat");

    private static final Set<String> EMAIL_HOSTS = Set.of("mail.google.com", "outlook.live.com",
            "outlook.office.com", "outlook.office365.com", "mail.yahoo.com", "mail.proton.me", "app.fastmail.com",
            "mail.aol.com", "com.google.android.gm", "com.microsoft.office.outlook");

    private Channels() {
    }

    /**
     * Classifies an event.
     *
     * @param utm the page URL's campaign parameters
     * @param referrerHost the referring host, empty without referrer
     * @param siteHostnames the site's own hostnames, whose referrers are internal navigation
     * @return the channel, one of the constants of this class
     */
    static String classify(final PageUrls.Utm utm, final String referrerHost, final Set<String> siteHostnames) {
        Objects.requireNonNull(utm, "utm must not be null");
        Objects.requireNonNull(referrerHost, "referrerHost must not be null");
        Objects.requireNonNull(siteHostnames, "siteHostnames must not be null");
        final String medium = utm.medium().toLowerCase(Locale.ROOT);
        final String source = utm.source().toLowerCase(Locale.ROOT);
        final String referrer = siteHostnames.contains(referrerHost) ? "" : referrerHost;
        if (PAID_MEDIUM.matcher(medium).matches()) {
            return PAID;
        }
        if (EMAIL_MEDIA.contains(medium) || EMAIL_MEDIA.contains(source) || EMAIL_HOSTS.contains(referrer)) {
            return EMAIL;
        }
        if (SOCIAL_MEDIA.contains(medium) || SOCIAL_SOURCES.contains(source) || inDomains(referrer, SOCIAL_NETWORKS)
                || inDomains(source, SOCIAL_NETWORKS)) {
            return SOCIAL;
        }
        if ("organic".equals(medium) || inDomains(referrer, SEARCH_ENGINES) || GOOGLE.matcher(referrer).matches()) {
            return ORGANIC_SEARCH;
        }
        if (!referrer.isEmpty() || !source.isEmpty()) {
            return REFERRAL;
        }
        return DIRECT;
    }

    /** Whether the host is one of the domains or a subdomain of one ({@code m.facebook.com}). */
    private static boolean inDomains(final String host, final Set<String> domains) {
        if (host.isEmpty()) {
            return false;
        }
        for (String candidate = host; ; ) {
            if (domains.contains(candidate)) {
                return true;
            }
            final int dot = candidate.indexOf('.');
            if (dot < 0) {
                return false;
            }
            candidate = candidate.substring(dot + 1);
        }
    }
}

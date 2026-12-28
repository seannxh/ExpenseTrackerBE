package com.springboot.api.expensetracker.community;

import com.springboot.api.expensetracker.exception.ApiException;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;

/** Video links people can attach to a deal. Only these sites, so the app can show them as safe embeds. */
public final class VideoLinks {

    static final Set<String> HOSTS = Set.of(
            "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be",
            "tiktok.com", "www.tiktok.com", "m.tiktok.com", "vm.tiktok.com",
            "instagram.com", "www.instagram.com");

    private VideoLinks() {
    }

    /** Returns the link as given if it is an https link to YouTube, TikTok or Instagram; otherwise 400. */
    public static String validate(String raw) {
        try {
            URI uri = new URI(raw.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") || !HOSTS.contains(host) || uri.getUserInfo() != null || uri.getPort() != -1) {
                throw ApiException.badRequest("Video links can be from YouTube, TikTok or Instagram.");
            }
            return uri.toString();
        } catch (URISyntaxException e) {
            throw ApiException.badRequest("Video link isn't a valid web address.");
        }
    }
}

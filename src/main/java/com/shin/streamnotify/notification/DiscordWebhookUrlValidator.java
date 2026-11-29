package com.shin.streamnotify.notification;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Discord Webhook URLとして許可できる形式かを検証する。
 * サーバーが利用者の入力したURLへリクエストを送るため、
 * 宛先をDiscordの公式ドメインに限定してSSRFを防ぐ。
 */
public final class DiscordWebhookUrlValidator {

    private static final Set<String> ALLOWED_HOSTS = Set.of("discord.com", "discordapp.com");
    private static final Pattern PATH_PATTERN =
            Pattern.compile("^/api(/v\\d+)?/webhooks/\\d{1,25}/[A-Za-z0-9_-]{1,200}$");

    private DiscordWebhookUrlValidator() {
    }

    public static boolean isValid(String url) {
        if (url == null || url.length() > 300) {
            return false;
        }
        try {
            URI uri = new URI(url);
            return "https".equals(uri.getScheme())
                    && uri.getUserInfo() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && uri.getHost() != null
                    && ALLOWED_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))
                    && uri.getRawQuery() == null
                    && uri.getRawFragment() == null
                    && uri.getRawPath() != null
                    && PATH_PATTERN.matcher(uri.getRawPath()).matches();
        } catch (URISyntaxException e) {
            return false;
        }
    }
}

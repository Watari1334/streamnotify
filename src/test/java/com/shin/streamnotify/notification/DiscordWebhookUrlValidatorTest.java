package com.shin.streamnotify.notification;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class DiscordWebhookUrlValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "https://discord.com/api/webhooks/123456789012345678/abcDEF_ghi-123",
            "https://discordapp.com/api/webhooks/123456789012345678/abcDEF_ghi-123",
            "https://discord.com/api/v10/webhooks/123456789012345678/abcDEF_ghi-123",
            "https://DISCORD.COM/api/webhooks/123456789012345678/abcDEF_ghi-123",
            "https://discord.com:443/api/webhooks/123456789012345678/abcDEF_ghi-123"
    })
    void Discord公式のWebhookURLは許可される(String url) {
        assertThat(DiscordWebhookUrlValidator.isValid(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // httpsではない
            "http://discord.com/api/webhooks/1/abc",
            "ftp://discord.com/api/webhooks/1/abc",
            // Discord以外のホスト(SSRFで狙われやすい宛先を含む)
            "https://example.com/api/webhooks/1/abc",
            "https://127.0.0.1/api/webhooks/1/abc",
            "https://169.254.169.254/latest/meta-data/",
            // ホスト名の偽装
            "https://discord.com.evil.example/api/webhooks/1/abc",
            "https://discord.com@evil.example/api/webhooks/1/abc",
            "https://user@discord.com/api/webhooks/1/abc",
            // ポート、クエリ、フラグメントは許可しない
            "https://discord.com:8080/api/webhooks/1/abc",
            "https://discord.com/api/webhooks/1/abc?x=1",
            "https://discord.com/api/webhooks/1/abc#frag",
            // パスがWebhookの形式ではない
            "https://discord.com/",
            "https://discord.com/api/other/1/abc",
            "https://discord.com/api/webhooks/abc/def",
            // URLとして解析できない
            "not a url",
            "https://discord.com/api/webhooks/1/abc def"
    })
    void 許可されない形式のURLは拒否される(String url) {
        assertThat(DiscordWebhookUrlValidator.isValid(url)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void nullや空文字は拒否される(String url) {
        assertThat(DiscordWebhookUrlValidator.isValid(url)).isFalse();
    }

    @Test
    void 長すぎるURLは拒否される() {
        String url = "https://discord.com/api/webhooks/1/" + "a".repeat(300);

        assertThat(DiscordWebhookUrlValidator.isValid(url)).isFalse();
    }
}
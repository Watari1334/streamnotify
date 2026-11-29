package com.shin.streamnotify.notification;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Discord Webhookへ配信開始通知を送信するサービス。
 * TwitchとYouTubeで通知リンクの組み立て方が異なる
 * (Twitchはchannel_login、YouTubeはvideoIdを使う)ため、
 * プラットフォームごとに分岐している。
 *
 * 送信先のURLは利用者が入力した値のため、次の対策を入れている。
 * - 送信前にURLを検証し、Discordの公式ドメイン以外には送らない(SSRF対策)
 * - 接続・読み取りにタイムアウトを設定し、遅い宛先に処理を占有されないようにする
 * - リダイレクトを追わない(正規のURLから別の宛先へ誘導されるのを防ぐ)
 * - 送信失敗は握りつぶして次の宛先へ進む(1人の失敗で他の利用者の通知を止めない)
 */
@Slf4j
@Service
public class DiscordNotificationService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private final RestClient restClient;

    /**
     * タイムアウトとリダイレクト禁止を設定したRestClientを組み立てる。
     * 既定のままだとタイムアウトがなく、応答しない宛先で処理が止まり続けるため、明示的に設定する。
     */
    public DiscordNotificationService() {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    /**
     * 配信開始をDiscord Webhookへ通知する。
     * TwitchはチャンネルのトップページURL、YouTubeは配信動画そのもののURLを本文に含める。
     * URLの形式が不正な場合や、送信に失敗した場合は例外を投げず、ログだけ残して終了する。
     *
     * @param webhookUrl 通知先のDiscord Webhook URL
     * @param platform 配信プラットフォーム("twitch"または"youtube")
     * @param channelName チャンネルの表示名
     * @param channelLogin TwitchのURL用ログイン名(YouTubeの場合は未使用)
     * @param videoId 配信中の動画ID(Twitchの場合は未使用、nullを渡す)
     */
    public void sendStreamOnlineNotification(String webhookUrl, String platform, String channelName, String channelLogin, String videoId) {
        // 保存済みの値であっても、送信の直前にもう一度検証する(入口の検証をすり抜けた値への備え)
        if (!DiscordWebhookUrlValidator.isValid(webhookUrl)) {
            // URL自体が秘密情報のため、ログには出さない
            log.warn("Discord Webhook URLの形式が不正なため、通知を送信しません");
            return;
        }

        String streamUrl = "twitch".equals(platform)
                ? "https://www.twitch.tv/" + channelLogin
                : "https://www.youtube.com/watch?v=" + videoId;

        Map<String, Object> requestBody = Map.of(
                "content", "🔴 **" + channelName + "** が配信を開始しました!\n" + streamUrl,
                // 本文に@everyoneなどが含まれていても、メンションとして扱わない
                "allowed_mentions", Map.of("parse", List.of())
        );

        try {
            restClient.post()
                    // 検証したのと同じ文字列をURIとして解析して送る(検証と送信で解釈がずれないようにする)
                    .uri(URI.create(webhookUrl))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            // タイムアウト、4xx、5xxなど。例外クラス名だけ記録し、URLなどの秘密情報は出さない
            log.warn("Discord通知の送信に失敗しました: {}", e.getClass().getSimpleName());
        }
    }
}
package com.shin.streamnotify.twitch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * TwitchEventSubの購読管理と、チャンネル検索を扱うサービス。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TwitchEventSubService {

    private final RestClient restClient = RestClient.builder()
            .requestFactory(new JdkClientHttpRequestFactory())
            .build();
    private final TwitchAuthService twitchAuthService;

    @Value("${spring.security.oauth2.client.registration.twitch.client-id}")
    private String clientId;

    @Value("${twitch.eventsub.secret}")
    private String eventSubSecret;

    @Value("${twitch.eventsub.callback-url}")
    private String callbackUrl;

    /**
     * Twitch APIへのリクエストを実行し、401(認証エラー)が返ってきた場合のみ、
     * アクセストークンを強制的に再取得して、1回だけリトライする。
     * 有効期限管理は基本的にTwitchAuthServiceのキャッシュで防いでいるが、
     * 想定外のタイミングでの失効に対する保険として用意している。
     *
     * @param request アクセストークンを受け取り、実際のAPI呼び出しを行う処理
     * @param <T> レスポンスの型
     * @return API呼び出しの結果
     */
    private <T> T executeWithTokenRetry(Function<String, T> request) {
        String appAccessToken = twitchAuthService.getAppAccessToken();
        try {
            return request.apply(appAccessToken);
        } catch (HttpClientErrorException.Unauthorized e) {
            log.warn("Twitch APIから401を受け取ったため、アクセストークンを再取得してリトライします。");
            String freshToken = twitchAuthService.refreshAppAccessToken();
            return request.apply(freshToken);
        }
    }

    /**
     * 指定した配信者のstream.onlineイベント(配信開始)を購読する。
     * TwitchEventSubのWebhook方式で登録し、購読成功時にIDが発行される。
     *
     * @param broadcasterUserId 購読対象のTwitchチャンネルID
     * @return 発行された購読ID(後で解除する際に使用する)
     */
    public String subscribeToStreamOnline(String broadcasterUserId) {
        SubscriptionResponse response = executeWithTokenRetry(token -> {
            Map<String, Object> requestBody = Map.of(
                    "type", "stream.online",
                    "version", "1",
                    "condition", Map.of("broadcaster_user_id", broadcasterUserId),
                    "transport", Map.of(
                            "method", "webhook",
                            "callback", callbackUrl,
                            "secret", eventSubSecret
                    )
            );

            return restClient.post()
                    .uri("https://api.twitch.tv/helix/eventsub/subscriptions")
                    .header("Authorization", "Bearer " + token)
                    .header("Client-Id", clientId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .body(SubscriptionResponse.class);
        });

        log.info("EventSub購読登録結果: {}", response);

        return response.data().get(0).id();
    }

    private record SubscriptionResponse(List<SubscriptionData> data) {
    }

    private record SubscriptionData(String id) {
    }

    /**
     * 指定した購読IDのEventSub購読を解除する。
     *
     * @param subscriptionId 解除する購読ID
     */
    public void unsubscribe(String subscriptionId) {
        executeWithTokenRetry(token -> restClient.delete()
                .uri(uriBuilder -> uriBuilder
                        .scheme("https")
                        .host("api.twitch.tv")
                        .path("/helix/eventsub/subscriptions")
                        .queryParam("id", subscriptionId)
                        .build())
                .header("Authorization", "Bearer " + token)
                .header("Client-Id", clientId)
                .retrieve()
                .toBodilessEntity());
    }

    /**
     * Twitchのチャンネルをキーワードで検索する。
     * 結果はRedisに5分間キャッシュされる(twitchchannelSearch)。
     *
     * @param query 検索キーワード
     * @return 検索結果一覧
     */
    @Cacheable(value = "twitchchannelSearch", key = "#query")
    public List<ChannelSearchResult> searchChannels(String query) {
        SearchResponse response = executeWithTokenRetry(token -> restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .scheme("https")
                        .host("api.twitch.tv")
                        .path("/helix/search/channels")
                        .queryParam("query", query)
                        .build())
                .header("Authorization", "Bearer " + token)
                .header("Client-Id", clientId)
                .retrieve()
                .body(SearchResponse.class));

        return response.data();
    }

    private record SearchResponse(List<ChannelSearchResult> data) {
    }

    /**
     * Twitchチャンネル検索結果のDTO。
     *
     * @param id Twitchのブロードキャスター(チャンネル)ID
     * @param broadcaster_login チャンネルのログイン名(URLスラッグ)
     * @param display_name チャンネルの表示名
     * @param thumbnail_url サムネイル画像のURL
     */
    public record ChannelSearchResult(
            String id,
            String broadcaster_login,
            String display_name,
            String thumbnail_url
    ) {
    }
}
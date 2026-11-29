package com.shin.streamnotify.streamer;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 検索結果として利用者に返したチャンネルの情報を、一定時間だけ覚えておくクラス。
 * 登録のリクエストではプラットフォームとチャンネルIDだけを受け取り、
 * チャンネル名とログイン名は、ここに覚えてある(サーバーが検索APIから取得した)値を使う。
 * これにより、検索結果に含まれないチャンネルの登録と、クライアントが送った名前の書き換えを防ぐ。
 * 複数台のサーバーで共有するため、保存先はサーバーのメモリではなくRedisにしている。
 */
@Component
@RequiredArgsConstructor
public class SearchResultStore {

    private static final Duration TTL = Duration.ofMinutes(30);
    private static final String NAME_FIELD = "name";
    private static final String LOGIN_FIELD = "login";

    private final StringRedisTemplate redisTemplate;

    /**
     * 覚えておいたチャンネルの情報。
     *
     * @param channelName チャンネルの表示名
     * @param channelLogin TwitchのURL用ログイン名(YouTubeの場合はチャンネルIDと同じ値)
     */
    public record ChannelInfo(String channelName, String channelLogin) {
    }

    /**
     * 検索結果に含まれていたチャンネルの情報を、このユーザー用に覚えておく。
     *
     * @param userId 検索したユーザーのID
     * @param platform 配信プラットフォーム("twitch"または"youtube")
     * @param channelId プラットフォーム内でのチャンネルID
     * @param channelName チャンネルの表示名
     * @param channelLogin TwitchのURL用ログイン名(YouTubeの場合はチャンネルIDと同じ値)
     */
    public void remember(Long userId, String platform, String channelId, String channelName, String channelLogin) {
        String key = buildKey(userId, platform, channelId);
        redisTemplate.opsForHash().putAll(key, Map.of(
                NAME_FIELD, Objects.requireNonNullElse(channelName, ""),
                LOGIN_FIELD, Objects.requireNonNullElse(channelLogin, "")
        ));
        redisTemplate.expire(key, TTL);
    }

    /**
     * このユーザーが検索した結果の中から、指定したチャンネルの情報を探す。
     *
     * @param userId 登録しようとしているユーザーのID
     * @param platform 配信プラットフォーム
     * @param channelId プラットフォーム内でのチャンネルID
     * @return 覚えてあれば、そのチャンネルの情報。検索していない、または期限切れの場合は空
     */
    public Optional<ChannelInfo> find(Long userId, String platform, String channelId) {
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(buildKey(userId, platform, channelId));
        if (entries.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ChannelInfo(
                (String) entries.get(NAME_FIELD),
                (String) entries.get(LOGIN_FIELD)
        ));
    }

    /**
     * ユーザーごとに別のキーにする。他のユーザーの検索結果を使って登録できないようにするため。
     */
    private String buildKey(Long userId, String platform, String channelId) {
        return "search-result:" + userId + ":" + platform + ":" + channelId;
    }
}
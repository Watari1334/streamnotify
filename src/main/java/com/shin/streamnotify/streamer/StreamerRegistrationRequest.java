package com.shin.streamnotify.streamer;

/**
 * 配信者登録(POST /streamers/register)のリクエストDTO。
 * チャンネル名やログイン名は、クライアントの値を信用しないため受け取らない。
 * 検索時にサーバーが覚えた値(SearchResultStore)を使う。
 *
 * @param platform 配信プラットフォーム("twitch"または"youtube")
 * @param platformChannelId プラットフォーム内でのチャンネルID
 */
public record StreamerRegistrationRequest(
        String platform,
        String platformChannelId
) {
}
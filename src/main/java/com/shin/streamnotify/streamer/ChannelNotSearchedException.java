package com.shin.streamnotify.streamer;

/**
 * 検索結果に含まれていない(または期限切れの)チャンネルを登録しようとした場合に投げる例外。
 * クライアントに理由を返す必要があるため、専用の例外クラスとして用意している。
 */
public class ChannelNotSearchedException extends RuntimeException {

    public ChannelNotSearchedException(String message) {
        super(message);
    }
}

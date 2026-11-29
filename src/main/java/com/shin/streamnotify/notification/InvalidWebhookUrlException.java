package com.shin.streamnotify.notification;

/**
 * Discord Webhook URLが、許可された形式でない場合に投げる例外。
 * クライアントに理由を返す必要があるため、専用の例外クラスとして用意している
 * (@RestControllerAdviceで捕捉してレスポンスを組み立てる)。
 */
public class InvalidWebhookUrlException extends RuntimeException {

    public InvalidWebhookUrlException(String message) {
        super(message);
    }
}
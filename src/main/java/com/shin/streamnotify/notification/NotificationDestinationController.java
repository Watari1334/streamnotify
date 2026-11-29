package com.shin.streamnotify.notification;

import com.shin.streamnotify.user.CurrentUserResolver;
import com.shin.streamnotify.user.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * ユーザーのDiscord通知先(Webhook URL)の取得・登録を扱うコントローラ。
 * Webhook URLは知っていれば誰でもそのチャンネルに投稿できる秘密情報のため、
 * 画面にはトークンを伏せた形でのみ返す。
 */
@RestController
@RequiredArgsConstructor
public class NotificationDestinationController {

    private final NotificationDestinationRepository notificationDestinationRepository;
    private final CurrentUserResolver currentUserResolver;

    /**
     * ログイン中のユーザーの、登録済み通知先を取得する。
     * どの通知先か見分けられるようIDまでは返すが、秘密であるトークン部分は伏せる。
     *
     * @param oidcUser 認証済みユーザー情報
     * @return トークンを伏せたDiscord Webhook URL。未登録の場合はnull
     */
    @GetMapping("/notifications/destinations")
    public NotificationDestinationResponse getDestination(
            @AuthenticationPrincipal OidcUser oidcUser
    ) {
        User currentUser = currentUserResolver.resolve(oidcUser);

        String maskedUrl = notificationDestinationRepository
                .findByUser_UserId(currentUser.getUserId())
                .map(destination -> maskWebhookUrl(destination.getDiscordWebhookUrl()))
                .orElse(null);

        return new NotificationDestinationResponse(maskedUrl);
    }

    /**
     * ログイン中のユーザーのDiscord通知先を登録・更新する。
     * 既に登録済みの場合はURLを上書きし、未登録の場合は新規作成する。
     * サーバーが利用者の入力したURLへ通知を送る作りのため、保存前にURLの形式を検証する
     * (Discordの公式ドメイン以外を許可しない。SSRF対策)。
     *
     * @param oidcUser 認証済みユーザー情報
     * @param request 登録するDiscord Webhook URL
     * @return 登録結果のメッセージ
     * @throws InvalidWebhookUrlException URLがDiscord Webhookの形式でない場合
     */
    @PostMapping("/notifications/destinations")
    public String registerDestination(
            @AuthenticationPrincipal OidcUser oidcUser,
            @RequestBody NotificationDestinationRequest request
    ) {
        User currentUser = currentUserResolver.resolve(oidcUser);

        String webhookUrl = request.discordWebhookUrl() == null
                ? null
                : request.discordWebhookUrl().trim();

        if (!DiscordWebhookUrlValidator.isValid(webhookUrl)) {
            throw new InvalidWebhookUrlException("Discord Webhook URLの形式が正しくありません");
        }

        NotificationDestination destination = notificationDestinationRepository
                .findByUser_UserId(currentUser.getUserId())
                .orElseGet(() -> new NotificationDestination(currentUser, webhookUrl));

        destination.setDiscordWebhookUrl(webhookUrl);
        notificationDestinationRepository.save(destination);

        return "Discord通知先を登録しました";
    }

    /**
     * Webhook URLのトークン部分を伏せて返す。
     * どのWebhookを登録したか見分けられるよう、IDまでは残し、トークンは伏せる。
     *
     * @param url 保存済みのWebhook URL
     * @return トークンを伏せたURL
     */
    private static String maskWebhookUrl(String url) {
        int lastSlash = url.lastIndexOf('/');
        return url.substring(0, lastSlash + 1) + "****";
    }

    /**
     * /notifications/destinations(GET)のレスポンスDTO。
     *
     * @param maskedWebhookUrl トークンを伏せたDiscord Webhook URL。未登録の場合はnull
     */
    private record NotificationDestinationResponse(String maskedWebhookUrl) {
    }

    /**
     * /notifications/destinations(POST)のリクエストDTO。
     *
     * @param discordWebhookUrl 登録するDiscord Webhook URL
     */
    private record NotificationDestinationRequest(String discordWebhookUrl) {
    }
}
# 開発規約

## 命名規則

- フィールド名・メソッド名: camelCase(例: `platformChannelId`, `twitchSubscriptionId`)
  - 例外: 外部APIの応答を、そのまま受け取るDTOは、APIの項目名に合わせる(例: `TwitchEventSubService.ChannelSearchResult` の `broadcaster_login`)。変換の手間と、取り込みの間違いを避けるため
- DBカラム名: snake_case(例: `platform_channel_id`)。`@Column(name = "...")`で明示的にマッピングする
- テストメソッド名: 日本語での説明的な命名(例: `新規配信者を登録するとTwitchのサブスクリプションが作成される`)
- パッケージ構成: 機能ドメインごとに分割(`streamer`, `registration`, `twitch`, `youtube`, `user`, `web`, `webhook`, `config`, `notification`, `ratelimit`)
- プラットフォーム非依存の識別子は `oauth_provider` + `oauth_subject` の組み合わせで一意性を担保する(例: `User`エンティティ)。特定のプラットフォーム名を冠したカラム名(`twitch_subject`など)は避ける

## null / Optionalの扱い

- 存在しない可能性のある値を返すメソッドは `Optional<T>` を返す(例: `findByPlatformAndPlatformChannelId`)
- 呼び出し側で「見つからない場合」を早期に例外化する(例: `orElseThrow(() -> new IllegalStateException("..."))`)
- 見つからないことが正常な流れ(なければ作成する)の場合は `orElseGet(...)` で新規作成する(例: `StreamerController.registerStreamer`)
- 空のコレクションは `null` ではなく空リスト(`List.of()`)を返す
- `Optional`をフィールドやDTOのプロパティとして保持しない(あくまで戻り値としてのみ使う)
- 画面やAPIの応答用のDTOに詰める境界では、`map(...).orElse(null)` で `Optional` を外す(例: `NotificationDestinationController.getDestination`)

## 例外処理

- ユーザー起因の一般的なエラー(見つからない、他のユーザーのデータにアクセスしようとしたなど)は `IllegalStateException` + 具体的な日本語メッセージ
- クライアント(フロントエンド)に、エラーの具体的な理由をJSONで返す必要がある場合は、専用の例外クラス(例: `ChannelLimitExceededException`)を作成し、`@RestControllerAdvice` + `@ExceptionHandler` で捕捉して、明示的にレスポンスを組み立てる(`spring.web.error.include-message=always`のような、グローバル設定での対応は避ける。予期しない例外の詳細が外部に漏れるリスクがあるため)
- 専用の例外クラスは、その機能のパッケージに置く(`streamer`: `ChannelLimitExceededException`, `SearchLimitExceededException`, `ChannelNotSearchedException` / `notification`: `InvalidWebhookUrlException`)。ハンドラは `config` の `GlobalExceptionHandler` にまとめる
- ステータスコードは、入力の不備や条件違反は400、回数制限は429とする
- エラーメッセージは「〜が見つかりません」「〜は最大20件までです」のように統一する

## マルチプラットフォーム対応の方針

- Twitch・YouTubeなど、複数の外部サービスに対応する機能は、`Streamer.platform`(`"twitch"` / `"youtube"`)の値で分岐する
- プラットフォームごとの、外部API呼び出しは、専用のServiceクラスに分離する(`TwitchEventSubService` / `YouTubeEventSubService`)
- 通知など、プラットフォームをまたいで共通化できる処理は、`platform`を引数として受け取り、内部で分岐する(例: `DiscordNotificationService.sendStreamOnlineNotification`)

## キャッシュ方針

- 外部APIの検索結果は、レート制限・クォータの厳しさに応じて、キャッシュ期間を調整する
  - Twitch検索: 5分(ライブ状況の鮮度を優先)
  - YouTube検索: 24時間(クォータが厳しく、チャンネル基本情報は頻繁に変わらないため)
- キャッシュのシリアライズは、型を固定した `JacksonJsonRedisSerializer` を使う(型情報をJSONに埋め込む `enableUnsafeDefaultTyping` は、デシリアライズ脆弱性のリスクがあるため使用しない)
- 登録時の突き合わせ用に、検索結果をユーザーごとに保持する(`SearchResultStore`)。これは検索結果のキャッシュとは別の仕組みで、Redisに30分間保持する。キーにユーザーIDを含めて、誰の検索結果かを区別できるようにする。サーバーが複数台でも共有できるよう、サーバーのメモリではなくRedisに置く

## セキュリティ方針

- クライアントから受け取った値は信用しない。チャンネル名やログイン名のように、サーバーが取得できる値は、クライアントが送った値ではなく、サーバー側が持っている値を使う(登録時は、検索時に保持した値を使う)
- サーバーが利用者の入力したURLへリクエストを送る場合は、宛先を許可リストで検証する(`DiscordWebhookUrlValidator`)。保存時と送信の直前の両方で検証し、検証に使ったのと同じ文字列を、同じ `java.net.URI` で解析して送信に使う(検証と送信で解釈がずれないようにする)。ホスト名の文字列比較ではなく、URLを解析してホスト名を取り出して比較する
- 利用者の入力したURLへ送る通信には、接続と読み取りのタイムアウトを設定し、リダイレクトは追わない
- 複数の宛先へ通知する処理は、1件の失敗で残りを止めない。失敗はログに残し(例外クラス名のみ)、次の宛先へ進む
- 秘密情報(Webhook URL、APIキー、トークン、シークレット)は、ログに出さない。画面に返すときは、トークン部分を伏せる
- 画面に出す文字列は `textContent` で設定し、`innerHTML` には入れない。`innerHTML` を使ってよいのは、固定の文字列だけとする
- 外部からの通知(Webhook)は、署名を検証してから処理する

## 設定方針

- 設定値は環境変数から読み、`application.properties` には `${...}` で書く。環境ごとの値や秘密情報を、リポジトリに固定で書かない
- 環境変数を追加したら、README の一覧と、CIの設定(`.github/workflows/ci.yml`)の両方に追加する。CIにはダミー値を渡す

## テスト方針

- `@DataJpaTest` + `@AutoConfigureTestDatabase(replace = Replace.NONE)`: リポジトリ層。目的は、エンティティの定義と、Flywayで作ったテーブルが合っていること(列名、型、制約)を、実際のPostgreSQLで確認すること。Spring Data JPAが自動実装するメソッドの動作自体を確かめるものではない。CI(GitHub Actions)では、PostgreSQL 16をサービスコンテナとして起動して実行する。ローカルで実行するには、PostgreSQLの用意が必要
- アプリ全体を起動するテスト(`StreamnotifyApplicationTests`)も、同じくPostgreSQLと環境変数が必要
- `@ExtendWith(MockitoExtension.class)` + `@Mock`/`@InjectMocks`: Controller/Service層(外部依存を排除したロジック検証)
- 優先してテストする対象: 分岐のあるロジック、セキュリティに関わる処理(他人のデータを操作できないか、不正な入力を拒否できるか等)、外部API呼び出しの有無
- セキュリティに関わる検証は、拒否されるべき入力(ホスト名の偽装、内部アドレスなど)を、テストケースに含める
- 優先度を下げる対象: 単純なgetter/setter、Spring Data JPAの自動実装メソッド自体
- CIは、mainへのpushとプルリクエストのたびに `./mvnw test` を実行する
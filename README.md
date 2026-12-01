# StreamNotify

Twitch / YouTube の配信開始をリアルタイムに検知し、Discordに自動通知するSpring Bootアプリケーション。

登録した配信者が配信を開始すると、数秒〜数分以内にDiscordへ通知が届きます。Twitch・Googleアカウントでのログイン(OAuth2/OIDC)により、ユーザーごとに好きな配信者を登録・管理できます。

## デモ

AWS上に独自ドメインとHTTPSで公開して動作を確認しました。現在は費用を抑えるためインフラを削除しているため、動作中の画面を掲載します。

| トップページ | ダッシュボード |
|---|---|
| ![トップページ](docs/images/top.png) | ![ダッシュボード](docs/images/dashboard.png) |

| Discordへの通知 | 監視アラートの一覧 |
|---|---|
| ![Discordへの通知](docs/images/discord-notification.png) | ![監視アラートの一覧](docs/images/alarms.png) |

## 主な機能

- Twitch / Googleアカウントでのログイン(OAuth2 / OIDC)
- Twitch・YouTubeチャンネルの検索・登録・削除(1ユーザーあたり最大20件)
- 配信開始のリアルタイム検知
  - Twitch: EventSub(Webhook)
  - YouTube: PubSubHubbub(WebSub)+ Data APIによるライブ判定
- Discordへの自動通知(配信への直接リンク付き)
- 検索結果のキャッシュ(Redis互換のValkey)によるAPIコスト最適化
- CloudWatchによる監視・アラート通知

## アーキテクチャ

```mermaid
flowchart TD
  subgraph VPC["VPC(2つのAZ)"]
    subgraph Public["パブリックサブネット"]
      ALB[Application Load Balancer]
      NAT[NAT Gateway]
      Bastion[踏み台 EC2]
    end
    subgraph Private["プライベートサブネット"]
      Web01[EC2 web01]
      Web02[EC2 web02]
      RDS[(RDS PostgreSQL)]
      Cache[(ElastiCache Valkey)]
    end
  end

  User[ユーザー] -->|HTTPS| ALB
  Twitch[Twitch EventSub] -.配信開始通知.-> ALB
  YouTube[YouTube PubSubHubbub] -.配信開始通知.-> ALB

  ALB --> Web01
  ALB --> Web02
  Web01 --> RDS
  Web02 --> RDS
  Web01 --> Cache
  Web02 --> Cache
  Web01 --> NAT
  Web02 --> NAT
  Bastion -.SSH.-> Web01
  Bastion -.SSH.-> Web02
  NAT --> External[Twitch API / YouTube API / Discord Webhook]
```

- **VPC構成**: パブリック/プライベートサブネットを2つのAZに分離。ALB・NATゲートウェイ・踏み台のみパブリックに置き、Webサーバー(EC2)・RDS・ElastiCacheはプライベートサブネットに配置。外部APIへの通信はNATゲートウェイ経由
- **可用性**: ALB配下に2台のEC2(web01/web02)を配置し、スティッキーセッションでOAuthフローの一貫性を担保
- **ネットワークの制限**: セキュリティグループで、ALBは443のみ、Webサーバーはそこからの8080と踏み台からのSSHのみ、DBとキャッシュはWebサーバーからのみ許可。EC2のメタデータはIMDSv2を必須にしている

### 監視

```mermaid
flowchart LR
  Web[EC2 web01 / web02] -->|CloudWatch Agent: メモリ・ディスク| CW[CloudWatch]
  ALB[ALB] -->|5xxエラー数| CW
  RDS[(RDS)] -->|CPU・空き容量| CW
  CW -->|アラーム7個| SNS[SNS]
  SNS --> Mail[メール通知]
```

- CloudWatch Agentで、EC2のメモリとディスクの使用率を取得(EC2の標準メトリクスには含まれないため)
- アラームは7個: EC2のメモリ(2台)・ディスク(2台)、ALBの5xxエラー数、RDSのCPUと空き容量
- アラームが鳴るとSNS経由でメール通知。アラームの状態を強制的に変えて、メールが届くことまで確認済み

## 技術スタック

| 分野 | 技術 |
|---|---|
| 言語 / フレームワーク | Java 25, Spring Boot 4.1.0 |
| 認証 | Spring Security(OAuth2 Client), Twitch OIDC, Google OIDC |
| DB | PostgreSQL 18(RDS), Flyway(マイグレーション管理) |
| キャッシュ | Redis互換 Valkey(ElastiCache) |
| 外部API | Twitch Helix API / EventSub, YouTube Data API v3 / PubSubHubbub |
| インフラ | AWS(VPC, EC2, ALB, NAT Gateway, RDS, ElastiCache, Route 53, ACM, CloudWatch, SNS) |
| テスト / CI | JUnit 5, Mockito, AssertJ, GitHub Actions |

## セキュリティ

- 通知の署名検証: TwitchはHMAC-SHA256、YouTubeはHMAC-SHA1で、正規の送信元からの通知だけを処理
- Webhook URLの検証: 通知先をDiscordの公式ドメインに限定し、サーバーが任意のURLへリクエストを送る攻撃(SSRF)を防止。送信にはタイムアウトを設定し、リダイレクトは追わず、1件の送信失敗が他の利用者への通知を止めない
- 登録時の検索結果との突き合わせ: 登録できるのは、そのユーザー自身が検索した結果に含まれるチャンネルのみ。チャンネル名はクライアントの値ではなく、検索時にサーバーが保持した値を使用
- XSS対策: 画面の文字列は、HTMLとして解釈されない形で表示
- 秘密情報の扱い: 保存済みのWebhook URLは、トークン部分を伏せて返す。APIキーなどは環境変数で渡し、リポジトリには含めない

## 配信検知の仕組み

### Twitch

TwitchのEventSub(Webhook)により、配信開始イベントをリアルタイムに受信します。

### YouTube

YouTube Data APIには配信開始を直接通知する仕組みがないため、以下の2段階で実現しています。

1. PubSubHubbub(WebSub)で「動画が投稿・更新された」通知を受信(購読は最大5日で失効するため、4.5日ごとに自動再購読)
2. 通知を受けた動画IDに対し、YouTube Data APIの`videos.list`で`liveStreamingDetails`を確認し、実際に配信中かどうかを判定

## セットアップ

### 必要な環境変数(`.env`)

アプリは、設定値を環境変数から読みます。`.env` は、その定義ファイルで、秘密情報を含むため、リポジトリには含めません(`.gitignore` で除外)。

| 環境変数 | 内容 |
|---|---|
| `DB_URL` | PostgreSQLのJDBC URL |
| `DB_USERNAME` / `DB_PASSWORD` | DBの接続ユーザーとパスワード |
| `REDIS_NODES` | ValkeyまたはRedisのクラスタ構成エンドポイント(`ホスト名:ポート`) |
| `TWITCH_CLIENT_ID` / `TWITCH_CLIENT_SECRET` | Twitch Developer Consoleで登録したアプリの認証情報(ログインとEventSub購読に使用) |
| `TWITCH_EVENTSUB_SECRET` | EventSubの署名検証に使う秘密の文字列(自分で決める) |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | Googleのログイン用OAuthクライアントの認証情報 |
| `YOUTUBE_API_KEY` | YouTube Data API v3のAPIキー |
| `YOUTUBE_EVENTSUB_SECRET` | PubSubHubbubの署名検証に使う秘密の文字列(自分で決める) |
| `LOG_PATH` | ログファイルの出力先フォルダ(省略時は `/var/log/streamnotify`) |
| `TWITCH_REDIRECT_URI` | Twitchのログイン後に戻るURL(省略時は `application.properties` の値)。Twitch Developer Consoleに登録したURLと一致させる |
| `TWITCH_CALLBACK_URL` | TwitchのEventSubが通知を送るURL(省略時は `application.properties` の値) |
| `YOUTUBE_CALLBACK_URL` | YouTubeのPubSubHubbubが通知を送るURL(省略時は `application.properties` の値) |

下の例は、必須の項目だけを並べています。最後の3つ(`TWITCH_REDIRECT_URI`、`TWITCH_CALLBACK_URL`、`YOUTUBE_CALLBACK_URL`)は、公開するドメインを変える場合にだけ設定します。

```
DB_URL=jdbc:postgresql://localhost:5432/streamnotify
DB_USERNAME=your-db-user
DB_PASSWORD=your-db-password
REDIS_NODES=your-redis-host:6379
TWITCH_CLIENT_ID=your-twitch-client-id
TWITCH_CLIENT_SECRET=your-twitch-client-secret
TWITCH_EVENTSUB_SECRET=your-random-secret
GOOGLE_CLIENT_ID=your-google-client-id
GOOGLE_CLIENT_SECRET=your-google-client-secret
YOUTUBE_API_KEY=your-youtube-api-key
YOUTUBE_EVENTSUB_SECRET=your-random-secret
LOG_PATH=./logs
```

### ビルドと実行

```
./mvnw clean package
java -jar target/streamnotify-0.0.1-SNAPSHOT.jar
```

Windowsでは `./mvnw` の代わりに `.\mvnw.cmd` を使います。起動前に、上の環境変数を設定してください。

TwitchのEventSubとYouTubeのPubSubHubbubは、インターネットから届く公開HTTPSのURLに通知を送ります。受け取るURLは、環境変数の `TWITCH_CALLBACK_URL` と `YOUTUBE_CALLBACK_URL` で指定します。手元のPCでは、公開URLがないため、配信開始の通知は受け取れません。

### テストとCI

```
./mvnw test
```

単体テスト(JUnit 5、Mockito)に加えて、リポジトリ層とアプリ全体の起動のテストは、PostgreSQLが必要です。GitHub Actionsでは、mainへのpushとプルリクエストのたびに、PostgreSQL 16をサービスコンテナとして起動し、ダミーの環境変数を渡して `./mvnw test` を実行しています。

### デプロイ(AWS)

1. `./mvnw clean package -DskipTests` でjarを作成する
2. jarをEC2に転送し、systemdのサービスとして起動する(環境変数は `EnvironmentFile` で読み込む)
3. ALBのヘルスチェックは `/actuator/health` で、200が返ることを確認する
4. EC2を2台とも、同じ手順で入れ替える。古いjarは別名で残し、問題があれば戻せるようにする
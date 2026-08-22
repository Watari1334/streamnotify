package com.shin.streamnotify.streamer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Streamerのリポジトリ。
 */
public interface StreamerRepository extends JpaRepository<Streamer, Long> {

    /**
     * プラットフォームとプラットフォーム内チャンネルIDから、配信者を検索する。
     * 同一プラットフォーム・同一チャンネルIDの組み合わせは一意である想定。
     *
     * @param platform 配信プラットフォーム("twitch"または"youtube")
     * @param platformChannelId プラットフォーム内でのチャンネルID
     * @return 該当するStreamer。存在しない場合は空
     */
    Optional<Streamer> findByPlatformAndPlatformChannelId(String platform, String platformChannelId);

    /**
     * 指定したプラットフォームの配信者を全件取得する。
     * YouTubeResubscribeSchedulerが、YouTube配信者への再購読対象を絞り込むために使う。
     *
     * @param platform 配信プラットフォーム("twitch"または"youtube")
     * @return 該当プラットフォームの配信者一覧
     */
    List<Streamer> findByPlatform(String platform);
}
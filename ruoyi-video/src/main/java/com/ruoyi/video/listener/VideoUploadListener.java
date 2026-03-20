package com.ruoyi.video.listener;

import com.ruoyi.video.event.VideoUploadCompleteEvent;
import com.ruoyi.video.service.IThumbnailService;
import com.ruoyi.video.service.IVideoService;
import com.ruoyi.video.service.ThumbnailStreamService;
import com.ruoyi.video.domain.Video;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 视频上传事件监听器
 * 异步处理缩略图生成，并通过 SSE 实时推送通知
 */
@Component
public class VideoUploadListener {

    private static final Logger log = LoggerFactory.getLogger(VideoUploadListener.class);

    @Autowired
    private IThumbnailService thumbnailService;

    @Autowired
    private IVideoService videoService;

    @Autowired
    private ThumbnailStreamService streamService;

    @Async
    @EventListener
    public void handleVideoUploadComplete(VideoUploadCompleteEvent event) {
        log.info("接收到视频上传完成事件: {}", event);

        Long videoId = event.getVideoId();
        String ossKey = event.getOssKey();
        String thumbnailKey = ossKey + "_thumb.jpg";

        try {
            // 1. 发送缩略图生成中进度通知
            streamService.sendUploadProgress(String.valueOf(videoId), 10);

            // 2. 生成缩略图
            log.info("开始异步生成缩略图: videoId={}, ossKey={}", videoId, ossKey);

            // 发送进度通知
            streamService.sendUploadProgress(String.valueOf(videoId), 30);

            String thumbnailUrl = thumbnailService.generateAndUploadThumbnail(
                    ossKey,
                    thumbnailKey,
                    thumbnailService.getDefaultWidth(),
                    thumbnailService.getDefaultHeight()
            );

            streamService.sendUploadProgress(String.valueOf(videoId), 80);

            if (thumbnailUrl != null) {
                // 3. 更新视频记录
                Video video = videoService.selectVideoById(videoId);
                if (video != null) {
                    video.setThumbnailKey(thumbnailKey);
                    video.setThumbnailUrl(thumbnailUrl);
                    videoService.updateVideo(video);
                    log.info("视频 {} 缩略图生成成功: {}", videoId, thumbnailUrl);
                }

                // 4. 发送缩略图就绪通知 (SSE 推送)
                streamService.sendThumbnailReady(String.valueOf(videoId), thumbnailUrl);

            } else {
                log.error("视频 {} 缩略图生成失败", videoId);

                // 发送错误通知
                streamService.sendError(String.valueOf(videoId), "缩略图生成失败");
            }
        } catch (Exception e) {
            log.error("处理视频上传完成事件失败: {}", event, e);

            // 发送错误通知
            streamService.sendError(String.valueOf(videoId), "缩略图生成失败: " + e.getMessage());
        }
    }
}

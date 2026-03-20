package com.ruoyi.video.event;

import org.springframework.context.ApplicationEvent;

/**
 * 视频上传完成事件
 * 用于触发缩略图生成等异步任务
 */
public class VideoUploadCompleteEvent extends ApplicationEvent {

    private final Long videoId;
    private final String ossKey;
    private final String title;

    public VideoUploadCompleteEvent(Object source, Long videoId, String ossKey, String title) {
        super(source);
        this.videoId = videoId;
        this.ossKey = ossKey;
        this.title = title;
    }

    public Long getVideoId() {
        return videoId;
    }

    public String getOssKey() {
        return ossKey;
    }

    public String getTitle() {
        return title;
    }

    @Override
    public String toString() {
        return "VideoUploadCompleteEvent{" +
                "videoId=" + videoId +
                ", ossKey='" + ossKey + '\'' +
                ", title='" + title + '\'' +
                '}';
    }
}

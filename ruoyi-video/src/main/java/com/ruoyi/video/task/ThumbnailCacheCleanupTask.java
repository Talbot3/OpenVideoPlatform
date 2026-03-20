package com.ruoyi.video.task;

import com.ruoyi.video.service.IThumbnailCacheService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 缩略图缓存清理定时任务
 * 每天凌晨3点执行
 */
@Component
public class ThumbnailCacheCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(ThumbnailCacheCleanupTask.class);

    @Autowired
    private IThumbnailCacheService thumbnailCacheService;

    /**
     * 每天凌晨3点执行缓存清理
     */
    @Scheduled(cron = "0 0 3 * * ?")
    public void cleanup() {
        log.info("开始执行缩略图缓存清理任务");
        try {
            thumbnailCacheService.cleanup();
            log.info("缩略图缓存清理任务完成");
        } catch (Exception e) {
            log.error("缩略图缓存清理任务失败", e);
        }
    }
}

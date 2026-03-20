package com.ruoyi.video.task;

import com.ruoyi.video.service.ILocalCacheService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 视频缓存清理定时任务
 *
 * 功能：
 * - 清理僵尸文件（未完成的超时上传）
 * - 执行 LRU 缓存策略
 *
 * @author ruoyi
 */
@Component
public class VideoCacheCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(VideoCacheCleanupTask.class);

    @Autowired
    private ILocalCacheService localCacheService;

    /**
     * 清理僵尸文件
     * 每 30 分钟执行一次
     */
    @Scheduled(fixedRate = 1800000)
    public void cleanupZombieFiles() {
        log.info("========== 开始执行视频缓存清理任务 ==========");

        try {
            // 1. 清理僵尸文件
            localCacheService.cleanupZombieFiles();

            // 2. 输出缓存状态
            ILocalCacheService.CacheStatus status = localCacheService.getCacheStatus();
            log.info("缓存状态: 总大小={}, 最大限制={}, 使用率={:.2f}%, 文件数={}",
                    formatSize(status.getTotalSize()),
                    formatSize(status.getMaxSize()),
                    status.getUsagePercent(),
                    status.getFileCount());

        } catch (Exception e) {
            log.error("视频缓存清理任务执行失败", e);
        }

        log.info("========== 视频缓存清理任务执行完成 ==========");
    }

    /**
     * 每日凌晨 3 点深度清理
     */
    @Scheduled(cron = "0 0 3 * * ?")
    public void deepCleanup() {
        log.info("========== 开始执行深度清理任务 ==========");

        try {
            // 强制执行 LRU 清理（清理到 80%）
            localCacheService.enforceCacheLimit(null);

            // 再次清理僵尸文件
            localCacheService.cleanupZombieFiles();

            // 输出最终状态
            ILocalCacheService.CacheStatus status = localCacheService.getCacheStatus();
            log.info("深度清理完成: 总大小={}, 使用率={:.2f}%",
                    formatSize(status.getTotalSize()),
                    status.getUsagePercent());

        } catch (Exception e) {
            log.error("深度清理任务执行失败", e);
        }

        log.info("========== 深度清理任务执行完成 ==========");
    }

    /**
     * 格式化文件大小
     */
    private String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        } else if (bytes < 1024 * 1024) {
            return String.format("%.2f KB", bytes / 1024.0);
        } else if (bytes < 1024 * 1024 * 1024) {
            return String.format("%.2f MB", bytes / 1024.0 / 1024.0);
        } else {
            return String.format("%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0);
        }
    }
}
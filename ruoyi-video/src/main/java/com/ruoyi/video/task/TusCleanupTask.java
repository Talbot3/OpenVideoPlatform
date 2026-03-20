package com.ruoyi.video.task;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.File;

/**
 * Tus 临时文件清理任务
 *
 * 清理过期的上传片段和未完成的上传
 */
@Component
public class TusCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(TusCleanupTask.class);

    @Value("${tus.upload.path:/tmp/tus-uploads}")
    private String uploadPath;

    /**
     * 每天凌晨 2 点执行清理
     */
    @Scheduled(cron = "0 0 2 * * ?")
    public void cleanExpiredUploads() {
        File dir = new File(uploadPath);
        if (!dir.exists() || !dir.isDirectory()) {
            return;
        }

        long now = System.currentTimeMillis();
        long expireMillis = 24 * 60 * 60 * 1000; // 保留 24 小时

        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }

        int cleanedCount = 0;
        long cleanedSize = 0;

        for (File file : files) {
            // 检查文件最后修改时间
            if (now - file.lastModified() > expireMillis) {
                long fileSize = file.length();

                if (file.delete()) {
                    cleanedCount++;
                    cleanedSize += fileSize;
                    log.debug("清理过期文件: {}", file.getName());
                } else {
                    log.warn("清理文件失败: {}", file.getAbsolutePath());
                }
            }
        }

        if (cleanedCount > 0) {
            log.info("Tus 清理完成: 清理 {} 个文件, 释放 {} MB 空间",
                cleanedCount, cleanedSize / 1024 / 1024);
        }
    }

    /**
     * 手动触发清理（用于管理接口）
     */
    public int manualCleanup(int expireHours) {
        File dir = new File(uploadPath);
        if (!dir.exists() || !dir.isDirectory()) {
            return 0;
        }

        long now = System.currentTimeMillis();
        long expireMillis = expireHours * 60 * 60 * 1000L;

        File[] files = dir.listFiles();
        if (files == null) {
            return 0;
        }

        int cleanedCount = 0;
        for (File file : files) {
            if (now - file.lastModified() > expireMillis) {
                if (file.delete()) {
                    cleanedCount++;
                }
            }
        }

        return cleanedCount;
    }
}
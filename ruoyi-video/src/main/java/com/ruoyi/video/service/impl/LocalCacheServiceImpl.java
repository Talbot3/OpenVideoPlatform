package com.ruoyi.video.service.impl;

import com.ruoyi.video.service.ILocalCacheService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 本地缓存服务实现
 *
 * 功能：
 * - 管理本地磁盘缓存目录
 * - 实现 LRU 清理策略
 * - 清理僵尸文件
 *
 * @author ruoyi
 */
@Service
public class LocalCacheServiceImpl implements ILocalCacheService {

    private static final Logger log = LoggerFactory.getLogger(LocalCacheServiceImpl.class);

    @Value("${video.cache.path:/data/video-cache}")
    private String cachePath;

    @Value("${video.cache.max-size:10737418240}")
    private long maxCacheSize; // 默认 10GB

    @Value("${video.cache.zombie-threshold:86400000}")
    private long zombieThreshold; // 默认 24 小时（毫秒）

    private final ReentrantLock cleanupLock = new ReentrantLock();

    @PostConstruct
    public void init() {
        // 创建缓存目录
        File cacheDir = new File(cachePath);
        if (!cacheDir.exists()) {
            boolean created = cacheDir.mkdirs();
            if (created) {
                log.info("创建视频缓存目录: {}", cachePath);
            } else {
                log.warn("创建视频缓存目录失败: {}", cachePath);
            }
        }

        log.info("视频缓存服务初始化完成, 路径: {}, 最大缓存: {}GB",
                cachePath, maxCacheSize / 1024 / 1024 / 1024);
    }

    @Override
    public String getCachePath() {
        return cachePath;
    }

    @Override
    public File getCacheDirectory() {
        return new File(cachePath);
    }

    @Override
    public File createTempFile(String prefix, String suffix) {
        try {
            File tempDir = new File(cachePath, "temp");
            if (!tempDir.exists()) {
                tempDir.mkdirs();
            }
            return File.createTempFile(prefix, suffix, tempDir);
        } catch (IOException e) {
            log.error("创建临时文件失败", e);
            throw new RuntimeException("创建临时文件失败: " + e.getMessage());
        }
    }

    @Override
    public File getOrCreateVideoCacheDir(Long videoId) {
        File videoDir = new File(cachePath, "videos/" + videoId);
        if (!videoDir.exists()) {
            videoDir.mkdirs();
        }
        return videoDir;
    }

    @Override
    public long getCacheSize() {
        File cacheDir = new File(cachePath);
        if (!cacheDir.exists()) {
            return 0;
        }
        return calculateDirectorySize(cacheDir);
    }

    @Override
    public long getAvailableSpace() {
        File cacheDir = new File(cachePath);
        if (!cacheDir.exists()) {
            return maxCacheSize;
        }
        return maxCacheSize - getCacheSize();
    }

    @Override
    public void enforceCacheLimit(String excludeFile) {
        // 使用锁防止并发清理
        if (!cleanupLock.tryLock()) {
            log.debug("另一个清理任务正在运行，跳过本次检查");
            return;
        }

        try {
            File cacheDir = new File(cachePath);
            if (!cacheDir.exists()) {
                return;
            }

            // 1. 获取所有视频缓存目录
            List<CacheEntry> entries = new ArrayList<>();
            long currentTotalSize = 0;

            File videosDir = new File(cachePath, "videos");
            if (videosDir.exists() && videosDir.isDirectory()) {
                File[] videoDirs = videosDir.listFiles(File::isDirectory);
                if (videoDirs != null) {
                    for (File videoDir : videoDirs) {
                        long size = calculateDirectorySize(videoDir);
                        long lastModified = getLastModified(videoDir);
                        currentTotalSize += size;
                        entries.add(new CacheEntry(videoDir, size, lastModified));
                    }
                }
            }

            // 2. 检查是否需要清理
            if (currentTotalSize <= maxCacheSize) {
                log.debug("缓存未超标 ({}/{}), 无需清理",
                        formatSize(currentTotalSize), formatSize(maxCacheSize));
                return;
            }

            log.warn("本地缓存超出限制 ({}/{}), 开始 LRU 清理...",
                    formatSize(currentTotalSize), formatSize(maxCacheSize));

            // 3. LRU 排序：按最后修改时间升序（最旧的在前面）
            entries.sort(Comparator.comparingLong(CacheEntry::getLastModified));

            // 4. 删除最旧的目录，直到满足限制
            for (CacheEntry entry : entries) {
                if (currentTotalSize <= maxCacheSize * 0.9) { // 清理到 90%
                    break;
                }

                // 保护当前正在处理的文件
                if (excludeFile != null && entry.getDirectory().getAbsolutePath().equals(excludeFile)) {
                    continue;
                }

                // 执行删除
                long deletedSize = deleteDirectory(entry.getDirectory());
                currentTotalSize -= deletedSize;
                log.info("LRU 清理目录: {}, 释放: {}", entry.getDirectory().getName(), formatSize(deletedSize));
            }

            log.info("LRU 清理完成, 当前缓存大小: {}", formatSize(currentTotalSize));

        } catch (Exception e) {
            log.error("LRU 缓存清理失败", e);
        } finally {
            cleanupLock.unlock();
        }
    }

    @Override
    public void cleanupZombieFiles() {
        File cacheDir = new File(cachePath);
        if (!cacheDir.exists()) {
            return;
        }

        log.info("开始清理僵尸文件...");

        long now = System.currentTimeMillis();
        int cleanedCount = 0;
        long cleanedSize = 0;

        // 清理 temp 目录中的临时文件
        File tempDir = new File(cachePath, "temp");
        if (tempDir.exists()) {
            File[] tempFiles = tempDir.listFiles();
            if (tempFiles != null) {
                for (File file : tempFiles) {
                    if (now - file.lastModified() > zombieThreshold) {
                        long size = file.length();
                        if (file.delete()) {
                            cleanedSize += size;
                            cleanedCount++;
                        }
                    }
                }
            }
        }

        // 清理超时的视频缓存目录
        File videosDir = new File(cachePath, "videos");
        if (videosDir.exists()) {
            File[] videoDirs = videosDir.listFiles(File::isDirectory);
            if (videoDirs != null) {
                for (File videoDir : videoDirs) {
                    // 检查是否有 .incomplete 标记文件（未完成的上传）
                    File incompleteMarker = new File(videoDir, ".incomplete");
                    if (incompleteMarker.exists()) {
                        if (now - incompleteMarker.lastModified() > zombieThreshold) {
                            long size = deleteDirectory(videoDir);
                            cleanedSize += size;
                            cleanedCount++;
                            log.info("清理僵尸上传目录: {}", videoDir.getName());
                        }
                    }
                }
            }
        }

        log.info("僵尸文件清理完成, 清理文件数: {}, 释放空间: {}", cleanedCount, formatSize(cleanedSize));

        // 清理后执行 LRU 检查
        enforceCacheLimit(null);
    }

    @Override
    public void deleteVideoCache(Long videoId) {
        File videoDir = new File(cachePath, "videos/" + videoId);
        if (videoDir.exists()) {
            long size = deleteDirectory(videoDir);
            log.info("删除视频缓存: videoId={}, 释放空间: {}", videoId, formatSize(size));
        }
    }

    @Override
    public CacheStatus getCacheStatus() {
        long totalSize = getCacheSize();
        int fileCount = 0;

        File videosDir = new File(cachePath, "videos");
        if (videosDir.exists()) {
            File[] videoDirs = videosDir.listFiles(File::isDirectory);
            if (videoDirs != null) {
                fileCount = videoDirs.length;
            }
        }

        return new CacheStatus(totalSize, maxCacheSize, getAvailableSpace(), fileCount);
    }

    // ==================== 私有方法 ====================

    /**
     * 计算目录大小
     */
    private long calculateDirectorySize(File directory) {
        if (!directory.exists()) {
            return 0;
        }

        long size = 0;
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    size += calculateDirectorySize(file);
                } else {
                    size += file.length();
                }
            }
        }
        return size;
    }

    /**
     * 获取目录最后修改时间（递归查找最新的文件修改时间）
     */
    private long getLastModified(File directory) {
        if (!directory.exists()) {
            return 0;
        }

        long lastModified = directory.lastModified();
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    lastModified = Math.max(lastModified, getLastModified(file));
                } else {
                    lastModified = Math.max(lastModified, file.lastModified());
                }
            }
        }
        return lastModified;
    }

    /**
     * 删除目录及其内容
     */
    private long deleteDirectory(File directory) {
        if (!directory.exists()) {
            return 0;
        }

        long deletedSize = calculateDirectorySize(directory);

        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    deleteDirectory(file);
                } else {
                    file.delete();
                }
            }
        }

        directory.delete();
        return deletedSize;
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

    /**
     * 缓存条目
     */
    private static class CacheEntry {
        private final File directory;
        private final long size;
        private final long lastModified;

        public CacheEntry(File directory, long size, long lastModified) {
            this.directory = directory;
            this.size = size;
            this.lastModified = lastModified;
        }

        public File getDirectory() {
            return directory;
        }

        public long getSize() {
            return size;
        }

        public long getLastModified() {
            return lastModified;
        }
    }
}
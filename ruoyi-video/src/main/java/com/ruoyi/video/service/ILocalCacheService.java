package com.ruoyi.video.service;

import java.io.File;
import java.util.List;

/**
 * 本地缓存服务接口
 *
 * 用于管理本地磁盘缓存，实现 LRU 清理策略
 *
 * @author ruoyi
 */
public interface ILocalCacheService {

    /**
     * 获取缓存目录路径
     */
    String getCachePath();

    /**
     * 获取缓存目录
     */
    File getCacheDirectory();

    /**
     * 创建临时文件
     * @param prefix 文件前缀
     * @param suffix 文件后缀
     * @return 临时文件
     */
    File createTempFile(String prefix, String suffix);

    /**
     * 获取或创建视频缓存目录
     * @param videoId 视频ID
     * @return 缓存目录
     */
    File getOrCreateVideoCacheDir(Long videoId);

    /**
     * 获取缓存目录大小
     * @return 字节数
     */
    long getCacheSize();

    /**
     * 获取可用空间
     * @return 字节数
     */
    long getAvailableSpace();

    /**
     * 执行 LRU 清理策略
     * @param excludeFile 排除的文件路径（当前正在处理的文件）
     */
    void enforceCacheLimit(String excludeFile);

    /**
     * 清理僵尸文件（超过指定时间未完成的上传）
     */
    void cleanupZombieFiles();

    /**
     * 删除视频缓存
     * @param videoId 视频ID
     */
    void deleteVideoCache(Long videoId);

    /**
     * 获取缓存状态
     */
    CacheStatus getCacheStatus();

    /**
     * 缓存状态信息
     */
    class CacheStatus {
        private long totalSize;
        private long maxSize;
        private long availableSpace;
        private int fileCount;
        private double usagePercent;

        public CacheStatus() {}

        public CacheStatus(long totalSize, long maxSize, long availableSpace, int fileCount) {
            this.totalSize = totalSize;
            this.maxSize = maxSize;
            this.availableSpace = availableSpace;
            this.fileCount = fileCount;
            this.usagePercent = maxSize > 0 ? (totalSize * 100.0 / maxSize) : 0;
        }

        public long getTotalSize() {
            return totalSize;
        }

        public void setTotalSize(long totalSize) {
            this.totalSize = totalSize;
        }

        public long getMaxSize() {
            return maxSize;
        }

        public void setMaxSize(long maxSize) {
            this.maxSize = maxSize;
        }

        public long getAvailableSpace() {
            return availableSpace;
        }

        public void setAvailableSpace(long availableSpace) {
            this.availableSpace = availableSpace;
        }

        public int getFileCount() {
            return fileCount;
        }

        public void setFileCount(int fileCount) {
            this.fileCount = fileCount;
        }

        public double getUsagePercent() {
            return usagePercent;
        }

        public void setUsagePercent(double usagePercent) {
            this.usagePercent = usagePercent;
        }
    }
}
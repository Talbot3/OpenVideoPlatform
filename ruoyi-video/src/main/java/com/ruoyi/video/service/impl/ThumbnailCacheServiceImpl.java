package com.ruoyi.video.service.impl;

import com.ruoyi.video.service.IThumbnailCacheService;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Comparator;

/**
 * 缩略图本地磁盘缓存服务
 * 基于文件 lastModified 实现 LRU 策略
 */
@Service
public class ThumbnailCacheServiceImpl implements IThumbnailCacheService {

    private static final Logger log = LoggerFactory.getLogger(ThumbnailCacheServiceImpl.class);

    @Value("${cache.thumbnail.path:/data/cache/thumbnails}")
    private String cachePath;

    @Value("${cache.thumbnail.max-size-mb:1024}")
    private long maxSizeMb;

    @Value("${cache.thumbnail.max-age-days:30}")
    private int maxAgeDays;

    private static final String FILE_EXTENSION = ".jpg";

    @Override
    public File get(String key) {
        ensureCacheDirExists();
        File file = new File(cachePath, key + FILE_EXTENSION);
        if (file.exists() && file.isFile()) {
            // 更新访问时间，实现 LRU 中的 "Recent Use"
            file.setLastModified(System.currentTimeMillis());
            log.debug("缓存命中: {}", key);
            return file;
        }
        log.debug("缓存未命中: {}", key);
        return null;
    }

    @Override
    public void put(String key, InputStream input) throws IOException {
        ensureCacheDirExists();
        File file = new File(cachePath, key + FILE_EXTENSION);
        FileUtils.copyInputStreamToFile(input, file);
        log.info("缓存写入: {}, 大小: {} bytes", key, file.length());
    }

    @Override
    public void put(String key, byte[] data) throws IOException {
        ensureCacheDirExists();
        File file = new File(cachePath, key + FILE_EXTENSION);
        FileUtils.writeByteArrayToFile(file, data);
        log.info("缓存写入: {}, 大小: {} bytes", key, file.length());
    }

    @Override
    public boolean exists(String key) {
        File file = new File(cachePath, key + FILE_EXTENSION);
        return file.exists() && file.isFile();
    }

    @Override
    public void cleanup() {
        File cacheDir = new File(cachePath);
        if (!cacheDir.exists() || !cacheDir.isDirectory()) {
            log.warn("缓存目录不存在: {}", cachePath);
            return;
        }

        File[] files = cacheDir.listFiles((dir, name) -> name.endsWith(FILE_EXTENSION));
        if (files == null || files.length == 0) {
            log.info("缓存目录为空，无需清理");
            return;
        }

        // 计算当前总大小
        long totalSize = Arrays.stream(files).mapToLong(File::length).sum();
        long maxBytes = maxSizeMb * 1024 * 1024;

        log.info("缓存清理开始: 文件数={}, 总大小={}MB, 最大限制={}MB",
                files.length, totalSize / 1024 / 1024, maxSizeMb);

        // 按最后修改时间排序（最旧的在前）
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));

        int deletedCount = 0;
        long deletedSize = 0;

        for (File file : files) {
            boolean shouldDelete = false;
            long daysOld = (System.currentTimeMillis() - file.lastModified()) / (1000 * 60 * 60 * 24);

            // 策略1：超过最大年龄
            if (daysOld > maxAgeDays) {
                shouldDelete = true;
                log.debug("删除过期文件: {}, 已存在{}天", file.getName(), daysOld);
            }
            // 策略2：超过最大容量
            else if (totalSize > maxBytes) {
                shouldDelete = true;
                log.debug("删除旧文件以释放空间: {}, 大小{}bytes", file.getName(), file.length());
            }

            if (shouldDelete) {
                long fileSize = file.length();
                if (file.delete()) {
                    deletedCount++;
                    deletedSize += fileSize;
                    totalSize -= fileSize;
                }
            }
        }

        log.info("缓存清理完成: 删除{}个文件, 释放{}MB, 剩余{}个文件",
                deletedCount, deletedSize / 1024 / 1024, files.length - deletedCount);
    }

    @Override
    public String getCachePath() {
        return cachePath;
    }

    @Override
    public long getCacheSize() {
        File cacheDir = new File(cachePath);
        if (!cacheDir.exists() || !cacheDir.isDirectory()) {
            return 0;
        }
        return FileUtils.sizeOfDirectory(cacheDir);
    }

    private void ensureCacheDirExists() {
        File dir = new File(cachePath);
        if (!dir.exists()) {
            boolean created = dir.mkdirs();
            if (created) {
                log.info("创建缓存目录: {}", cachePath);
            } else {
                log.error("无法创建缓存目录: {}", cachePath);
            }
        }
    }
}

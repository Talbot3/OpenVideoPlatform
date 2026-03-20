package com.ruoyi.video.service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * 缩略图缓存服务接口
 */
public interface IThumbnailCacheService {

    /**
     * 获取缓存文件
     * @param key 缓存键
     * @return 缓存文件，不存在返回null
     */
    File get(String key);

    /**
     * 写入缓存（InputStream）
     * @param key 缓存键
     * @param input 输入流
     * @throws IOException IO异常
     */
    void put(String key, InputStream input) throws IOException;

    /**
     * 写入缓存（字节数组）
     * @param key 缓存键
     * @param data 字节数据
     * @throws IOException IO异常
     */
    void put(String key, byte[] data) throws IOException;

    /**
     * 检查缓存是否存在
     * @param key 缓存键
     * @return 是否存在
     */
    boolean exists(String key);

    /**
     * 清理缓存（LRU策略）
     */
    void cleanup();

    /**
     * 获取缓存路径
     * @return 缓存目录路径
     */
    String getCachePath();

    /**
     * 获取当前缓存大小
     * @return 字节数
     */
    long getCacheSize();
}

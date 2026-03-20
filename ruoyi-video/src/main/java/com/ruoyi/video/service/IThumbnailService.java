package com.ruoyi.video.service;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * 视频缩略图服务接口
 *
 * @author ruoyi
 */
public interface IThumbnailService {

    /**
     * 生成视频缩略图
     *
     * @param videoInputStream 视频输入流
     * @param outputStream 缩略图输出流
     * @param width 目标宽度
     * @param height 目标高度
     * @param frameTime 截取时间点（秒），null则取中间帧
     * @return 是否成功
     */
    boolean generateThumbnail(InputStream videoInputStream, OutputStream outputStream,
                              int width, int height, Double frameTime);

    /**
     * 生成视频缩略图（默认中间帧）
     *
     * @param videoInputStream 视频输入流
     * @param outputStream 缩略图输出流
     * @param width 目标宽度
     * @param height 目标高度
     * @return 是否成功
     */
    default boolean generateThumbnail(InputStream videoInputStream, OutputStream outputStream,
                                      int width, int height) {
        return generateThumbnail(videoInputStream, outputStream, width, height, null);
    }

    /**
     * 生成视频缩略图并上传到OSS
     *
     * @param ossKey 视频OSS键
     * @param thumbnailKey 缩略图OSS键
     * @param width 目标宽度
     * @param height 目标高度
     * @return 缩略图URL，失败返回null
     */
    String generateAndUploadThumbnail(String ossKey, String thumbnailKey, int width, int height);

    /**
     * 获取缩略图尺寸配置
     *
     * @return 默认宽度
     */
    default int getDefaultWidth() {
        return 128;
    }

    /**
     * 获取缩略图尺寸配置
     *
     * @return 默认高度
     */
    default int getDefaultHeight() {
        return 128;
    }
}

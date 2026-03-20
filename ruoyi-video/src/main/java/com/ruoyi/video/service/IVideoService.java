package com.ruoyi.video.service;

import com.ruoyi.video.domain.Video;

import java.util.List;

/**
 * 视频服务接口
 *
 * @author ruoyi
 */
public interface IVideoService {

    /**
     * 查询视频详情
     */
    Video selectVideoById(Long id);

    /**
     * 查询视频列表
     */
    List<Video> selectVideoList(Video video);

    /**
     * 查询用户的视频列表
     */
    List<Video> selectUserVideos(Long userId);

    /**
     * 从已存在的 OSS 文件创建视频记录（秒传功能）
     * 当 OSS 中已存在相同 MD5 的文件时使用
     *
     * @param userId 用户ID
     * @param title 标题
     * @param description 描述
     * @param fileSize 文件大小
     * @param fileType 文件类型
     * @param fileMd5 文件MD5
     * @param ossKey OSS中的文件路径
     * @return 创建的视频对象
     */
    Video createVideoFromExistingOss(Long userId, String title, String description,
                                     Long fileSize, String fileType, String fileMd5, String ossKey);

    /**
     * 初始化上传
     *
     * @param userId 用户ID
     * @param title 标题
     * @param description 描述
     * @param fileSize 文件大小
     * @param fileType 文件类型
     * @param fileMd5 文件MD5
     * @return 视频对象(含uploadId和ossKey)
     */
    Video initUpload(Long userId, String title, String description, Long fileSize, String fileType, String fileMd5);

    /**
     * 根据MD5查找已完成的视频（秒传功能）
     */
    Video findByFileMd5(String fileMd5);

    /**
     * 查找用户未完成的相同MD5上传（断点续传）
     */
    Video findUploadingByFileMd5(String fileMd5, Long userId);

    /**
     * 添加用户对视频的所有权（文件去重共享）
     */
    void addUserOwnership(Long videoId, Long userId);

    /**
     * 确认分片上传
     *
     * @param videoId 视频ID
     * @param uploadId 上传ID
     * @param parts 分片ETag列表
     * @return 是否成功
     */
    boolean completeUpload(Long videoId, String uploadId, List<IOssService.PartETag> parts);

    /**
     * 取消上传
     */
    void abortUpload(Long videoId, String uploadId);

    /**
     * 更新视频信息
     */
    int updateVideo(Video video);

    /**
     * 删除视频(软删除)
     */
    int deleteVideo(Long id, Long userId);

    /**
     * 获取视频播放预签名URL
     */
    String getPlayUrl(Long videoId);

    /**
     * 获取视频缩略图URL
     */
    String getThumbnailUrl(Long videoId);

    /**
     * 刷新视频缩略图URL（重新生成预签名URL）
     */
    String refreshThumbnailUrl(Long videoId);

    /**
     * 检查用户是否有权限访问视频
     */
    boolean canAccess(Long videoId, Long userId, String role);

    /**
     * 插入视频记录（用于同步孤儿文件）
     */
    int insertVideo(Video video);
}
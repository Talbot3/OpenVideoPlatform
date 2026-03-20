package com.ruoyi.video.task;

import com.ruoyi.video.domain.Video;
import com.ruoyi.video.service.IOssService;
import com.ruoyi.video.service.IVideoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 视频数据同步定时任务
 * 定时检查 OSS 和数据库的一致性
 *
 * @author ruoyi
 */
@Component
public class VideoSyncTask {

    private static final Logger log = LoggerFactory.getLogger(VideoSyncTask.class);

    @Autowired
    private IOssService ossService;

    @Autowired
    private IVideoService videoService;

    /**
     * 每天凌晨 2 点执行同步任务
     * 检查 OSS 中存在但数据库中无记录的文件
     */
    @Scheduled(cron = "0 0 2 * * ?")
    public void syncOssWithDatabase() {
        log.info("开始执行视频数据同步任务...");

        try {
            // 1. 获取数据库中所有有效的 OSS key
            List<Video> allVideos = videoService.selectVideoList(new Video());
            Set<String> dbOssKeys = new HashSet<>();
            Set<String> dbThumbnailKeys = new HashSet<>();

            for (Video video : allVideos) {
                if (video.getOssKey() != null && !video.getOssKey().isEmpty()) {
                    dbOssKeys.add(video.getOssKey());
                }
                if (video.getThumbnailKey() != null && !video.getThumbnailKey().isEmpty()) {
                    dbThumbnailKeys.add(video.getThumbnailKey());
                }
            }

            log.info("数据库中共有 {} 个视频文件，{} 个缩略图文件",
                    dbOssKeys.size(), dbThumbnailKeys.size());

            // 2. 获取 OSS 中所有视频相关对象
            List<String> ossVideoKeys = ossService.listObjects("videos/");
            List<String> ossThumbnailKeys = ossService.listObjects("thumbnails/");

            log.info("OSS 中共有 {} 个视频文件，{} 个缩略图文件",
                    ossVideoKeys.size(), ossThumbnailKeys.size());

            // 3. 找出孤儿文件（OSS 中存在但数据库中不存在）
            List<String> orphanVideoKeys = new ArrayList<>();
            List<String> orphanThumbnailKeys = new ArrayList<>();

            for (String ossKey : ossVideoKeys) {
                if (!dbOssKeys.contains(ossKey)) {
                    orphanVideoKeys.add(ossKey);
                }
            }

            for (String ossKey : ossThumbnailKeys) {
                if (!dbThumbnailKeys.contains(ossKey)) {
                    orphanThumbnailKeys.add(ossKey);
                }
            }

            // 4. 处理孤儿文件
            if (!orphanVideoKeys.isEmpty()) {
                log.warn("发现 {} 个孤儿视频文件: {}", orphanVideoKeys.size(), orphanVideoKeys);
                processOrphanVideos(orphanVideoKeys);
            }

            if (!orphanThumbnailKeys.isEmpty()) {
                log.warn("发现 {} 个孤儿缩略图文件: {}", orphanThumbnailKeys.size(), orphanThumbnailKeys);
                processOrphanThumbnails(orphanThumbnailKeys);
            }

            // 5. 检查数据库中标记为已完成但 OSS 中不存在的记录
            List<Video> missingInOss = new ArrayList<>();
            for (Video video : allVideos) {
                if (video.getStatus() == 1 && video.getOssKey() != null) {
                    if (!ossService.objectExists(video.getOssKey())) {
                        missingInOss.add(video);
                    }
                }
            }

            if (!missingInOss.isEmpty()) {
                log.error("发现 {} 个视频在数据库中标记为完成但在 OSS 中不存在", missingInOss.size());
                for (Video video : missingInOss) {
                    log.error("视频 ID: {}, OSS Key: {}, 标题: {}",
                            video.getId(), video.getOssKey(), video.getTitle());
                }
            }

            log.info("视频数据同步任务执行完成");

        } catch (Exception e) {
            log.error("视频数据同步任务执行失败: {}", e.getMessage(), e);
        }
    }

    /**
     * 处理孤儿视频文件
     * 同步到数据库，默认所有者为 admin (userId = 1)
     */
    private void processOrphanVideos(List<String> orphanKeys) {
        // 默认管理员用户 ID
        Long adminUserId = 1L;

        for (String ossKey : orphanKeys) {
            try {
                // 获取 OSS 对象元数据
                Map<String, Object> metadata = ossService.getObjectMetadata(ossKey);
                if (metadata == null) {
                    log.warn("无法获取 OSS 对象元数据: {}", ossKey);
                    continue;
                }

                Long contentLength = (Long) metadata.get("contentLength");
                String contentType = (String) metadata.get("contentType");
                Date lastModified = (Date) metadata.get("lastModified");

                // 创建视频记录
                Video video = new Video();
                video.setTitle("孤儿文件_" + extractFileName(ossKey));
                video.setDescription("此文件由定时任务从 OSS 同步创建，原始上传信息已丢失");
                video.setOssKey(ossKey);
                video.setOssBucket(ossKey); // 复用字段存储完整路径
                video.setFileSize(contentLength != null ? contentLength : 0L);
                video.setFileType(contentType);
                video.setStatus(1); // 标记为已完成
                video.setUploadUserId(adminUserId);
                video.setCreatedAt(lastModified != null ? lastModified : new Date());
                video.setUpdatedAt(new Date());
                video.setDeleted(0);
                video.setFileMd5(extractEtag(metadata.get("etag")));

                videoService.insertVideo(video);
                log.info("已同步孤儿文件到数据库: {}, 视频 ID: {}", ossKey, video.getId());

            } catch (Exception e) {
                log.error("处理孤儿视频文件失败: {}", ossKey, e);
            }
        }
    }

    /**
     * 处理孤儿缩略图文件
     * 尝试找到对应的视频记录，如果找不到则删除
     */
    private void processOrphanThumbnails(List<String> orphanKeys) {
        for (String ossKey : orphanKeys) {
            try {
                // 尝试从缩略图 key 中提取原视频信息
                // 缩略图 key 格式: thumbnails/{videoId}.jpg
                String videoIdStr = extractVideoIdFromThumbnail(ossKey);
                if (videoIdStr != null) {
                    try {
                        Long videoId = Long.parseLong(videoIdStr);
                        Video video = videoService.selectVideoById(videoId);
                        if (video != null) {
                            // 更新视频记录的缩略图信息
                            video.setThumbnailKey(ossKey);
                            video.setThumbnailUrl(ossKey); // 会被自动替换为预签名 URL
                            videoService.updateVideo(video);
                            log.info("已更新视频 {} 的缩略图信息: {}", videoId, ossKey);
                            continue;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }

                // 如果找不到对应的视频，删除孤儿缩略图
                log.warn("删除孤儿缩略图文件: {}", ossKey);
                ossService.deleteObject(ossKey);

            } catch (Exception e) {
                log.error("处理孤儿缩略图文件失败: {}", ossKey, e);
            }
        }
    }

    /**
     * 从 OSS key 中提取文件名
     */
    private String extractFileName(String ossKey) {
        if (ossKey == null || ossKey.isEmpty()) {
            return "unknown";
        }
        int lastSlash = ossKey.lastIndexOf('/');
        return lastSlash >= 0 ? ossKey.substring(lastSlash + 1) : ossKey;
    }

    /**
     * 从 ETag 中提取 MD5（去掉引号）
     */
    private String extractEtag(Object etag) {
        if (etag == null) {
            return null;
        }
        String etagStr = etag.toString();
        // ETag 通常被双引号包围，如 "d41d8cd98f00b204e9800998ecf8427e"
        return etagStr.replace("\"", "");
    }

    /**
     * 从缩略图 key 中提取视频 ID
     * 格式: thumbnails/{videoId}.jpg
     */
    private String extractVideoIdFromThumbnail(String thumbnailKey) {
        if (thumbnailKey == null || !thumbnailKey.startsWith("thumbnails/")) {
            return null;
        }
        String fileName = thumbnailKey.substring("thumbnails/".length());
        int dotIndex = fileName.lastIndexOf('.');
        return dotIndex > 0 ? fileName.substring(0, dotIndex) : fileName;
    }
}

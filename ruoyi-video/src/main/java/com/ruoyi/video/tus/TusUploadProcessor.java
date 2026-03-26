package com.ruoyi.video.tus;

import com.aliyun.oss.OSS;
import com.ruoyi.video.config.OssConfig;
import com.ruoyi.video.service.IVideoService;
import com.ruoyi.video.service.IOssService;
import com.ruoyi.video.service.IStorageQuotaService;
import com.ruoyi.video.domain.Video;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;

/**
 * Tus 上传完成后的异步处理服务
 */
@Service
public class TusUploadProcessor {

    private static final Logger log = LoggerFactory.getLogger(TusUploadProcessor.class);

    @Autowired
    private TusStorageService storageService;

    @Autowired
    private OSS ossClient;

    @Autowired
    private OssConfig ossConfig;

    @Autowired
    private IVideoService videoService;

    @Autowired
    private IOssService ossService;

    @Autowired
    private IStorageQuotaService storageQuotaService;

    /**
     * 异步处理完成的上传
     * 上传到 OSS、创建视频记录、生成缩略图、清理临时文件
     *
     * 优化功能：
     * 1. 秒传 - MD5 已存在时直接创建记录，不上传 OSS
     * 2. OSS 唯一性 - 相同 MD5 文件只存储一份
     * 3. 存储配额检查 - 检查用户配额
     */
    @Async
    public void processCompletedUploadAsync(TusUploadInfo info, Long userId) {
        String uploadId = info.getId();
        try {
            log.info("[异步] 开始处理上传: id={}, size={}", uploadId, info.getOffset());

            // 从元数据获取文件信息
            String fileName = info.getMetadata().getOrDefault("filename", "unknown");
            String fileType = info.getMetadata().getOrDefault("filetype", "video/mp4");
            String title = info.getMetadata().getOrDefault("title", fileName.replaceAll("\\.[^.]+$", ""));
            String description = info.getMetadata().getOrDefault("description", "");

            log.info("[异步] 元数据: filename={}, filetype={}, title={}", fileName, fileType, title);

            // 检查用户存储配额
            if (userId != null && !storageQuotaService.hasQuota(userId, info.getOffset())) {
                log.warn("[异步] 用户存储配额不足: userId={}, required={}", userId, info.getOffset());
                storageService.delete(uploadId);
                return;
            }

            // 计算 MD5
            String fileMd5;
            try (InputStream is = storageService.getBytes(uploadId)) {
                MessageDigest md = MessageDigest.getInstance("MD5");
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = is.read(buffer)) != -1) {
                    md.update(buffer, 0, bytesRead);
                }
                byte[] digest = md.digest();
                StringBuilder sb = new StringBuilder();
                for (byte b : digest) {
                    sb.append(String.format("%02x", b));
                }
                fileMd5 = sb.toString();
            }
            log.info("[异步] 文件 MD5: {}", fileMd5);

            // OSS 对象键使用 MD5（确保 OSS 文件唯一性）
            String ossKey = fileMd5;

            // 秒传检查：检查数据库中是否存在相同 MD5 且已完成的文件
            Video existingVideo = videoService.findByFileMd5(fileMd5);
            if (existingVideo != null && existingVideo.getStatus() == 1) {
                log.info("[异步] 秒传: MD5 已存在，videoId={}", existingVideo.getId());

                // 为用户添加所有权
                if (userId != null) {
                    videoService.addUserOwnership(existingVideo.getId(), userId);
                    log.info("[异步] 已为用户添加视频所有权: userId={}, videoId={}", userId, existingVideo.getId());
                }

                // 清理临时文件
                storageService.delete(uploadId);
                log.info("[异步] 秒传完成，临时文件已清理: id={}", uploadId);
                return;
            }

            // 检查 OSS 中是否已存在该文件（但数据库中无记录）
            if (ossService.objectExists(ossKey)) {
                log.info("[异步] OSS 中已存在相同 MD5 的文件: {}, 复用已有对象", ossKey);

                // 直接从现有 OSS 文件创建视频记录
                if (userId != null) {
                    Video video = videoService.createVideoFromExistingOss(
                        userId,
                        title,
                        description,
                        info.getOffset(),
                        fileType,
                        fileMd5,
                        ossKey
                    );
                    log.info("[异步] 从现有 OSS 文件创建视频记录成功: videoId={}", video.getId());
                } else {
                    log.warn("[异步] 用户ID为空，跳过创建视频记录");
                }

                // 清理临时文件
                storageService.delete(uploadId);
                log.info("[异步] 复用 OSS 文件完成，临时文件已清理: id={}", uploadId);
                return;
            }

            // 上传到 OSS（文件不存在，需要上传）
            Path dataFile = storageService.getDataFile(uploadId);
            log.info("[异步] 开始上传到 OSS: ossKey={}", ossKey);
            ossClient.putObject(ossConfig.getBucketName(), ossKey, dataFile.toFile());
            log.info("[异步] OSS 上传完成: ossKey={}", ossKey);

            // 更新用户存储使用量
            if (userId != null) {
                storageQuotaService.addUsedStorage(userId, info.getOffset());
                log.info("[异步] 已更新用户存储使用量: userId={}, bytes={}", userId, info.getOffset());
            }

            // 创建视频记录
            if (userId != null) {
                Video video = videoService.createVideoFromExistingOss(
                    userId,
                    title,
                    description,
                    info.getOffset(),
                    fileType,
                    fileMd5,
                    ossKey
                );
                log.info("[异步] 视频记录创建成功: videoId={}", video.getId());
            } else {
                log.warn("[异步] 用户ID为空，跳过创建视频记录");
            }

            // 清理临时文件
            storageService.delete(uploadId);
            log.info("[异步] 处理完成，临时文件已清理: id={}", uploadId);

        } catch (Exception e) {
            log.error("[异步] 处理上传失败: id={}, error={}", uploadId, e.getMessage(), e);
        }
    }
}
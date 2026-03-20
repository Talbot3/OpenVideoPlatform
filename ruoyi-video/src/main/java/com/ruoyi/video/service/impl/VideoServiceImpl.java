package com.ruoyi.video.service.impl;

import com.ruoyi.video.domain.UploadChunk;
import com.ruoyi.video.domain.UserStorage;
import com.ruoyi.video.domain.Video;
import com.ruoyi.video.mapper.UploadChunkMapper;
import com.ruoyi.video.mapper.UserStorageMapper;
import com.ruoyi.video.mapper.VideoMapper;
import com.ruoyi.video.service.IOssService;
import com.ruoyi.video.service.IStorageQuotaService;
import com.ruoyi.video.service.IThumbnailService;
import com.ruoyi.video.service.IVideoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ruoyi.video.event.VideoUploadCompleteEvent;
import org.springframework.context.ApplicationEventPublisher;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.net.URL;

/**
 * 视频服务实现
 *
 * @author ruoyi
 */
@Service
public class VideoServiceImpl implements IVideoService {

    private static final Logger log = LoggerFactory.getLogger(VideoServiceImpl.class);

    @Autowired
    private VideoMapper videoMapper;

    @Autowired
    private UploadChunkMapper uploadChunkMapper;

    @Autowired
    private UserStorageMapper userStorageMapper;

    @Autowired
    private IOssService ossService;

    @Autowired
    private IStorageQuotaService storageQuotaService;

    @Autowired
    private IThumbnailService thumbnailService;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Override
    public Video selectVideoById(Long id) {
        Video video = videoMapper.selectVideoById(id);
        if (video != null && Integer.valueOf(1).equals(video.getDeleted())) {
            return null;
        }
        return video;
    }

    @Override
    public List<Video> selectVideoList(Video video) {
        return videoMapper.selectVideoList(video);
    }

    @Override
    public List<Video> selectUserVideos(Long userId) {
        return videoMapper.selectVideoListByUserId(userId);
    }

    @Override
    public Video findByFileMd5(String fileMd5) {
        if (fileMd5 == null || fileMd5.isEmpty()) {
            return null;
        }
        return videoMapper.selectByFileMd5(fileMd5);
    }

    @Override
    public Video findUploadingByFileMd5(String fileMd5, Long userId) {
        if (fileMd5 == null || fileMd5.isEmpty()) {
            return null;
        }
        return videoMapper.selectUploadingByFileMd5(fileMd5, userId);
    }

    @Override
    @Transactional
    public void addUserOwnership(Long videoId, Long userId) {
        Video originalVideo = selectVideoById(videoId);
        if (originalVideo == null) {
            return;
        }

        // 检查用户是否已经有这个视频的所有权
        List<Video> userVideos = videoMapper.selectVideoListByUserId(userId);
        boolean alreadyOwned = userVideos.stream()
                .anyMatch(v -> v.getOriginalVideoId() != null && v.getOriginalVideoId().equals(videoId));

        if (alreadyOwned) {
            log.info("用户 {} 已经拥有视频 {} 的所有权", userId, videoId);
            return;
        }

        // 创建一个新的视频记录，指向同一个文件
        Video sharedVideo = new Video();
        sharedVideo.setTitle(originalVideo.getTitle());
        sharedVideo.setDescription(originalVideo.getDescription());
        sharedVideo.setFileSize(originalVideo.getFileSize());
        sharedVideo.setFileType(originalVideo.getFileType());
        sharedVideo.setOssKey(originalVideo.getOssKey());
        sharedVideo.setOssBucket(originalVideo.getOssBucket());
        sharedVideo.setStatus(1); // 已完成
        sharedVideo.setUploadUserId(userId);
        sharedVideo.setCreatedAt(new Date());
        sharedVideo.setUpdatedAt(new Date());
        sharedVideo.setDeleted(0);
        sharedVideo.setFileMd5(originalVideo.getFileMd5());
        sharedVideo.setIsShared(1);
        sharedVideo.setOriginalVideoId(videoId);
        sharedVideo.setThumbnailKey(originalVideo.getThumbnailKey());
        sharedVideo.setThumbnailUrl(originalVideo.getThumbnailUrl());

        videoMapper.insertVideo(sharedVideo);

        // 增加用户的存储使用量
        storageQuotaService.addUsedStorage(userId, originalVideo.getFileSize());

        log.info("已添加用户 {} 对视频 {} 的所有权", userId, videoId);
    }

    @Override
    @Transactional
    public Video createVideoFromExistingOss(Long userId, String title, String description,
                                            Long fileSize, String fileType, String fileMd5, String ossKey) {
        if (!storageQuotaService.hasQuota(userId, fileSize)) {
            throw new RuntimeException("存储配额不足");
        }

        // 创建视频记录，关联到已存在的 OSS 文件
        Video video = new Video();
        video.setTitle(title != null ? title : "视频_" + fileMd5.substring(0, 8));
        video.setDescription(description);
        video.setFileSize(fileSize);
        video.setFileType(fileType);
        video.setFileMd5(fileMd5);
        video.setOssKey(ossKey);
        video.setStatus(1); // 已完成
        video.setUploadUserId(userId);
        video.setCreatedAt(new Date());
        video.setUpdatedAt(new Date());
        video.setDeleted(0);
        video.setIsShared(0);

        videoMapper.insertVideo(video);

        // 增加用户的存储使用量
        storageQuotaService.addUsedStorage(userId, fileSize);

        log.info("从现有 OSS 文件创建视频记录成功: videoId={}, ossKey={}", video.getId(), ossKey);

        // 异步尝试生成缩略图
        generateThumbnailAsync(video);

        return video;
    }

    @Override
    @Transactional
    public Video initUpload(Long userId, String title, String description, Long fileSize, String fileType, String fileMd5) {
        if (!storageQuotaService.hasQuota(userId, fileSize)) {
            throw new RuntimeException("存储配额不足");
        }

        // 使用扁平化路径：以 MD5 作为文件名
        String ossKey = generateOssKey(fileMd5);
        String uploadId = ossService.initMultipartUpload(ossKey);

        Video video = new Video();
        video.setTitle(title);
        video.setDescription(description);
        video.setFileSize(fileSize);
        video.setFileType(fileType);
        video.setFileMd5(fileMd5);
        video.setOssKey(ossKey);
        video.setStatus(0);
        video.setUploadUserId(userId);
        video.setCreatedAt(new Date());
        video.setDeleted(0);
        video.setIsShared(0);

        videoMapper.insertVideo(video);

        // 保存uploadId到数据库
        UploadChunk chunk = new UploadChunk();
        chunk.setUploadId(uploadId);
        chunk.setVideoId(video.getId());
        chunk.setChunkIndex(0);
        chunk.setUploaded(0);
        chunk.setCreatedAt(new Date());
        uploadChunkMapper.insertUploadChunk(chunk);

        // 将uploadId返回给前端（通过ossBucket字段临时存储）
        video.setOssBucket(uploadId);

        return video;
    }

    @Override
    @Transactional
    public boolean completeUpload(Long videoId, String uploadId, List<IOssService.PartETag> parts) {
        Video video = selectVideoById(videoId);
        if (video == null) {
            throw new RuntimeException("视频不存在");
        }

        boolean success = ossService.completeMultipartUpload(video.getOssKey(), uploadId, parts);
        if (!success) {
            throw new RuntimeException("完成上传失败");
        }

        video.setStatus(1);
        video.setUpdatedAt(new Date());
        videoMapper.updateVideo(video);

        storageQuotaService.addUsedStorage(video.getUploadUserId(), video.getFileSize());
        uploadChunkMapper.deleteByUploadId(uploadId);

        // 发布视频上传完成事件，异步生成缩略图
        eventPublisher.publishEvent(new VideoUploadCompleteEvent(
                this, videoId, video.getOssKey(), video.getTitle()
        ));

        return true;
    }

    /**
     * 异步生成缩略图
     */
    private void generateThumbnailAsync(Video video) {
        new Thread(() -> {
            try {
                String thumbnailKey = video.getOssKey() + "_thumb.jpg";
                String thumbnailUrl = thumbnailService.generateAndUploadThumbnail(
                        video.getOssKey(),
                        thumbnailKey,
                        thumbnailService.getDefaultWidth(),
                        thumbnailService.getDefaultHeight()
                );

                if (thumbnailUrl != null) {
                    video.setThumbnailKey(thumbnailKey);
                    video.setThumbnailUrl(thumbnailUrl);
                    videoMapper.updateVideo(video);
                    log.info("视频 {} 缩略图生成成功", video.getId());
                }
            } catch (Exception e) {
                log.error("生成缩略图失败: {}", e.getMessage(), e);
            }
        }).start();
    }

    @Override
    @Transactional
    public void abortUpload(Long videoId, String uploadId) {
        Video video = selectVideoById(videoId);
        if (video == null) {
            return;
        }

        // 如果 uploadId 不为空，取消OSS上的分片上传
        if (uploadId != null && !uploadId.isEmpty()) {
            try {
                ossService.abortMultipartUpload(video.getOssKey(), uploadId);
            } catch (Exception e) {
                log.warn("取消OSS分片上传失败，可能已过期或不存在: {}", uploadId);
            }
            uploadChunkMapper.deleteByUploadId(uploadId);
        }

        // 删除数据库记录
        videoMapper.deleteVideoById(videoId);

        log.info("已取消上传，清理视频ID: {}, uploadId: {}", videoId, uploadId);
    }

    @Override
    public int updateVideo(Video video) {
        video.setUpdatedAt(new Date());
        return videoMapper.updateVideo(video);
    }

    @Override
    @Transactional
    public int deleteVideo(Long id, Long userId) {
        Video video = selectVideoById(id);
        if (video == null) {
            return 0;
        }

        if (!video.getUploadUserId().equals(userId)) {
            throw new RuntimeException("无权删除此视频");
        }

        // 如果是共享视频，只删除当前用户的记录
        if (video.getIsShared() == 1 && video.getOriginalVideoId() != null) {
            // 减少存储使用量
            storageQuotaService.reduceUsedStorage(userId, video.getFileSize());
            return videoMapper.deleteVideoById(id);
        }

        // 原始视频，进行软删除
        ossService.deleteObject(video.getOssKey());
        if (video.getThumbnailKey() != null) {
            ossService.deleteObject(video.getThumbnailKey());
        }
        storageQuotaService.reduceUsedStorage(video.getUploadUserId(), video.getFileSize());

        video.setDeleted(1);
        video.setUpdatedAt(new Date());
        return videoMapper.updateVideo(video);
    }

    @Override
    public String getPlayUrl(Long videoId) {
        Video video = selectVideoById(videoId);
        if (video == null || video.getStatus() != 1) {
            throw new RuntimeException("视频不存在或未完成上传");
        }
        URL url = ossService.getPresignedUrl(video.getOssKey());
        return url.toString();
    }

    @Override
    public String getThumbnailUrl(Long videoId) {
        Video video = selectVideoById(videoId);
        if (video == null || video.getStatus() != 1) {
            throw new RuntimeException("视频不存在或未完成上传");
        }

        // 如果只有缩略图key，生成新的预签名URL（数据库中的URL可能已过期）
        if (video.getThumbnailKey() != null) {
            URL url = ossService.getPresignedUrl(video.getThumbnailKey());
            return url.toString();
        }

        return null;
    }

    @Override
    public String refreshThumbnailUrl(Long videoId) {
        Video video = selectVideoById(videoId);
        if (video == null || video.getStatus() != 1) {
            throw new RuntimeException("视频不存在或未完成上传");
        }

        if (video.getThumbnailKey() == null) {
            throw new RuntimeException("视频缩略图尚未生成");
        }

        // 重新生成预签名URL
        URL url = ossService.getPresignedUrl(video.getThumbnailKey());
        String newUrl = url.toString();

        // 更新数据库中的URL
        video.setThumbnailUrl(newUrl);
        video.setUpdatedAt(new Date());
        videoMapper.updateVideo(video);

        log.info("视频 {} 缩略图URL已刷新", videoId);
        return newUrl;
    }

    @Override
    public boolean canAccess(Long videoId, Long userId, String role) {
        Video video = selectVideoById(videoId);
        if (video == null) {
            return false;
        }
        if ("admin".equals(role) || video.getUploadUserId().equals(userId)) {
            return true;
        }
        return video.getStatus() == 1;
    }

    @Override
    public int insertVideo(Video video) {
        return videoMapper.insertVideo(video);
    }

    /**
     * 生成扁平化的 OSS 路径，仅使用 MD5 作为文件名
     * 格式: {md5}
     */
    private String generateOssKey(String fileMd5) {
        return fileMd5;
    }
}

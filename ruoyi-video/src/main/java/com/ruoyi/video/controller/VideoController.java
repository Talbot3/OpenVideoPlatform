package com.ruoyi.video.controller;

import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.video.domain.Video;
import com.ruoyi.video.mapper.UploadChunkMapper;
import com.ruoyi.video.service.IThumbnailService;
import com.ruoyi.video.service.IOssService;
import com.ruoyi.video.service.IVideoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import com.ruoyi.video.service.IThumbnailCacheService;
import org.springframework.core.io.FileSystemResource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import java.io.File;

/**
 * 视频控制器
 *
 * @author ruoyi
 */
@RestController
@RequestMapping("/video/video")
public class VideoController extends BaseController {

    private static final Logger log = LoggerFactory.getLogger(VideoController.class);

    @Autowired
    private IVideoService videoService;

    @Autowired
    private IOssService ossService;

    @Autowired
    private IThumbnailService thumbnailService;

    @Autowired
    private IThumbnailCacheService thumbnailCacheService;

    @Autowired
    private UploadChunkMapper uploadChunkMapper;

    /**
     * 查询视频列表
     */
    @PreAuthorize("@ss.hasPermi('video:video:list')")
    @GetMapping("/list")
    public TableDataInfo list(Video video) {
        startPage();
        List<Video> list = videoService.selectVideoList(video);
        // 为每个视频生成缩略图 base64（128x128）
        for (Video v : list) {
            if (v.getStatus() == 1) {
                // 尝试使用 thumbnailKey 或构造 key
                String thumbKey = v.getThumbnailKey();
                if (thumbKey == null && v.getOssKey() != null) {
                    thumbKey = v.getOssKey() + "_thumb.jpg";
                }
                if (thumbKey != null) {
                    try {
                        byte[] thumbnailData = ossService.getObject(thumbKey);
                        String base64 = java.util.Base64.getEncoder().encodeToString(thumbnailData);
                        v.setThumbnailUrl("data:image/jpeg;base64," + base64);
                    } catch (Exception e) {
                        log.warn("获取缩略图失败: videoId={}", v.getId());
                    }
                }
            }
        }
        return getDataTable(list);
    }

    /**
     * 查询我的视频
     */
    @PreAuthorize("@ss.hasPermi('video:video:list')")
    @GetMapping("/mine")
    public AjaxResult mine(HttpServletRequest request) {
        Long userId = SecurityUtils.getUserId();
        List<Video> list = videoService.selectUserVideos(userId);
        // 为每个视频生成缩略图代理URL
        String baseUrl = request.getScheme() + "://" + request.getServerName() + ":" + request.getServerPort()
                + "/video/video/";
        for (Video v : list) {
            if (v.getStatus() == 1 && v.getThumbnailKey() != null) {
                v.setThumbnailUrl(baseUrl + v.getId() + "/thumbnail/proxy");
            }
        }
        return success(list);
    }

    /**
     * 获取视频详情
     */
    @PreAuthorize("@ss.hasPermi('video:video:query')")
    @GetMapping("/{id}")
    public AjaxResult detail(@PathVariable Long id, HttpServletRequest request) {
        Video video = videoService.selectVideoById(id);
        if (video == null) {
            return error("视频不存在");
        }

        if (video.getStatus() == 1) {
            // 使用后端代理URL，避免前端直接访问OSS
            // 通过 /prod-api/ 前缀访问，Nginx 会代理到后端
            String proxyUrl = "/prod-api/video/video/" + id + "/stream";

            // 返回缩略图 base64（128x128）
            String thumbnailBase64 = null;
            // 尝试使用 thumbnailKey 或构造 key
            String thumbKey = video.getThumbnailKey();
            if (thumbKey == null && video.getOssKey() != null) {
                thumbKey = video.getOssKey() + "_thumb.jpg";
            }
            if (thumbKey != null) {
                try {
                    byte[] thumbnailData = ossService.getObject(thumbKey);
                    thumbnailBase64 = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(thumbnailData);
                } catch (Exception e) {
                    log.warn("获取缩略图失败: {}", id);
                }
            }
            Map<String, Object> data = new HashMap<>();
            data.put("video", video);
            data.put("playUrl", proxyUrl);
            data.put("thumbnailUrl", thumbnailBase64);
            return success(data);
        }

        return success(video);
    }

    /**
     * 检查文件是否已存在（秒传功能）
     * 确保 OSS 中文件唯一性：相同 MD5 的文件只存储一份
     */
    @PreAuthorize("@ss.hasAnyRoles('admin,uploader') and @ss.hasPermi('video:video:upload')")
    @PostMapping("/upload/check")
    public AjaxResult checkFile(@RequestBody Map<String, Object> params) {
        Long userId = SecurityUtils.getUserId();
        String fileMd5 = (String) params.get("fileMd5");
        Long fileSize = params.get("fileSize") != null ? ((Number) params.get("fileSize")).longValue() : 0L;

        if (fileMd5 == null || fileMd5.isEmpty()) {
            return error("文件MD5不能为空");
        }

        // 1. 检查数据库中是否存在相同MD5且已完成的文件（秒传）
        Video existingVideo = videoService.findByFileMd5(fileMd5);

        if (existingVideo != null && existingVideo.getStatus() == 1) {
            // 文件已存在且上传完成，添加用户所有权
            videoService.addUserOwnership(existingVideo.getId(), userId);

            Map<String, Object> data = new HashMap<>();
            data.put("exists", true);
            data.put("videoId", existingVideo.getId());
            data.put("message", "文件已存在，已添加到您的视频库");
            return success(data);
        }

        // 2. 检查是否有未完成的上传（断点续传）
        Video uploadingVideo = videoService.findUploadingByFileMd5(fileMd5, userId);
        if (uploadingVideo != null) {
            // 从 UploadChunk 表中获取 uploadId
            List<com.ruoyi.video.domain.UploadChunk> chunks = uploadChunkMapper.selectUploadChunksByUploadId(
                    uploadingVideo.getId().toString());
            String uploadId = chunks.isEmpty() ? null : chunks.get(0).getUploadId();

            if (uploadId == null) {
                // 如果找不到 uploadId，可能是数据不一致，直接让用户重新上传
                log.warn("找不到视频 {} 的 uploadId，清理后重新上传", uploadingVideo.getId());
                videoService.abortUpload(uploadingVideo.getId(), null);
            } else {
                // 获取已上传的分片列表
                List<IOssService.PartETag> uploadedParts = ossService.listUploadedParts(
                        uploadingVideo.getOssKey(),
                        uploadId
                );

                Map<String, Object> data = new HashMap<>();
                data.put("exists", false);
                data.put("canResume", true);
                data.put("videoId", uploadingVideo.getId());
                data.put("uploadId", uploadId);
                data.put("ossKey", uploadingVideo.getOssKey());
                data.put("uploadedParts", uploadedParts);
                data.put("message", "发现未完成的上传，可以继续上传");
                return success(data);
            }
        }

        // 3. 检查 OSS 中是否已存在该文件（但数据库中无记录）
        // 为了 OSS 文件唯一性，尝试查找已存在的文件并复用
        String ossKey = findExistingOssKey(fileMd5);

        if (ossKey != null) {
            try {
                // OSS 中已存在该文件，直接在数据库中创建记录（秒传）
                log.info("发现 OSS 中已存在相同 MD5 的文件: {}, 执行秒传", ossKey);

                String fileType = (String) params.get("fileType");
                Video recoveredVideo = videoService.createVideoFromExistingOss(
                        userId,
                        (String) params.get("title"),
                        (String) params.get("description"),
                        fileSize,
                        fileType,
                        fileMd5,
                        ossKey
                );

                Map<String, Object> data = new HashMap<>();
                data.put("exists", true);
                data.put("videoId", recoveredVideo.getId());
                data.put("message", "文件已存在于存储中，已添加到您的视频库");
                return success(data);
            } catch (Exception e) {
                log.warn("从现有 OSS 文件创建视频记录失败: {}", ossKey, e);
            }
        }

        // 文件不存在，需要全新上传
        return success(Map.of("exists", false, "canResume", false));
    }

    /**
     * 查找 OSS 中是否已存在相同 MD5 的文件
     */
    private String findExistingOssKey(String fileMd5) {
        if (ossService.objectExists(fileMd5)) {
            return fileMd5;
        }
        return null;
    }

    /**
     * 初始化上传
     * 需要 uploader 或 admin 角色
     */
    @PreAuthorize("@ss.hasAnyRoles('admin,uploader') and @ss.hasPermi('video:video:upload')")
    @PostMapping("/upload/init")
    public AjaxResult initUpload(@RequestBody Map<String, Object> params) {
        Long userId = SecurityUtils.getUserId();

        String title = (String) params.get("title");
        String description = (String) params.get("description");
        Long fileSize = params.get("fileSize") != null ? ((Number) params.get("fileSize")).longValue() : 0L;
        String fileType = (String) params.get("fileType");
        String fileMd5 = (String) params.get("fileMd5");

        if (title == null || title.isEmpty()) {
            return error("标题不能为空");
        }
        if (fileSize <= 0) {
            return error("文件大小无效");
        }

        // 严格 MIME 类型校验
        if (!isValidVideoMimeType(fileType)) {
            return error("不支持的文件类型，仅支持: MP4, AVI, QuickTime(MOV), MKV");
        }

        try {
            Video video = videoService.initUpload(userId, title, description, fileSize, fileType, fileMd5);

            Map<String, Object> data = new HashMap<>();
            data.put("videoId", video.getId());
            data.put("uploadId", video.getOssBucket());
            data.put("ossKey", video.getOssKey());

            return AjaxResult.success("初始化成功", data);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    /**
     * 校验视频 MIME 类型
     */
    private boolean isValidVideoMimeType(String fileType) {
        if (fileType == null || fileType.isEmpty()) {
            return false;
        }
        // 允许的视频 MIME 类型白名单
        return switch (fileType.toLowerCase()) {
            case "video/mp4",
                 "video/avi",
                 "video/x-msvideo",
                 "video/quicktime",   // MOV
                 "video/x-matroska" -> true;  // MKV
            default -> false;
        };
    }

    /**
     * 获取已上传分片列表（断点续传）
     */
    @PreAuthorize("@ss.hasAnyRoles('admin,uploader') and @ss.hasPermi('video:video:upload')")
    @GetMapping("/upload/{videoId}/parts")
    public AjaxResult getUploadedParts(@PathVariable Long videoId) {
        Video video = videoService.selectVideoById(videoId);
        if (video == null) {
            return error("视频不存在");
        }

        Long userId = SecurityUtils.getUserId();
        if (!video.getUploadUserId().equals(userId) && !SecurityUtils.isAdmin()) {
            return error("无权限");
        }

        List<IOssService.PartETag> parts = ossService.listUploadedParts(
                video.getOssKey(),
                video.getOssBucket()
        );

        return success(parts);
    }

    /**
     * 服务器中转上传分片
     * 前端将分片上传到此接口，后端转发到OSS
     */
    @PreAuthorize("@ss.hasAnyRoles('admin,uploader') and @ss.hasPermi('video:video:upload')")
    @PutMapping("/upload/{videoId}/part")
    public AjaxResult uploadPart(@PathVariable Long videoId,
                                  @RequestParam String uploadId,
                                  @RequestParam int partNumber,
                                  @RequestBody byte[] data) {
        Video video = videoService.selectVideoById(videoId);
        if (video == null) {
            return error("视频不存在");
        }

        Long userId = SecurityUtils.getUserId();
        if (!video.getUploadUserId().equals(userId) && !SecurityUtils.isAdmin()) {
            return error("无权限");
        }

        if (data == null || data.length == 0) {
            return error("分片数据为空");
        }

        try {
            log.debug("接收到分片上传请求: videoId={}, partNumber={}, size={}", videoId, partNumber, data.length);

            // 使用服务器中转方式上传分片到OSS
            String etag = ossService.uploadPart(
                    video.getOssKey(), uploadId, partNumber, data);

            Map<String, Object> result = new HashMap<>();
            result.put("partNumber", partNumber);
            result.put("etag", etag);
            result.put("message", "分片上传成功");

            return success(result);
        } catch (Exception e) {
            log.error("上传分片失败: videoId={}, partNumber={}", videoId, partNumber, e);
            return error("上传分片失败: " + e.getMessage());
        }
    }

    /**
     * 完成上传
     */
    @PreAuthorize("@ss.hasAnyRoles('admin,uploader') and @ss.hasPermi('video:video:upload')")
    @PostMapping("/upload/{videoId}/complete")
    public AjaxResult completeUpload(@PathVariable Long videoId,
                                     @RequestBody Map<String, Object> params) {
        Video video = videoService.selectVideoById(videoId);
        if (video == null) {
            return error("视频不存在");
        }

        Long userId = SecurityUtils.getUserId();
        if (!video.getUploadUserId().equals(userId) && !SecurityUtils.isAdmin()) {
            return error("无权限");
        }

        String uploadId = (String) params.get("uploadId");
        List<Map<String, Object>> partsList = (List<Map<String, Object>>) params.get("parts");

        if (uploadId == null || partsList == null) {
            return error("参数错误");
        }

        List<IOssService.PartETag> parts = partsList.stream()
                .map(p -> new IOssService.PartETag(
                        ((Number) p.get("partNumber")).intValue(),
                        (String) p.get("etag")
                ))
                .toList();

        try {
            boolean success = videoService.completeUpload(videoId, uploadId, parts);
            if (success) {
                return success("上传完成");
            } else {
                return error("上传失败");
            }
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    /**
     * 取消上传
     */
    @PreAuthorize("@ss.hasAnyRoles('admin,uploader') and @ss.hasPermi('video:video:upload')")
    @DeleteMapping("/upload/{videoId}/abort")
    public AjaxResult abortUpload(@PathVariable Long videoId,
                                  @RequestParam String uploadId) {
        Video video = videoService.selectVideoById(videoId);
        if (video == null) {
            return error("视频不存在");
        }

        Long userId = SecurityUtils.getUserId();
        if (!video.getUploadUserId().equals(userId) && !SecurityUtils.isAdmin()) {
            return error("无权限");
        }

        videoService.abortUpload(videoId, uploadId);
        return success("已取消");
    }

    /**
     * 修改视频信息
     */
    @PreAuthorize("@ss.hasPermi('video:video:edit')")
    @PutMapping("/{id}")
    public AjaxResult update(@PathVariable Long id, @RequestBody Video video) {
        Video existing = videoService.selectVideoById(id);
        if (existing == null) {
            return error("视频不存在");
        }

        Long userId = SecurityUtils.getUserId();
        if (!existing.getUploadUserId().equals(userId) && !SecurityUtils.isAdmin()) {
            return error("无权限");
        }

        video.setId(id);
        videoService.updateVideo(video);
        return success("更新成功");
    }

    /**
     * 删除视频
     */
    @PreAuthorize("@ss.hasPermi('video:video:remove')")
    @DeleteMapping("/{id}")
    public AjaxResult delete(@PathVariable Long id) {
        Video video = videoService.selectVideoById(id);
        if (video == null) {
            return error("视频不存在");
        }

        Long userId = SecurityUtils.getUserId();

        try {
            videoService.deleteVideo(id, userId);
            return success("删除成功");
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    /**
     * 获取播放地址
     * 返回后端代理URL，前端通过后端代理访问OSS视频流
     */
    @PreAuthorize("@ss.hasPermi('video:video:play')")
    @GetMapping("/{id}/play")
    public AjaxResult getPlayUrl(@PathVariable Long id, HttpServletRequest request) {
        Video video = videoService.selectVideoById(id);
        if (video == null) {
            return error("视频不存在");
        }
        if (video.getStatus() != 1) {
            return error("视频未完成上传");
        }

        try {
            // 使用后端代理URL，避免前端直接访问OSS
            // 通过 /prod-api/ 前缀访问，Nginx 会代理到后端
            String proxyUrl = "/prod-api/video/video/" + id + "/stream";
            return success(proxyUrl);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    /**
     * 代理缩略图请求（带本地缓存）
     * 前端通过此接口获取缩略图，而不是直接访问OSS
     */
    @PreAuthorize("@ss.hasPermi('video:video:list')")
    @GetMapping("/{id}/thumbnail/proxy")
    public ResponseEntity<byte[]> getThumbnailProxy(@PathVariable Long id) {
        Video video = videoService.selectVideoById(id);
        if (video == null || video.getStatus() != 1 || video.getThumbnailKey() == null) {
            return ResponseEntity.notFound().build();
        }

        try {
            // 从OSS获取缩略图数据
            byte[] thumbnailData = ossService.getObject(video.getThumbnailKey());

            // 设置缓存头（1小时）
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.IMAGE_JPEG);
            headers.setCacheControl(CacheControl.maxAge(1, TimeUnit.HOURS));
            headers.setExpires(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1));

            return ResponseEntity.ok()
                    .headers(headers)
                    .body(thumbnailData);
        } catch (Exception e) {
            log.error("获取缩略图失败: videoId={}", id, e);
            return ResponseEntity.notFound().build();
        }
    }

    /**
     * 修复缩略图记录
     * 当OSS中有缩略图但数据库中没有记录时使用
     */
    @PreAuthorize("@ss.hasPermi('video:video:edit')")
    @PostMapping("/{id}/thumbnail/repair")
    public AjaxResult repairThumbnail(@PathVariable Long id) {
        Video video = videoService.selectVideoById(id);
        if (video == null) {
            return error("视频不存在");
        }
        if (video.getStatus() != 1) {
            return error("视频未完成上传");
        }

        // 如果已经有缩略图记录，直接返回
        if (video.getThumbnailKey() != null) {
            return success("缩略图记录已存在");
        }

        // 构造缩略图key
        String thumbnailKey = video.getOssKey() + "_thumb.jpg";

        // 检查OSS中是否存在缩略图
        if (!ossService.objectExists(thumbnailKey)) {
            // OSS中不存在，尝试生成
            log.info("OSS中不存在缩略图，尝试生成: {}", thumbnailKey);
            String thumbnailUrl = thumbnailService.generateAndUploadThumbnail(
                    video.getOssKey(),
                    thumbnailKey,
                    thumbnailService.getDefaultWidth(),
                    thumbnailService.getDefaultHeight()
            );
            if (thumbnailUrl == null) {
                return error("缩略图生成失败");
            }
        }

        // 更新数据库记录
        video.setThumbnailKey(thumbnailKey);
        video.setUpdatedAt(new Date());
        videoService.updateVideo(video);

        log.info("视频 {} 缩略图记录已修复", id);
        return success("缩略图记录修复成功");
    }

    /**
     * 获取缩略图（本地缓存 + OSS回源）
     * 使用本地磁盘缓存，基于LRU策略
     */
    @PreAuthorize("@ss.hasPermi('video:video:list')")
    @GetMapping("/{id}/thumbnail")
    public ResponseEntity<?> getThumbnail(@PathVariable Long id) {
        try {
            Video video = videoService.selectVideoById(id);
            if (video == null || video.getStatus() != 1) {
                return ResponseEntity.notFound().build();
            }

            // 构造缓存key
            String cacheKey = "thumb_" + id;

            // 1. 查本地缓存
            File cachedFile = thumbnailCacheService.get(cacheKey);
            if (cachedFile != null) {
                log.debug("缩略图缓存命中: videoId={}", id);
                return ResponseEntity.ok()
                        .contentType(MediaType.IMAGE_JPEG)
                        .header(HttpHeaders.CACHE_CONTROL, "max-age=86400")
                        .body(new FileSystemResource(cachedFile));
            }

            // 2. 本地未命中，从OSS拉取
            String thumbnailKey = video.getThumbnailKey();
            if (thumbnailKey == null && video.getOssKey() != null) {
                thumbnailKey = video.getOssKey() + "_thumb.jpg";
            }

            if (thumbnailKey == null) {
                return ResponseEntity.notFound().build();
            }

            // 从OSS获取缩略图
            byte[] thumbnailData = ossService.getObject(thumbnailKey);

            // 3. 写入本地缓存
            thumbnailCacheService.put(cacheKey, thumbnailData);

            // 4. 返回
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_JPEG)
                    .header(HttpHeaders.CACHE_CONTROL, "max-age=86400")
                    .body(thumbnailData);

        } catch (Exception e) {
            log.error("获取缩略图失败: videoId={}", id, e);
            return ResponseEntity.notFound().build();
        }
    }

    /**
     * 视频流代理接口（支持 Range 请求）
     * 前端通过此接口获取视频流，而不是直接访问 OSS
     */
    @GetMapping("/{id}/stream")
    public ResponseEntity<byte[]> streamVideo(
            @PathVariable Long id,
            @RequestHeader(value = "Range", required = false) String rangeHeader) {
        try {
            Video video = videoService.selectVideoById(id);
            if (video == null || video.getStatus() != 1) {
                return ResponseEntity.notFound().build();
            }

            String ossKey = video.getOssKey();
            if (ossKey == null) {
                return ResponseEntity.notFound().build();
            }

            // 获取视频文件大小
            Map<String, Object> metadata = ossService.getObjectMetadata(ossKey);
            if (metadata == null) {
                return ResponseEntity.notFound().build();
            }

            long fileSize = (Long) metadata.get("contentLength");
            String contentType = (String) metadata.get("contentType");
            if (contentType == null) {
                contentType = "video/mp4";
            }

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType(contentType));
            headers.set("Accept-Ranges", "bytes");

            // 无 Range 请求，返回整个文件
            if (rangeHeader == null || rangeHeader.isEmpty()) {
                byte[] data = ossService.getObject(ossKey);
                headers.setContentLength(fileSize);
                return ResponseEntity.ok()
                        .headers(headers)
                        .body(data);
            }

            // 解析 Range 头: bytes=start-end
            String[] range = rangeHeader.replace("bytes=", "").split("-");
            long start = Long.parseLong(range[0]);
            long end = range.length > 1 && !range[1].isEmpty()
                    ? Long.parseLong(range[1])
                    : fileSize - 1;

            // 限制范围
            if (start >= fileSize || end >= fileSize || start > end) {
                headers.set("Content-Range", "bytes */" + fileSize);
                return ResponseEntity.status(416)
                        .headers(headers)
                        .build();
            }

            // 获取范围内容
            byte[] data = ossService.getObjectRange(ossKey, start, end);

            headers.setContentLength(data.length);
            headers.set("Content-Range", String.format("bytes %d-%d/%d", start, end, fileSize));

            return ResponseEntity.status(206)
                    .headers(headers)
                    .body(data);

        } catch (Exception e) {
            log.error("视频流代理失败: videoId={}", id, e);
            return ResponseEntity.internalServerError().build();
        }
    }
}

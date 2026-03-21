package com.ruoyi.video.tus;

import com.ruoyi.video.config.OssConfig;
import com.ruoyi.common.utils.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;

/**
 * Tus 上传协议控制器
 * 实现 tus v1.0.0 协议核心功能
 *
 * 并发安全说明：
 * - PATCH 请求通过 TusStorageService 的双重锁机制保证线程安全
 * - 使用 markComplete() 防止重复触发异步处理
 */
@RestController
@RequestMapping("/tus")
public class TusController {

    private static final Logger log = LoggerFactory.getLogger(TusController.class);

    private static final String TUS_VERSION = "1.0.0";
    private static final String TUS_EXTENSIONS = "creation,expiration,termination";

    @Autowired
    private TusStorageService storageService;

    @Autowired
    private TusUploadProcessor uploadProcessor;

    @Value("${tus.upload.upload-uri:/tus}")
    private String uploadUri;

    /**
     * OPTIONS 请求 - 返回服务器能力
     */
    @RequestMapping(method = RequestMethod.OPTIONS)
    public void options(HttpServletRequest request, HttpServletResponse response) {
        log.debug("Tus OPTIONS 请求: {}", request.getRequestURI());

        response.setHeader("Tus-Version", TUS_VERSION);
        response.setHeader("Tus-Extension", TUS_EXTENSIONS);
        response.setHeader("Tus-Max-Size", String.valueOf(storageService.getMaxUploadSize()));
        response.setHeader("Content-Length", "0");
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }

    /**
     * POST 请求 - 创建新上传
     */
    @RequestMapping(method = RequestMethod.POST)
    public void post(HttpServletRequest request, HttpServletResponse response) {
        try {
            log.info("Tus POST 请求: {}", request.getRequestURI());

            // 验证 Tus-Resumable 头
            String tusResumable = request.getHeader("Tus-Resumable");
            if (!TUS_VERSION.equals(tusResumable)) {
                response.setStatus(HttpServletResponse.SC_PRECONDITION_FAILED);
                return;
            }

            // 获取上传长度
            Long length = null;
            String uploadLength = request.getHeader("Upload-Length");
            if (uploadLength != null && !uploadLength.isEmpty()) {
                length = Long.parseLong(uploadLength);
            }

            // 获取元数据
            String metadata = request.getHeader("Upload-Metadata");

            // 解码元数据进行文件类型校验
            Map<String, String> decodedMetadata = storageService.decodeMetadata(metadata);
            String fileType = decodedMetadata.get("filetype");

            // 严格 MIME 类型校验
            if (!isValidVideoMimeType(fileType)) {
                log.warn("不支持的文件类型: {}", fileType);
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                response.getWriter().write("不支持的文件类型，仅支持: MP4, AVI, QuickTime(MOV), MKV");
                return;
            }

            // 创建上传
            TusUploadInfo info = storageService.create(length, metadata);

            // 返回 Location 头
            String location = uploadUri + "/" + info.getId();
            response.setHeader("Location", location);
            response.setHeader("Tus-Resumable", TUS_VERSION);
            response.setStatus(HttpServletResponse.SC_CREATED);

            log.info("创建上传成功: id={}, location={}", info.getId(), location);

        } catch (Exception e) {
            log.error("创建上传失败", e);
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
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
     * HEAD 请求 - 获取上传状态
     */
    @RequestMapping(value = "/{id}", method = RequestMethod.HEAD)
    public void head(@PathVariable String id, HttpServletRequest request, HttpServletResponse response) {
        try {
            log.debug("Tus HEAD 请求: id={}", id);

            TusUploadInfo info = storageService.getInfo(id);
            if (info == null) {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                return;
            }

            response.setHeader("Tus-Resumable", TUS_VERSION);
            response.setHeader("Upload-Offset", String.valueOf(info.getOffset()));
            if (info.getLength() != null) {
                response.setHeader("Upload-Length", String.valueOf(info.getLength()));
            }
            // 返回元数据（协议要求）
            if (info.getMetadata() != null && !info.getMetadata().isEmpty()) {
                response.setHeader("Upload-Metadata", storageService.encodeMetadata(info.getMetadata()));
            }
            response.setHeader("Cache-Control", "no-store");
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);

            log.debug("上传状态: id={}, offset={}, length={}", id, info.getOffset(), info.getLength());

        } catch (Exception e) {
            log.error("获取上传状态失败: id={}", id, e);
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * PATCH 请求 - 上传数据
     *
     * 并发处理：
     * - TusStorageService 内部使用双重锁保证线程安全
     * - 偏移量不匹配返回 409 Conflict
     * - 使用 markComplete() 保证异步处理只执行一次
     */
    @RequestMapping(value = "/{id}", method = RequestMethod.PATCH)
    public void patch(@PathVariable String id, HttpServletRequest request, HttpServletResponse response) {
        try {
            log.debug("Tus PATCH 请求: id={}", id);

            // 验证 Tus-Resumable 头
            String tusResumable = request.getHeader("Tus-Resumable");
            if (!TUS_VERSION.equals(tusResumable)) {
                response.setStatus(HttpServletResponse.SC_PRECONDITION_FAILED);
                return;
            }

            // 验证 Content-Type
            String contentType = request.getContentType();
            if (contentType == null || !contentType.equals("application/offset+octet-stream")) {
                response.setStatus(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE);
                return;
            }

            // 获取上传偏移量
            String uploadOffset = request.getHeader("Upload-Offset");
            if (uploadOffset == null) {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return;
            }
            long offset = Long.parseLong(uploadOffset);

            // 追加数据（并发安全）
            TusUploadInfo info = storageService.append(id, request.getInputStream(), offset);

            response.setHeader("Tus-Resumable", TUS_VERSION);
            response.setHeader("Upload-Offset", String.valueOf(info.getOffset()));
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);

            log.debug("上传数据成功: id={}, offset={}", id, info.getOffset());

            // 检查是否上传完成（使用 markComplete 保证只触发一次）
            if (info.isComplete()) {
                log.info("上传完成: id={}, size={}", id, info.getOffset());

                // 原子标记：确保只处理一次
                if (storageService.markComplete(id)) {
                    // 在响应之前获取用户ID（异步线程无法访问 SecurityContext）
                    Long userId = null;
                    try {
                        userId = SecurityUtils.getUserId();
                    } catch (Exception e) {
                        log.warn("无法获取当前用户ID: {}", e.getMessage());
                    }

                    // 异步处理后续任务（OSS上传、创建视频记录等）
                    uploadProcessor.processCompletedUploadAsync(info, userId);
                } else {
                    log.info("上传已处理，跳过重复触发: id={}", id);
                }
            }

        } catch (TusOffsetMismatchException e) {
            // 偏移量不匹配 - 返回 409 Conflict
            log.warn("偏移量不匹配: id={}, expected={}, provided={}", id, e.getExpectedOffset(), e.getProvidedOffset());
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            response.setHeader("Content-Type", "application/json; charset=utf-8");
            response.setHeader("Upload-Offset", String.valueOf(e.getExpectedOffset()));
            try {
                response.getWriter().write(String.format(
                    "{\"error\":\"ERR_MISMATCHED_OFFSET\",\"message\":\"Offset mismatch: expected %d, got %d\"}",
                    e.getExpectedOffset(), e.getProvidedOffset()));
            } catch (Exception ex) {
                log.error("写入错误响应失败", ex);
            }
        } catch (Exception e) {
            log.error("上传数据失败: id={}", id, e);
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * DELETE 请求 - 终止上传
     */
    @RequestMapping(value = "/{id}", method = RequestMethod.DELETE)
    public void delete(@PathVariable String id, HttpServletRequest request, HttpServletResponse response) {
        try {
            log.info("Tus DELETE 请求: id={}", id);

            if (storageService.exists(id)) {
                storageService.delete(id);
            }

            response.setHeader("Tus-Resumable", TUS_VERSION);
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);

        } catch (Exception e) {
            log.error("删除上传失败: id={}", id, e);
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }
}
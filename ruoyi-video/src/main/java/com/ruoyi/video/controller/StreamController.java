package com.ruoyi.video.controller;

import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.video.service.ThumbnailStreamService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.UUID;

/**
 * SSE 流控制器
 * 用于实时推送缩略图生成通知
 *
 * @author ruoyi
 */
@RestController
@RequestMapping("/video/stream")
public class StreamController extends BaseController {

    private static final Logger log = LoggerFactory.getLogger(StreamController.class);

    @Autowired
    private ThumbnailStreamService streamService;

    /**
     * 建立 SSE 连接
     * 订阅缩略图生成事件
     *
     * @param videoId  可选，订阅特定视频；不传则订阅全局
     * @param clientId 客户端ID (可选，用于标识连接)
     * @return SseEmitter
     */
    @GetMapping(value = "/thumbnail", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("@ss.hasPermi('video:video:list')")
    public SseEmitter subscribeThumbnail(
            @RequestParam(required = false) String videoId,
            @RequestHeader(value = "X-Client-ID", required = false) String clientId) {

        // 生成或使用客户端ID
        String id = clientId != null ? clientId : generateClientId();

        log.info("新建 SSE 连接：clientId={}, videoId={}", id, videoId);

        return streamService.createConnection(id, videoId);
    }

    /**
     * 建立 SSE 连接 (简化版，无需权限)
     * 用于公开页面的缩略图更新
     *
     * @param videoId 视频ID (可选)
     * @return SseEmitter
     */
    @GetMapping(value = "/public/thumbnail", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribePublic(
            @RequestParam(required = false) String videoId) {

        String clientId = generateClientId();

        log.info("新建公开 SSE 连接：clientId={}, videoId={}", clientId, videoId);

        return streamService.createConnection(clientId, videoId);
    }

    /**
     * 获取 SSE 连接统计信息
     *
     * @return 统计数据
     */
    @GetMapping("/stats")
    @PreAuthorize("@ss.hasPermi('video:video:list')")
    public Map<String, Object> getStats() {
        return streamService.getStats();
    }

    /**
     * 生成客户端ID
     */
    private String generateClientId() {
        return "client_" + UUID.randomUUID().toString().substring(0, 8);
    }
}
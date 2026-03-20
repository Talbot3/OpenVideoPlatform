package com.ruoyi.video.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * SSE 事件广播服务
 * 用于实时推送缩略图生成通知
 * 支持：连接元数据管理、自动清理、统计监控
 *
 * @author ruoyi
 */
@Service
public class ThumbnailStreamService {

    private static final Logger log = LoggerFactory.getLogger(ThumbnailStreamService.class);

    /**
     * SSE 连接超时时间 (默认5分钟)
     */
    @Value("${sse.timeout:300000}")
    private Long timeout;

    /**
     * 空闲连接清理阈值 (默认5分钟无消息)
     */
    @Value("${sse.idle-threshold:300000}")
    private Long idleThreshold;

    /**
     * videoId -> 客户端连接列表 (支持同一视频多页面订阅)
     */
    private final ConcurrentHashMap<String, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    /**
     * 全局订阅连接列表
     */
    private final List<SseEmitter> globalEmitters = new CopyOnWriteArrayList<>();

    /**
     * 连接元数据 (emitter -> metadata)
     */
    private final ConcurrentHashMap<SseEmitter, ConnectionMetadata> metadata = new ConcurrentHashMap<>();

    /**
     * emitter -> videoId 映射 (用于反向查找)
     */
    private final ConcurrentHashMap<SseEmitter, String> emitterToVideoId = new ConcurrentHashMap<>();

    /**
     * 连接元数据
     */
    public static class ConnectionMetadata {
        public String clientId;
        public String videoId;
        public long createdAt;
        public volatile long lastMessageAt;
        public volatile int messageCount;
        public volatile String state; // CONNECTING, CONNECTED, DISCONNECTED

        public ConnectionMetadata(String clientId, String videoId) {
            this.clientId = clientId;
            this.videoId = videoId;
            this.createdAt = System.currentTimeMillis();
            this.lastMessageAt = System.currentTimeMillis();
            this.messageCount = 0;
            this.state = "CONNECTING";
        }

        public void updateMessage() {
            this.lastMessageAt = System.currentTimeMillis();
            this.messageCount++;
        }

        public void setState(String state) {
            this.state = state;
        }

        public long getAge() {
            return System.currentTimeMillis() - createdAt;
        }

        public long getIdleTime() {
            return System.currentTimeMillis() - lastMessageAt;
        }
    }

    /**
     * 创建 SSE 连接
     *
     * @param clientId 客户端ID
     * @param videoId  视频ID (可选，null 表示订阅全局)
     * @return SseEmitter
     */
    public SseEmitter createConnection(String clientId, String videoId) {
        // 清理同一客户端的旧连接
        cleanupClientOldConnections(clientId);

        SseEmitter emitter = new SseEmitter(timeout);
        ConnectionMetadata meta = new ConnectionMetadata(clientId, videoId != null ? videoId : "__global__");

        // 存储元数据
        metadata.put(emitter, meta);
        emitterToVideoId.put(emitter, videoId != null ? videoId : "__global__");

        // 连接完成回调
        emitter.onCompletion(() -> {
            log.info("SSE 连接完成：clientId={}, videoId={}", clientId, videoId);
            cleanupEmitter(emitter, videoId);
        });

        // 连接超时回调
        emitter.onTimeout(() -> {
            log.info("SSE 连接超时：clientId={}, videoId={}", clientId, videoId);
            meta.setState("DISCONNECTED");
            emitter.complete();
            cleanupEmitter(emitter, videoId);
        });

        // 连接错误回调
        emitter.onError((e) -> {
            log.error("SSE 连接错误：clientId={}, videoId={}", clientId, videoId, e);
            meta.setState("DISCONNECTED");
            cleanupEmitter(emitter, videoId);
        });

        // 注册连接
        if (videoId != null && !videoId.isEmpty() && !videoId.equals("__global__")) {
            emitters.computeIfAbsent(videoId, k -> new CopyOnWriteArrayList<>()).add(emitter);
            log.info("SSE 连接已注册：clientId={}, videoId={}, 当前该视频订阅数={}",
                    clientId, videoId, emitters.get(videoId).size());
        } else {
            globalEmitters.add(emitter);
            log.info("SSE 全局连接已注册：clientId={}, 当前全局订阅数={}", clientId, globalEmitters.size());
        }

        // 更新状态
        meta.setState("CONNECTED");

        // 发送初始连接成功消息
        try {
            Map<String, Object> connectData = new HashMap<>();
            connectData.put("status", "connected");
            connectData.put("clientId", clientId);
            connectData.put("videoId", videoId);
            connectData.put("timestamp", System.currentTimeMillis());

            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(connectData, MediaType.APPLICATION_JSON));
            meta.updateMessage();
        } catch (IOException e) {
            log.error("发送连接确认失败", e);
        }

        // 启动心跳保活
        startHeartbeat(emitter, clientId);

        return emitter;
    }

    /**
     * 推送缩略图生成完成事件
     *
     * @param videoId      视频ID
     * @param thumbnailUrl 缩略图URL
     */
    public void sendThumbnailReady(String videoId, String thumbnailUrl) {
        log.info("推送缩略图就绪通知：videoId={}, url={}", videoId, thumbnailUrl);

        Map<String, Object> data = new HashMap<>();
        data.put("type", "THUMBNAIL_READY");
        data.put("videoId", videoId);
        data.put("thumbnailUrl", thumbnailUrl);
        data.put("timestamp", System.currentTimeMillis());

        int successCount = 0;
        int failCount = 0;

        // 推送给订阅该视频的客户端
        List<SseEmitter> videoEmitters = emitters.get(videoId);
        if (videoEmitters != null) {
            int[] result = sendToEmitters(videoEmitters, data, "thumbnail");
            successCount += result[0];
            failCount += result[1];
        }

        // 推送给全局订阅的客户端
        int[] globalResult = sendToEmitters(globalEmitters, data, "thumbnail");
        successCount += globalResult[0];
        failCount += globalResult[1];

        log.info("推送完成：videoId={}, 成功={}, 失败={}", videoId, successCount, failCount);
    }

    /**
     * 推送上传进度
     *
     * @param videoId  视频ID
     * @param progress 进度 (0-100)
     */
    public void sendUploadProgress(String videoId, int progress) {
        log.debug("推送上传进度：videoId={}, progress={}%", videoId, progress);

        Map<String, Object> data = new HashMap<>();
        data.put("type", "UPLOAD_PROGRESS");
        data.put("videoId", videoId);
        data.put("progress", progress);
        data.put("timestamp", System.currentTimeMillis());

        // 推送给订阅该视频的客户端
        List<SseEmitter> videoEmitters = emitters.get(videoId);
        if (videoEmitters != null) {
            sendToEmitters(videoEmitters, data, "progress");
        }

        // 推送给全局订阅的客户端
        sendToEmitters(globalEmitters, data, "progress");
    }

    /**
     * 推送错误事件
     *
     * @param videoId 视频ID
     * @param message 错误消息
     */
    public void sendError(String videoId, String message) {
        log.warn("推送错误通知：videoId={}, message={}", videoId, message);

        Map<String, Object> data = new HashMap<>();
        data.put("type", "THUMBNAIL_ERROR");
        data.put("videoId", videoId);
        data.put("message", message);
        data.put("timestamp", System.currentTimeMillis());

        // 推送给订阅该视频的客户端
        List<SseEmitter> videoEmitters = emitters.get(videoId);
        if (videoEmitters != null) {
            sendToEmitters(videoEmitters, data, "error");
        }

        // 推送给全局订阅的客户端
        sendToEmitters(globalEmitters, data, "error");
    }

    /**
     * 发送数据到客户端列表
     * @return [successCount, failCount]
     */
    private int[] sendToEmitters(List<SseEmitter> emitterList, Map<String, Object> data, String eventName) {
        if (emitterList == null || emitterList.isEmpty()) {
            return new int[]{0, 0};
        }

        int successCount = 0;
        int failCount = 0;
        List<SseEmitter> toRemove = new ArrayList<>();

        for (SseEmitter emitter : emitterList) {
            try {
                emitter.send(SseEmitter.event()
                        .name(eventName)
                        .data(data, MediaType.APPLICATION_JSON));

                // 更新元数据
                ConnectionMetadata meta = metadata.get(emitter);
                if (meta != null) {
                    meta.updateMessage();
                }
                successCount++;
            } catch (IOException e) {
                log.error("推送消息失败", e);
                toRemove.add(emitter);
                emitter.completeWithError(e);
                failCount++;
            }
        }

        // 移除失败的连接
        for (SseEmitter emitter : toRemove) {
            String vid = emitterToVideoId.get(emitter);
            cleanupEmitter(emitter, vid);
        }

        return new int[]{successCount, failCount};
    }

    /**
     * 清理 emitter
     */
    private void cleanupEmitter(SseEmitter emitter, String videoId) {
        metadata.remove(emitter);
        emitterToVideoId.remove(emitter);

        if (videoId != null && !videoId.isEmpty() && !videoId.equals("__global__")) {
            List<SseEmitter> list = emitters.get(videoId);
            if (list != null) {
                list.remove(emitter);
                if (list.isEmpty()) {
                    emitters.remove(videoId);
                    log.info("视频无订阅者，清理记录：videoId={}", videoId);
                }
            }
        } else {
            globalEmitters.remove(emitter);
        }
    }

    /**
     * 清理客户端的旧连接
     */
    private void cleanupClientOldConnections(String clientId) {
        List<SseEmitter> toRemove = new ArrayList<>();

        metadata.forEach((emitter, meta) -> {
            if (clientId.equals(meta.clientId)) {
                log.info("清理客户端旧连接：clientId={}, videoId={}", clientId, meta.videoId);
                toRemove.add(emitter);
            }
        });

        for (SseEmitter emitter : toRemove) {
            try {
                emitter.complete();
            } catch (Exception e) {
                // 忽略
            }
            String videoId = emitterToVideoId.get(emitter);
            cleanupEmitter(emitter, videoId);
        }
    }

    /**
     * 启动心跳保活
     */
    private void startHeartbeat(SseEmitter emitter, String clientId) {
        CompletableFuture.runAsync(() -> {
            while (!isEmitterCompleted(emitter)) {
                try {
                    Thread.sleep(30000); // 30秒心跳
                    if (!isEmitterCompleted(emitter)) {
                        Map<String, Object> heartbeatData = new HashMap<>();
                        heartbeatData.put("time", System.currentTimeMillis());

                        emitter.send(SseEmitter.event()
                                .name("heartbeat")
                                .data(heartbeatData, MediaType.APPLICATION_JSON));

                        // 更新元数据
                        ConnectionMetadata meta = metadata.get(emitter);
                        if (meta != null) {
                            meta.updateMessage();
                        }

                        log.debug("心跳发送成功：clientId={}", clientId);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.debug("心跳发送失败，连接可能已断开：clientId={}", clientId);
                    break;
                }
            }
        });
    }

    /**
     * 检查 emitter 是否已完成
     */
    private boolean isEmitterCompleted(SseEmitter emitter) {
        ConnectionMetadata meta = metadata.get(emitter);
        if (meta == null || "DISCONNECTED".equals(meta.state)) {
            return true;
        }
        try {
            emitter.send(SseEmitter.event().comment("check"));
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * 定时清理断开的连接和空闲连接
     */
    @Scheduled(fixedRate = 60000)
    public void cleanup() {
        log.debug("开始清理无效和空闲的 SSE 连接...");

        int removedInvalid = 0;
        int removedIdle = 0;

        // 清理特定视频订阅
        Iterator<Map.Entry<String, List<SseEmitter>>> videoIt = emitters.entrySet().iterator();
        while (videoIt.hasNext()) {
            Map.Entry<String, List<SseEmitter>> entry = videoIt.next();
            String videoId = entry.getKey();
            List<SseEmitter> list = entry.getValue();

            Iterator<SseEmitter> it = list.iterator();
            while (it.hasNext()) {
                SseEmitter emitter = it.next();
                ConnectionMetadata meta = metadata.get(emitter);

                boolean shouldRemove = false;

                // 检查是否已完成
                if (isEmitterCompleted(emitter)) {
                    removedInvalid++;
                    shouldRemove = true;
                }
                // 检查是否空闲超时
                else if (meta != null && meta.getIdleTime() > idleThreshold) {
                    log.info("清理空闲连接：clientId={}, videoId={}, 空闲时间={}ms",
                            meta.clientId, videoId, meta.getIdleTime());
                    removedIdle++;
                    shouldRemove = true;
                }

                if (shouldRemove) {
                    it.remove();
                    metadata.remove(emitter);
                    emitterToVideoId.remove(emitter);
                    try {
                        emitter.complete();
                    } catch (Exception e) {
                        // 忽略
                    }
                }
            }

            if (list.isEmpty()) {
                videoIt.remove();
            }
        }

        // 清理全局订阅
        Iterator<SseEmitter> globalIt = globalEmitters.iterator();
        while (globalIt.hasNext()) {
            SseEmitter emitter = globalIt.next();
            ConnectionMetadata meta = metadata.get(emitter);

            boolean shouldRemove = false;

            if (isEmitterCompleted(emitter)) {
                removedInvalid++;
                shouldRemove = true;
            } else if (meta != null && meta.getIdleTime() > idleThreshold) {
                removedIdle++;
                shouldRemove = true;
            }

            if (shouldRemove) {
                globalIt.remove();
                metadata.remove(emitter);
                emitterToVideoId.remove(emitter);
                try {
                    emitter.complete();
                } catch (Exception e) {
                    // 忽略
                }
            }
        }

        if (removedInvalid > 0 || removedIdle > 0) {
            log.info("SSE 连接清理完成：移除无效连接={}, 移除空闲连接={}, 剩余视频订阅={}, 剩余全局订阅={}",
                    removedInvalid, removedIdle, emitters.size(), globalEmitters.size());
        }
    }

    /**
     * 获取当前连接统计
     */
    public Map<String, Object> getStats() {
        Map<String, Object> stats = new HashMap<>();

        // 基础统计
        stats.put("totalConnections", metadata.size());
        stats.put("videoSubscriptions", emitters.size());
        stats.put("globalSubscriptions", globalEmitters.size());
        stats.put("totalVideoConnections", emitters.values().stream().mapToInt(List::size).sum());

        // 按视频分组统计
        Map<String, Integer> byVideo = new HashMap<>();
        emitters.forEach((videoId, list) -> byVideo.put(videoId, list.size()));
        stats.put("connectionsByVideo", byVideo);

        // 连接详情（最近10个）
        List<Map<String, Object>> recentConnections = metadata.values().stream()
                .sorted((a, b) -> Long.compare(b.createdAt, a.createdAt))
                .limit(10)
                .map(meta -> {
                    Map<String, Object> info = new HashMap<>();
                    info.put("clientId", meta.clientId);
                    info.put("videoId", meta.videoId);
                    info.put("state", meta.state);
                    info.put("age", meta.getAge());
                    info.put("idleTime", meta.getIdleTime());
                    info.put("messageCount", meta.messageCount);
                    return info;
                })
                .collect(Collectors.toList());
        stats.put("recentConnections", recentConnections);

        return stats;
    }

    /**
     * 获取指定视频的订阅者数量
     */
    public int getSubscriberCount(String videoId) {
        List<SseEmitter> list = emitters.get(videoId);
        return list != null ? list.size() : 0;
    }

    /**
     * 检查指定视频是否有订阅者
     */
    public boolean hasSubscribers(String videoId) {
        List<SseEmitter> list = emitters.get(videoId);
        return list != null && !list.isEmpty();
    }
}
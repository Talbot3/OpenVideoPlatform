package com.ruoyi.video.tus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.util.*;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Tus 上传存储服务（并发安全版本）
 *
 * 并发控制策略：
 * 1. 进程内锁：ReentrantLock 保证单进程内线程安全
 * 2. 文件锁：FileLock 保证多进程安全
 * 3. 原子操作：offset 校验与更新在同一锁内完成
 */
@Service
public class TusStorageService {

    private static final Logger log = LoggerFactory.getLogger(TusStorageService.class);

    private static final String DATA_FILE = "data";
    private static final String INFO_FILE = "info";
    private static final String LOCK_FILE = ".lock";

    @Value("${tus.upload.path:/tmp/tus-uploads}")
    private String storagePath;

    @Value("${tus.upload.max-size:10737418240}")
    private long maxUploadSize;

    @Value("${tus.upload.expiration:86400000}")
    private long expirationPeriod;

    private Path uploadsPath;

    // 进程内锁映射：每个上传任务一个锁
    private final ConcurrentHashMap<String, ReentrantLock> uploadLocks = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() throws IOException {
        uploadsPath = Paths.get(storagePath, "uploads");
        Files.createDirectories(uploadsPath);
        log.info("Tus 存储服务初始化完成，路径: {}", uploadsPath);
    }

    /**
     * 获取上传任务的锁
     */
    private ReentrantLock getUploadLock(String id) {
        return uploadLocks.computeIfAbsent(id, k -> new ReentrantLock());
    }

    /**
     * 清理上传任务的锁（上传完成或删除后调用）
     */
    private void removeUploadLock(String id) {
        uploadLocks.remove(id);
    }

    /**
     * 创建新的上传
     */
    public TusUploadInfo create(Long length, String encodedMetadata) throws IOException {
        String id = UUID.randomUUID().toString();

        Path uploadDir = uploadsPath.resolve(id);
        Files.createDirectories(uploadDir);

        // 创建空的数据文件
        Path dataPath = uploadDir.resolve(DATA_FILE);
        Files.createFile(dataPath);

        // 创建上传信息
        TusUploadInfo info = new TusUploadInfo();
        info.setId(id);
        info.setLength(length);
        info.setMetadata(decodeMetadata(encodedMetadata));
        info.setExpirationTime(System.currentTimeMillis() + expirationPeriod);

        saveInfo(info);

        log.info("创建上传: id={}, length={}, metadata={}", id, length, info.getMetadata());
        return info;
    }

    /**
     * 获取上传信息
     */
    public TusUploadInfo getInfo(String id) throws IOException {
        Path infoPath = uploadsPath.resolve(id).resolve(INFO_FILE);
        if (!Files.exists(infoPath)) {
            return null;
        }

        try (ObjectInputStream ois = new ObjectInputStream(Files.newInputStream(infoPath))) {
            return (TusUploadInfo) ois.readObject();
        } catch (ClassNotFoundException e) {
            throw new IOException("无法反序列化上传信息", e);
        }
    }

    /**
     * 追加上传数据（并发安全版本）
     *
     * 并发控制：
     * 1. 进程内锁防止同进程多线程冲突
     * 2. 文件锁防止多进程冲突
     * 3. offset 校验与数据写入在同一临界区内
     */
    public TusUploadInfo append(String id, InputStream inputStream, long offset) throws IOException {
        ReentrantLock processLock = getUploadLock(id);
        processLock.lock();

        try {
            Path uploadDir = uploadsPath.resolve(id);
            Path dataPath = uploadDir.resolve(DATA_FILE);
            Path lockPath = uploadDir.resolve(LOCK_FILE);

            // 使用文件锁（多进程安全）
            try (FileChannel lockChannel = FileChannel.open(lockPath,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock fileLock = lockChannel.tryLock()) {

                if (fileLock == null) {
                    throw new IOException("无法获取文件锁，可能有其他进程正在操作");
                }

                // 在锁内读取最新状态
                TusUploadInfo info = getInfo(id);
                if (info == null) {
                    throw new FileNotFoundException("上传不存在: " + id);
                }

                // 检查是否已完成（防止重复处理）
                if (info.isComplete()) {
                    log.info("上传已完成，忽略追加请求: id={}", id);
                    return info;
                }

                // offset 校验
                if (info.getOffset() != offset) {
                    log.warn("上传偏移量不匹配: id={}, expected={}, got={}", id, info.getOffset(), offset);
                    throw new TusOffsetMismatchException(info.getOffset(), offset);
                }

                // 数据写入
                try (FileChannel dataChannel = FileChannel.open(dataPath, StandardOpenOption.WRITE)) {
                    dataChannel.position(offset);

                    byte[] buffer = new byte[8192];
                    int bytesRead;
                    long totalRead = 0;
                    long remaining = maxUploadSize - offset;

                    while ((bytesRead = inputStream.read(buffer)) != -1 && totalRead < remaining) {
                        int toWrite = (int) Math.min(bytesRead, remaining - totalRead);
                        dataChannel.write(java.nio.ByteBuffer.wrap(buffer, 0, toWrite));
                        totalRead += toWrite;
                    }

                    info.setOffset(offset + totalRead);
                }

                // 更新元数据（仍在锁内）
                saveInfo(info);

                log.debug("追加数据: id={}, newOffset={}", id, info.getOffset());
                return info;

            } catch (OverlappingFileLockException e) {
                throw new IOException("文件已被锁定，请稍后重试", e);
            }

        } finally {
            processLock.unlock();
        }
    }

    /**
     * 获取上传的字节流
     */
    public InputStream getBytes(String id) throws IOException {
        TusUploadInfo info = getInfo(id);
        if (info == null) {
            throw new FileNotFoundException("上传不存在: " + id);
        }

        Path dataPath = uploadsPath.resolve(id).resolve(DATA_FILE);
        return Files.newInputStream(dataPath);
    }

    /**
     * 获取上传数据文件路径
     */
    public Path getDataFile(String id) throws IOException {
        TusUploadInfo info = getInfo(id);
        if (info == null) {
            throw new FileNotFoundException("上传不存在: " + id);
        }
        return uploadsPath.resolve(id).resolve(DATA_FILE);
    }

    /**
     * 删除上传
     */
    public void delete(String id) throws IOException {
        ReentrantLock processLock = getUploadLock(id);
        processLock.lock();

        try {
            Path uploadDir = uploadsPath.resolve(id);
            if (Files.exists(uploadDir)) {
                Files.walk(uploadDir)
                        .sorted(Comparator.reverseOrder())
                        .forEach(path -> {
                            try {
                                Files.delete(path);
                            } catch (IOException e) {
                                log.warn("删除文件失败: {}", path);
                            }
                        });
            }
            removeUploadLock(id);
            log.info("删除上传: id={}", id);
        } finally {
            processLock.unlock();
        }
    }

    /**
     * 检查上传是否存在
     */
    public boolean exists(String id) {
        return Files.exists(uploadsPath.resolve(id).resolve(DATA_FILE));
    }

    /**
     * 标记上传已完成（防止重复触发异步处理）
     */
    public boolean markComplete(String id) throws IOException {
        ReentrantLock processLock = getUploadLock(id);
        processLock.lock();

        try {
            TusUploadInfo info = getInfo(id);
            if (info == null) {
                return false;
            }

            // 已标记完成，返回 false
            if (info.isProcessingComplete()) {
                return false;
            }

            info.setProcessingComplete(true);
            saveInfo(info);
            return true;
        } finally {
            processLock.unlock();
        }
    }

    /**
     * 保存上传信息
     */
    private void saveInfo(TusUploadInfo info) throws IOException {
        Path infoPath = uploadsPath.resolve(info.getId()).resolve(INFO_FILE);
        try (ObjectOutputStream oos = new ObjectOutputStream(Files.newOutputStream(infoPath))) {
            oos.writeObject(info);
        }
    }

    /**
     * 解码 Tus 元数据
     * 格式: key1 base64value1,key2 base64value2
     */
    public Map<String, String> decodeMetadata(String encodedMetadata) {
        Map<String, String> metadata = new HashMap<>();
        if (encodedMetadata == null || encodedMetadata.isEmpty()) {
            return metadata;
        }

        String[] pairs = encodedMetadata.split(",");
        for (String pair : pairs) {
            String[] kv = pair.trim().split("\\s+", 2);
            if (kv.length >= 1) {
                String key = kv[0];
                String value = null;
                if (kv.length >= 2) {
                    try {
                        value = new String(Base64.getDecoder().decode(kv[1]));
                    } catch (IllegalArgumentException e) {
                        value = kv[1];
                    }
                }
                metadata.put(key, value);
            }
        }
        return metadata;
    }

    /**
     * 编码 Tus 元数据（用于 HEAD 响应）
     */
    public String encodeMetadata(Map<String, String> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> entry : metadata.entrySet()) {
            if (!first) {
                sb.append(",");
            }
            sb.append(entry.getKey());
            if (entry.getValue() != null) {
                sb.append(" ");
                sb.append(Base64.getEncoder().encodeToString(entry.getValue().getBytes()));
            }
            first = false;
        }
        return sb.toString();
    }

    public long getMaxUploadSize() {
        return maxUploadSize;
    }
}
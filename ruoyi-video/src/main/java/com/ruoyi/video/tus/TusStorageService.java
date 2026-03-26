package com.ruoyi.video.tus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.Base64;

/**
 * Tus 上传存储服务
 * 管理上传文件的存储和元数据
 */
@Service
public class TusStorageService {

    private static final Logger log = LoggerFactory.getLogger(TusStorageService.class);

    private static final String DATA_FILE = "data";
    private static final String INFO_FILE = "info";

    @Value("${tus.upload.path:/tmp/tus-uploads}")
    private String storagePath;

    @Value("${tus.upload.max-size:10737418240}")
    private long maxUploadSize;

    @Value("${tus.upload.expiration:86400000}")
    private long expirationPeriod;

    private Path uploadsPath;

    @PostConstruct
    public void init() throws IOException {
        uploadsPath = Paths.get(storagePath, "uploads");
        Files.createDirectories(uploadsPath);
        log.info("Tus 存储服务初始化完成，路径: {}", uploadsPath);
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
     * 追加上传数据
     */
    public TusUploadInfo append(String id, InputStream inputStream, long offset) throws IOException {
        TusUploadInfo info = getInfo(id);
        if (info == null) {
            throw new FileNotFoundException("上传不存在: " + id);
        }

        if (info.getOffset() != offset) {
            throw new IOException("上传偏移量不匹配: expected=" + info.getOffset() + ", got=" + offset);
        }

        Path dataPath = uploadsPath.resolve(id).resolve(DATA_FILE);

        try (FileChannel channel = FileChannel.open(dataPath, StandardOpenOption.WRITE)) {
            channel.position(offset);

            byte[] buffer = new byte[8192];
            int bytesRead;
            long totalRead = 0;
            long remaining = maxUploadSize - offset;

            while ((bytesRead = inputStream.read(buffer)) != -1 && totalRead < remaining) {
                int toWrite = (int) Math.min(bytesRead, remaining - totalRead);
                channel.write(java.nio.ByteBuffer.wrap(buffer, 0, toWrite));
                totalRead += toWrite;
            }

            info.setOffset(offset + totalRead);
        }

        saveInfo(info);

        log.debug("追加数据: id={}, newOffset={}", id, info.getOffset());
        return info;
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
        log.info("删除上传: id={}", id);
    }

    /**
     * 检查上传是否存在
     */
    public boolean exists(String id) {
        return Files.exists(uploadsPath.resolve(id).resolve(DATA_FILE));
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
                        value = kv[1]; // 如果不是 Base64，直接使用原始值
                    }
                }
                metadata.put(key, value);
            }
        }
        return metadata;
    }

    public long getMaxUploadSize() {
        return maxUploadSize;
    }
}
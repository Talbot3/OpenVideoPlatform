package com.ruoyi.video.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/**
 * 视频分片上传Java客户端
 * 用于测试视频上传API
 */
public class VideoUploadClient {

    private static final String BASE_URL = "http://127.0.0.1:8080";
    private static final int CHUNK_SIZE = 5 * 1024 * 1024; // 5MB 分片
    private static final int CONCURRENCY = 3; // 并发数

    private final String username;
    private final String password;
    private String token;
    private final ObjectMapper objectMapper;

    public VideoUploadClient(String username, String password) {
        this.username = username;
        this.password = password;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 登录并获取Token
     */
    public boolean login() throws IOException {
        System.out.println("[1/6] 登录获取Token...");

        String json = String.format(
            "{\"username\":\"%s\",\"password\":\"%s\",\"code\":\"1\",\"uuid\":\"test-uuid\"}",
            username, password
        );

        String response = post("/login", json, false);
        JsonNode node = objectMapper.readTree(response);

        if (node.has("token")) {
            token = node.get("token").asText();
            System.out.println("登录成功，Token: " + token.substring(0, 20) + "...");
            return true;
        }

        System.err.println("登录失败: " + response);
        return false;
    }

    /**
     * 计算文件MD5
     */
    public String calculateMd5(String filePath) throws Exception {
        System.out.println("[2/6] 计算文件MD5...");

        MessageDigest md = MessageDigest.getInstance("MD5");
        try (FileInputStream fis = new FileInputStream(filePath);
             BufferedInputStream bis = new BufferedInputStream(fis)) {

            byte[] buffer = new byte[8192];
            int read;
            while ((read = bis.read(buffer)) != -1) {
                md.update(buffer, 0, read);
            }
        }

        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }

        String md5 = sb.toString();
        System.out.println("MD5: " + md5);
        return md5;
    }

    /**
     * 检查文件是否存在（秒传检查）
     */
    public CheckResult checkFile(String fileMd5, long fileSize, String title, String fileType) throws IOException {
        System.out.println("[3/6] 检查文件是否已存在...");

        String json = String.format(
            "{\"fileMd5\":\"%s\",\"fileSize\":%d,\"title\":\"%s\",\"fileType\":\"%s\"}",
            fileMd5, fileSize, title, fileType
        );

        String response = post("/video/video/upload/check", json, true);
        JsonNode node = objectMapper.readTree(response);

        CheckResult result = new CheckResult();
        result.code = node.get("code").asInt();

        if (node.has("data")) {
            JsonNode data = node.get("data");
            result.exists = data.has("exists") && data.get("exists").asBoolean();
            result.canResume = data.has("canResume") && data.get("canResume").asBoolean();

            if (data.has("videoId")) {
                result.videoId = data.get("videoId").asLong();
            }
            if (data.has("uploadId")) {
                result.uploadId = data.get("uploadId").asText();
            }
        }

        System.out.println("检查结果: exists=" + result.exists + ", canResume=" + result.canResume);
        return result;
    }

    /**
     * 初始化上传
     */
    public InitResult initUpload(String fileMd5, long fileSize, String title, String description, String fileType) throws IOException {
        System.out.println("[4/6] 初始化上传...");

        String json = String.format(
            "{\"fileMd5\":\"%s\",\"fileSize\":%d,\"title\":\"%s\",\"description\":\"%s\",\"fileType\":\"%s\"}",
            fileMd5, fileSize, title, description, fileType
        );

        String response = post("/video/video/upload/init", json, true);
        JsonNode node = objectMapper.readTree(response);

        InitResult result = new InitResult();
        result.code = node.get("code").asInt();

        if (node.has("data")) {
            JsonNode data = node.get("data");
            result.videoId = data.get("videoId").asLong();
            result.uploadId = data.get("uploadId").asText();
            result.ossKey = data.get("ossKey").asText();
        }

        System.out.println("初始化成功: videoId=" + result.videoId + ", uploadId=" + result.uploadId);
        return result;
    }

    /**
     * 上传分片
     */
    public boolean uploadPart(long videoId, String uploadId, int partNumber, byte[] data) throws IOException {
        String url = BASE_URL + "/video/video/upload/" + videoId + "/part?uploadId=" + uploadId + "&partNumber=" + partNumber;

        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("PUT");
        conn.setRequestProperty("Authorization", "Bearer " + token);
        conn.setRequestProperty("Content-Type", "application/octet-stream");
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(data);
        }

        int responseCode = conn.getResponseCode();
        String response = readResponse(conn);

        if (responseCode == 200) {
            JsonNode node = objectMapper.readTree(response);
            return node.get("code").asInt() == 200;
        }

        System.err.println("上传分片失败: " + response);
        return false;
    }

    /**
     * 完成上传
     */
    public boolean completeUpload(long videoId, String uploadId, List<PartETag> parts) throws IOException {
        System.out.println("[6/6] 完成上传...");

        StringBuilder partsJson = new StringBuilder("[");
        for (int i = 0; i < parts.size(); i++) {
            PartETag part = parts.get(i);
            if (i > 0) partsJson.append(",");
            partsJson.append(String.format("{\"partNumber\":%d,\"etag\":\"%s\"}", part.partNumber, part.etag));
        }
        partsJson.append("]");

        String json = String.format("{\"uploadId\":\"%s\",\"parts\":%s}", uploadId, partsJson);

        String response = post("/video/video/upload/" + videoId + "/complete", json, true);
        JsonNode node = objectMapper.readTree(response);

        boolean success = node.get("code").asInt() == 200;
        if (success) {
            System.out.println("上传完成！");
        } else {
            System.err.println("完成上传失败: " + response);
        }
        return success;
    }

    /**
     * 执行完整的上传流程
     */
    public void uploadFile(String filePath) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) {
            throw new FileNotFoundException("文件不存在: " + filePath);
        }

        long fileSize = file.length();
        String fileName = file.getName();
        String title = fileName.replaceAll("\\.[^.]+$", "");

        System.out.println("文件: " + fileName);
        System.out.println("大小: " + (fileSize / 1024 / 1024) + " MB");
        System.out.println("========================================");

        // 1. 登录
        if (!login()) {
            throw new RuntimeException("登录失败");
        }

        // 2. 计算MD5
        String fileMd5 = calculateMd5(filePath);

        // 3. 检查文件
        CheckResult checkResult = checkFile(fileMd5, fileSize, title, "video/mp4");

        if (checkResult.exists) {
            System.out.println("文件已存在，秒传成功！");
            return;
        }

        // 4. 初始化上传（如果需要）
        long videoId;
        String uploadId;

        if (checkResult.canResume && checkResult.videoId != null && checkResult.uploadId != null) {
            System.out.println("断点续传...");
            videoId = checkResult.videoId;
            uploadId = checkResult.uploadId;
        } else {
            InitResult initResult = initUpload(fileMd5, fileSize, title, "", "video/mp4");
            videoId = initResult.videoId;
            uploadId = initResult.uploadId;
        }

        // 5. 分片上传
        System.out.println("[5/6] 开始分片上传...");

        int totalParts = (int) Math.ceil((double) fileSize / CHUNK_SIZE);
        System.out.println("总分片数: " + totalParts);

        List<PartETag> uploadedParts = new CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENCY);
        List<Future<?>> futures = new ArrayList<>();

        long uploadStartTime = System.currentTimeMillis();

        for (int partNumber = 1; partNumber <= totalParts; partNumber++) {
            final int pn = partNumber;
            long start = (long) (pn - 1) * CHUNK_SIZE;
            long end = Math.min(start + CHUNK_SIZE, fileSize);
            int chunkLength = (int) (end - start);

            futures.add(executor.submit(() -> {
                try {
                    byte[] chunkData = readChunk(filePath, start, chunkLength);
                    boolean success = uploadPart(videoId, uploadId, pn, chunkData);

                    if (success) {
                        PartETag part = new PartETag();
                        part.partNumber = pn;
                        part.etag = "etag-" + pn; // 实际应该从响应中获取
                        uploadedParts.add(part);

                        // 计算进度和速度
                        int completed = uploadedParts.size();
                        int progress = (int) ((completed * 100.0) / totalParts);

                        long elapsed = System.currentTimeMillis() - uploadStartTime;
                        double speed = elapsed > 0 ? (completed * CHUNK_SIZE / 1024.0 / 1024.0 / (elapsed / 1000.0)) : 0;

                        System.out.printf("进度: %d%% (%d/%d) - 速度: %.2f MB/s%n", progress, completed, totalParts, speed);
                    } else {
                        System.err.println("分片 " + pn + " 上传失败");
                    }
                } catch (Exception e) {
                    System.err.println("分片 " + pn + " 上传异常: " + e.getMessage());
                }
            }));
        }

        // 等待所有分片上传完成
        for (Future<?> future : futures) {
            future.get();
        }

        executor.shutdown();

        System.out.println("分片上传完成，共 " + uploadedParts.size() + " 个分片");

        // 6. 完成上传
        if (!uploadedParts.isEmpty()) {
            completeUpload(videoId, uploadId, uploadedParts);
        }

        System.out.println("========================================");
        System.out.println("上传完成！");
    }

    /**
     * 读取文件分片
     */
    private byte[] readChunk(String filePath, long start, int length) throws IOException {
        byte[] buffer = new byte[length];
        try (RandomAccessFile raf = new RandomAccessFile(filePath, "r")) {
            raf.seek(start);
            raf.readFully(buffer);
        }
        return buffer;
    }

    /**
     * 发送POST请求
     */
    private String post(String path, String json, boolean withAuth) throws IOException {
        String url = BASE_URL + path;
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");

        if (withAuth && token != null) {
            conn.setRequestProperty("Authorization", "Bearer " + token);
        }

        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(json.getBytes());
        }

        return readResponse(conn);
    }

    /**
     * 读取响应
     */
    private String readResponse(HttpURLConnection conn) throws IOException {
        InputStream is = (conn.getResponseCode() < 400) ? conn.getInputStream() : conn.getErrorStream();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        }
    }

    // ========== 内部类 ==========

    public static class CheckResult {
        public int code;
        public boolean exists;
        public boolean canResume;
        public Long videoId;
        public String uploadId;
    }

    public static class InitResult {
        public int code;
        public long videoId;
        public String uploadId;
        public String ossKey;
    }

    public static class PartETag {
        public int partNumber;
        public String etag;
    }

    // ========== Main ==========

    public static void main(String[] args) {
        String filePath = "/Users/wld/Downloads/Never_Gonna_Give_You_Up.mp4";

        if (args.length > 0) {
            filePath = args[0];
        }

        VideoUploadClient client = new VideoUploadClient("admin", "admin123");

        try {
            client.uploadFile(filePath);
        } catch (Exception e) {
            System.err.println("上传失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
}

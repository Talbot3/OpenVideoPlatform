package com.ruoyi.video.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/**
 * 视频分片上传端到端测试客户端
 * 完全使用Java实现，模拟真实上传流程
 *
 * 运行方式:
 * cd /Users/wld/Downloads/RuoYi-Vue
 * mvn compile -pl ruoyi-video -q
 * java -cp ruoyi-video/target/classes:~/.m2/repository/com/fasterxml/jackson/core/jackson-databind/2.18.2/jackson-databind-2.18.2.jar:~/.m2/repository/com/fasterxml/jackson/core/jackson-core/2.18.2/jackson-core-2.18.2.jar:~/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.18.2/jackson-annotations-2.18.2.jar com.ruoyi.video.client.VideoUploadEndToEndClient
 */
public class VideoUploadEndToEndClient {

    private static final String BASE_URL = "http://127.0.0.1:8080";
    private static final int CHUNK_SIZE = 5 * 1024 * 1024; // 5MB 分片
    private static final int CONCURRENCY = 3; // 并发数
    private static final String TEST_FILE = "/Users/wld/Downloads/Never_Gonna_Give_You_Up.mp4";

    private String token;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private long uploadStartTime;

    public static void main(String[] args) {
        String filePath = args.length > 0 ? args[0] : TEST_FILE;

        System.out.println("========================================");
        System.out.println("视频上传端到端测试");
        System.out.println("========================================");
        System.out.println("测试文件: " + filePath);

        VideoUploadEndToEndClient client = new VideoUploadEndToEndClient();

        try {
            client.runTest(filePath);
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    public void runTest(String filePath) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) {
            throw new FileNotFoundException("测试文件不存在: " + filePath);
        }

        long fileSize = file.length();
        String fileName = file.getName();
        String title = fileName.replaceAll("\\.[^.]+$", "");

        System.out.println("文件大小: " + formatFileSize(fileSize));
        System.out.println("分片大小: " + formatFileSize(CHUNK_SIZE));
        System.out.println("========================================\n");

        // 1. 登录
        if (!login()) {
            throw new RuntimeException("登录失败");
        }

        // 2. 计算MD5
        String fileMd5 = calculateMd5(filePath);
        System.out.println();

        // 3. 检查文件（秒传检查）
        CheckResult checkResult = checkFile(fileMd5, fileSize, title);
        System.out.println();

        if (checkResult.exists) {
            System.out.println("✅ 文件已存在，秒传成功！");
            return;
        }

        // 4. 初始化上传（如果需要）
        long videoId;
        String uploadId;

        if (checkResult.canResume && checkResult.videoId != null) {
            System.out.println("📝 断点续传模式");
            videoId = checkResult.videoId;
            uploadId = checkResult.uploadId;
        } else {
            InitResult initResult = initUpload(fileMd5, fileSize, title);
            if (initResult == null) {
                throw new RuntimeException("初始化上传失败");
            }
            videoId = initResult.videoId;
            uploadId = initResult.uploadId;
        }
        System.out.println();

        // 5. 分片上传
        List<PartETag> uploadedParts = uploadChunks(filePath, videoId, uploadId, fileSize);
        System.out.println();

        // 6. 完成上传
        if (!uploadedParts.isEmpty()) {
            boolean completed = completeUpload(videoId, uploadId, uploadedParts);
            if (completed) {
                long totalTime = System.currentTimeMillis() - uploadStartTime;
                double avgSpeed = (fileSize / 1024.0 / 1024.0) / (totalTime / 1000.0);
                System.out.println("\n========================================");
                System.out.println("✅ 上传成功！");
                System.out.println("总耗时: " + formatTime(totalTime));
                System.out.println("平均速度: " + String.format("%.2f MB/s", avgSpeed));
                System.out.println("========================================");
            } else {
                throw new RuntimeException("完成上传失败");
            }
        }
    }

    /**
     * 登录
     */
    private boolean login() throws IOException {
        System.out.println("[1/6] 登录获取Token...");

        String json = "{\"username\":\"admin\",\"password\":\"admin123\",\"code\":\"1\",\"uuid\":\"test\"}";
        String response = post("/login", json, false);

        JsonNode node = objectMapper.readTree(response);
        if (node.has("token")) {
            token = node.get("token").asText();
            System.out.println("✅ 登录成功");
            return true;
        }

        System.err.println("❌ 登录失败: " + response);
        return false;
    }

    /**
     * 计算文件MD5
     */
    private String calculateMd5(String filePath) throws Exception {
        System.out.println("[2/6] 计算文件MD5...");

        MessageDigest md = MessageDigest.getInstance("MD5");

        try (FileInputStream fis = new FileInputStream(filePath);
             BufferedInputStream bis = new BufferedInputStream(fis)) {

            byte[] buffer = new byte[8192];
            int read;
            long totalRead = 0;
            long fileSize = new File(filePath).length();
            long lastProgressTime = System.currentTimeMillis();

            while ((read = bis.read(buffer)) != -1) {
                md.update(buffer, 0, read);
                totalRead += read;

                // 每500ms更新一次进度
                long now = System.currentTimeMillis();
                if (now - lastProgressTime > 500) {
                    int progress = (int) ((totalRead * 100) / fileSize);
                    System.out.printf("\r  计算进度: %d%%", progress);
                    lastProgressTime = now;
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }

        String md5 = sb.toString();
        System.out.printf("\r  MD5: %s%n", md5);
        return md5;
    }

    /**
     * 检查文件
     */
    private CheckResult checkFile(String fileMd5, long fileSize, String title) throws IOException {
        System.out.println("[3/6] 检查文件是否已存在...");

        String json = String.format(
            "{\"fileMd5\":\"%s\",\"fileSize\":%d,\"title\":\"%s\",\"fileType\":\"video/mp4\"}",
            fileMd5, fileSize, title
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

        System.out.println("  文件存在: " + result.exists + ", 可续传: " + result.canResume);
        return result;
    }

    /**
     * 初始化上传
     */
    private InitResult initUpload(String fileMd5, long fileSize, String title) throws IOException {
        System.out.println("[4/6] 初始化上传...");

        String json = String.format(
            "{\"fileMd5\":\"%s\",\"fileSize\":%d,\"title\":\"%s\",\"description\":\"\",\"fileType\":\"video/mp4\"}",
            fileMd5, fileSize, title
        );

        String response = post("/video/video/upload/init", json, true);
        JsonNode node = objectMapper.readTree(response);

        if (node.get("code").asInt() != 200) {
            System.err.println("❌ 初始化失败: " + response);
            return null;
        }

        InitResult result = new InitResult();
        JsonNode data = node.get("data");
        result.videoId = data.get("videoId").asLong();
        result.uploadId = data.get("uploadId").asText();
        result.ossKey = data.get("ossKey").asText();

        System.out.println("✅ 初始化成功: videoId=" + result.videoId);
        return result;
    }

    /**
     * 上传所有分片
     */
    private List<PartETag> uploadChunks(String filePath, long videoId, String uploadId, long fileSize) throws Exception {
        System.out.println("[5/6] 开始分片上传...");

        int totalParts = (int) Math.ceil((double) fileSize / CHUNK_SIZE);
        System.out.println("  总分片数: " + totalParts);

        List<PartETag> uploadedParts = new CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENCY);
        List<Future<?>> futures = new ArrayList<>();

        uploadStartTime = System.currentTimeMillis();

        for (int partNumber = 1; partNumber <= totalParts; partNumber++) {
            final int pn = partNumber;
            long start = (long) (pn - 1) * CHUNK_SIZE;
            long end = Math.min(start + CHUNK_SIZE, fileSize);
            int chunkLength = (int) (end - start);

            futures.add(executor.submit(() -> {
                try {
                    uploadSinglePart(filePath, videoId, uploadId, pn, start, chunkLength, uploadedParts, totalParts);
                } catch (Exception e) {
                    System.err.println("❌ 分片 " + pn + " 上传失败: " + e.getMessage());
                }
            }));
        }

        // 等待所有分片上传完成
        for (Future<?> future : futures) {
            future.get();
        }

        executor.shutdown();

        System.out.println("\n  ✅ 分片上传完成: " + uploadedParts.size() + "/" + totalParts);
        return uploadedParts;
    }

    /**
     * 上传单个分片
     */
    private void uploadSinglePart(String filePath, long videoId, String uploadId,
                                   int partNumber, long start, int length,
                                   List<PartETag> uploadedParts, int totalParts) throws Exception {
        // 读取分片数据
        byte[] chunkData = new byte[length];
        try (RandomAccessFile raf = new RandomAccessFile(filePath, "r")) {
            raf.seek(start);
            raf.readFully(chunkData);
        }

        // 上传分片
        String url = BASE_URL + "/video/video/upload/" + videoId + "/part?uploadId=" + uploadId + "&partNumber=" + partNumber;
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("PUT");
        conn.setRequestProperty("Authorization", "Bearer " + token);
        conn.setRequestProperty("Content-Type", "application/octet-stream");
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(chunkData);
        }

        int responseCode = conn.getResponseCode();
        String response = readStream(conn.getInputStream());

        if (responseCode == 200) {
            JsonNode node = objectMapper.readTree(response);
            if (node.get("code").asInt() == 200) {
                PartETag part = new PartETag();
                part.partNumber = partNumber;
                part.etag = node.get("data").get("etag").asText();
                uploadedParts.add(part);

                // 显示进度
                int completed = uploadedParts.size();
                int progress = (int) ((completed * 100.0) / totalParts);
                long elapsed = System.currentTimeMillis() - uploadStartTime;
                double speed = elapsed > 0 ? (completed * CHUNK_SIZE / 1024.0 / 1024.0 / (elapsed / 1000.0)) : 0;

                System.out.printf("\r  进度: %d%% (%d/%d) - 速度: %.2f MB/s", progress, completed, totalParts, speed);
            }
        } else {
            throw new IOException("HTTP " + responseCode + ": " + response);
        }
    }

    /**
     * 完成上传
     */
    private boolean completeUpload(long videoId, String uploadId, List<PartETag> parts) throws IOException {
        System.out.println("[6/6] 完成上传...");

        // 按 partNumber 排序
        parts.sort((a, b) -> Integer.compare(a.partNumber, b.partNumber));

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

        return node.get("code").asInt() == 200;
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

        return readStream(conn.getInputStream());
    }

    /**
     * 读取流
     */
    private String readStream(InputStream is) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        }
    }

    /**
     * 格式化文件大小
     */
    private String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format("%.2f KB", size / 1024.0);
        if (size < 1024 * 1024 * 1024) return String.format("%.2f MB", size / (1024.0 * 1024));
        return String.format("%.2f GB", size / (1024.0 * 1024 * 1024));
    }

    /**
     * 格式化时间
     */
    private String formatTime(long ms) {
        if (ms < 1000) return ms + "ms";
        if (ms < 60000) return String.format("%.1fs", ms / 1000.0);
        long mins = ms / 60000;
        long secs = (ms % 60000) / 1000;
        return String.format("%d分%d秒", mins, secs);
    }

    // ========== 内部类 ==========

    static class CheckResult {
        int code;
        boolean exists;
        boolean canResume;
        Long videoId;
        String uploadId;
    }

    static class InitResult {
        long videoId;
        String uploadId;
        String ossKey;
    }

    static class PartETag {
        int partNumber;
        String etag;
    }
}

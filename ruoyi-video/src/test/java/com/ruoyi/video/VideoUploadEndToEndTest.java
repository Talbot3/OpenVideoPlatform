package com.ruoyi.video;

import com.ruoyi.video.client.VideoUploadClient;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;

/**
 * 视频上传端到端测试
 * 测试文件: /Users/wld/Downloads/Never_Gonna_Give_You_Up.mp4
 * 需要完整的 Spring 应用上下文和真实服务器运行
 */
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@TestPropertySource(locations = "classpath:application-test.yml")
@Transactional
@Rollback
@Disabled("需要完整的 Spring 应用上下文和真实服务器运行")
public class VideoUploadEndToEndTest {

    private static final String TEST_FILE = "/Users/wld/Downloads/Never_Gonna_Give_You_Up.mp4";

    /**
     * 端到端测试：完整上传流程
     */
    @Test
    void testCompleteUploadFlow() throws Exception {
        // 检查测试文件是否存在
        File file = new File(TEST_FILE);
        if (!file.exists()) {
            System.out.println("测试文件不存在，跳过测试: " + TEST_FILE);
            return;
        }

        System.out.println("========================================");
        System.out.println("开始端到端上传测试");
        System.out.println("文件: " + TEST_FILE);
        System.out.println("大小: " + (file.length() / 1024 / 1024) + " MB");
        System.out.println("========================================");

        // 创建客户端并执行上传
        VideoUploadClient client = new VideoUploadClient("admin", "admin123");
        client.uploadFile(TEST_FILE);

        System.out.println("========================================");
        System.out.println("端到端测试完成");
        System.out.println("========================================");
    }

    /**
     * 秒传功能测试
     */
    @Test
    void testRapidUpload() throws Exception {
        File file = new File(TEST_FILE);
        if (!file.exists()) {
            System.out.println("测试文件不存在，跳过测试");
            return;
        }

        VideoUploadClient client = new VideoUploadClient("admin", "admin123");

        // 第一次上传
        System.out.println("第一次上传...");
        client.uploadFile(TEST_FILE);

        // 第二次上传应该触发秒传
        System.out.println("\n第二次上传（应该触发秒传）...");
        client.uploadFile(TEST_FILE);
    }

    /**
     * 断点续传测试
     */
    @Test
    void testResumeUpload() throws Exception {
        File file = new File(TEST_FILE);
        if (!file.exists()) {
            System.out.println("测试文件不存在，跳过测试");
            return;
        }

        // 这里可以模拟断点续传场景
        System.out.println("断点续传测试需要手动中断后重试");
    }
}

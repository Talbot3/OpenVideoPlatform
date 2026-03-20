package com.ruoyi.video;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.video.controller.VideoController;
import com.ruoyi.video.domain.Video;
import com.ruoyi.video.mapper.UploadChunkMapper;
import com.ruoyi.video.mapper.VideoMapper;
import com.ruoyi.video.service.IVideoService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * VideoService 端到端集成测试
 * 需要完整的 Spring 应用上下文，包括数据库、OSS 等依赖
 */
@SpringBootTest(classes = TestApplication.class)
@TestPropertySource(locations = "classpath:application-test.yml")
@Transactional
@Disabled("需要完整的 Spring 应用上下文和数据库支持")
public class VideoServiceIntegrationTest {

    @Autowired
    private IVideoService videoService;

    @Autowired
    private VideoMapper videoMapper;

    @Autowired
    private UploadChunkMapper uploadChunkMapper;

    private static final Long TEST_USER_ID = 1L;
    private static final String TEST_MD5 = "testmd5abcdef123456789";

    @BeforeEach
    void setUp() {
        // 清理测试数据
        cleanupTestData();
    }

    @AfterEach
    void tearDown() {
        // 清理测试数据
        cleanupTestData();
    }

    private void cleanupTestData() {
        // 删除测试产生的视频记录
        Video video = videoMapper.selectByFileMd5(TEST_MD5);
        if (video != null) {
            videoMapper.deleteVideoById(video.getId());
        }
    }

    /**
     * 测试 abortUpload 方法当 uploadId 为 null 时不会抛出异常
     */
    @Test
    @WithMockUser(username = "admin", roles = {"admin"})
    void testAbortUploadWithNullUploadId() {
        // 先创建一个测试视频记录（无上传统 ID）
        Video video = new Video();
        video.setTitle("Test Video");
        video.setFileSize(1024L);
        video.setFileType("video/mp4");
        video.setFileMd5(TEST_MD5);
        video.setOssKey(TEST_MD5);
        video.setStatus(0); // 上传中状态
        video.setUploadUserId(TEST_USER_ID);
        video.setIsShared(0);
        video.setDeleted(0);
        videoMapper.insertVideo(video);

        Long videoId = video.getId();

        // 验证视频已创建
        assertNotNull(videoId);

        // 测试 abortUpload 方法传入 null uploadId - 不应抛出异常
        assertDoesNotThrow(() -> {
            videoService.abortUpload(videoId, null);
        });

        // 验证视频记录已被删除
        Video deletedVideo = videoMapper.selectVideoById(videoId);
        assertNull(deletedVideo);
    }

    /**
     * 测试 abortUpload 方法当 uploadId 为空字符串时不会抛出异常
     */
    @Test
    @WithMockUser(username = "admin", roles = {"admin"})
    void testAbortUploadWithEmptyUploadId() {
        // 先创建一个测试视频记录
        Video video = new Video();
        video.setTitle("Test Video");
        video.setFileSize(1024L);
        video.setFileType("video/mp4");
        video.setFileMd5(TEST_MD5);
        video.setOssKey(TEST_MD5);
        video.setStatus(0);
        video.setUploadUserId(TEST_USER_ID);
        video.setIsShared(0);
        video.setDeleted(0);
        videoMapper.insertVideo(video);

        Long videoId = video.getId();

        // 测试 abortUpload 方法传入空字符串 uploadId
        assertDoesNotThrow(() -> {
            videoService.abortUpload(videoId, "");
        });

        // 验证视频记录已被删除
        Video deletedVideo = videoMapper.selectVideoById(videoId);
        assertNull(deletedVideo);
    }

    /**
     * 测试 abortUpload 方法当视频不存在时不会抛出异常
     */
    @Test
    @WithMockUser(username = "admin", roles = {"admin"})
    void testAbortUploadWithNonExistentVideo() {
        Long nonExistentVideoId = 999999L;

        // 测试 abortUpload 方法传入不存在的视频ID
        assertDoesNotThrow(() -> {
            videoService.abortUpload(nonExistentVideoId, "some-upload-id");
        });
    }

    /**
     * 测试 abortUpload 方法正常情况下的行为
     */
    @Test
    @WithMockUser(username = "admin", roles = {"admin"})
    void testAbortUploadWithValidUploadId() {
        // 先创建一个测试视频记录
        Video video = new Video();
        video.setTitle("Test Video");
        video.setFileSize(1024L);
        video.setFileType("video/mp4");
        video.setFileMd5(TEST_MD5);
        video.setOssKey(TEST_MD5);
        video.setStatus(0);
        video.setUploadUserId(TEST_USER_ID);
        video.setIsShared(0);
        video.setDeleted(0);
        videoMapper.insertVideo(video);

        Long videoId = video.getId();

        // 模拟创建 upload chunk 记录
        com.ruoyi.video.domain.UploadChunk chunk = new com.ruoyi.video.domain.UploadChunk();
        chunk.setUploadId("test-upload-id");
        chunk.setVideoId(videoId);
        chunk.setChunkIndex(0);
        chunk.setUploaded(0);
        uploadChunkMapper.insertUploadChunk(chunk);

        // 测试 abortUpload 方法
        assertDoesNotThrow(() -> {
            videoService.abortUpload(videoId, "test-upload-id");
        });

        // 验证视频记录已被删除
        Video deletedVideo = videoMapper.selectVideoById(videoId);
        assertNull(deletedVideo);
    }

    /**
     * 测试断点续传检查时处理 null uploadId 的场景
     */
    @Test
    @WithMockUser(username = "admin", roles = {"admin"})
    void testCheckFileWithCorruptedUploadRecord(@Autowired VideoController videoController) {
        // 创建一个状态为上传中但没有 upload chunk 记录的视频
        Video video = new Video();
        video.setTitle("Test Video");
        video.setFileSize(1024L);
        video.setFileType("video/mp4");
        video.setFileMd5(TEST_MD5);
        video.setOssKey(TEST_MD5);
        video.setStatus(0); // 上传中状态
        video.setUploadUserId(TEST_USER_ID);
        video.setIsShared(0);
        video.setDeleted(0);
        videoMapper.insertVideo(video);

        // 模拟 checkFile 请求
        Map<String, Object> params = new HashMap<>();
        params.put("fileMd5", TEST_MD5);
        params.put("fileSize", 1024L);
        params.put("title", "Test");
        params.put("fileType", "video/mp4");

        // 执行 checkFile - 不应该抛出异常
        AjaxResult result = videoController.checkFile(params);

        // 验证返回结果
        assertNotNull(result);
        assertEquals(200, result.get("code"));

        // 由于 uploadId 为 null，系统应该清理该记录并返回需要重新上传
        // 此时视频记录应该已被删除或状态已更新
        Video checkedVideo = videoMapper.selectByFileMd5(TEST_MD5);
        if (checkedVideo != null) {
            // 如果记录还在，检查状态是否正确处理
            assertNotEquals(0, checkedVideo.getStatus());
        }
    }
}

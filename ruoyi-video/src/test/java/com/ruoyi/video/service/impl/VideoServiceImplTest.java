package com.ruoyi.video.service.impl;

import com.ruoyi.video.domain.Video;
import com.ruoyi.video.domain.UploadChunk;
import com.ruoyi.video.mapper.UploadChunkMapper;
import com.ruoyi.video.mapper.UserStorageMapper;
import com.ruoyi.video.mapper.VideoMapper;
import com.ruoyi.video.service.IOssService;
import com.ruoyi.video.service.IStorageQuotaService;
import com.ruoyi.video.service.IThumbnailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * VideoServiceImpl 单元测试
 */
class VideoServiceImplTest {

    @InjectMocks
    private VideoServiceImpl videoService;

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private UploadChunkMapper uploadChunkMapper;

    @Mock
    private UserStorageMapper userStorageMapper;

    @Mock
    private IOssService ossService;

    @Mock
    private IStorageQuotaService storageQuotaService;

    @Mock
    private IThumbnailService thumbnailService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    /**
     * 测试 abortUpload 方法当 uploadId 为 null 时不会抛出异常
     */
    @Test
    void testAbortUploadWithNullUploadId() {
        // 准备测试数据
        Long videoId = 1L;
        String uploadId = null;
        String ossKey = "test-md5-key";

        Video video = new Video();
        video.setId(videoId);
        video.setOssKey(ossKey);
        video.setDeleted(0);

        // 设置 mock 行为
        when(videoMapper.selectVideoById(videoId)).thenReturn(video);

        // 执行测试 - 不应该抛出异常
        assertDoesNotThrow(() -> videoService.abortUpload(videoId, uploadId));

        // 验证行为
        verify(videoMapper).selectVideoById(videoId);
        verify(videoMapper).deleteVideoById(videoId);
        // uploadId 为 null 时不应调用 OSS abort 和 deleteByUploadId
        verify(ossService, never()).abortMultipartUpload(any(), any());
        verify(uploadChunkMapper, never()).deleteByUploadId(any());
    }

    /**
     * 测试 abortUpload 方法当 uploadId 为空字符串时不会抛出异常
     */
    @Test
    void testAbortUploadWithEmptyUploadId() {
        // 准备测试数据
        Long videoId = 1L;
        String uploadId = "";
        String ossKey = "test-md5-key";

        Video video = new Video();
        video.setId(videoId);
        video.setOssKey(ossKey);
        video.setDeleted(0);

        // 设置 mock 行为
        when(videoMapper.selectVideoById(videoId)).thenReturn(video);

        // 执行测试 - 不应该抛出异常
        assertDoesNotThrow(() -> videoService.abortUpload(videoId, uploadId));

        // 验证行为
        verify(videoMapper).selectVideoById(videoId);
        verify(videoMapper).deleteVideoById(videoId);
        // uploadId 为空时不应调用 OSS abort 和 deleteByUploadId
        verify(ossService, never()).abortMultipartUpload(any(), any());
        verify(uploadChunkMapper, never()).deleteByUploadId(any());
    }

    /**
     * 测试 abortUpload 方法当 uploadId 有效时正常执行
     */
    @Test
    void testAbortUploadWithValidUploadId() {
        // 准备测试数据
        Long videoId = 1L;
        String uploadId = "valid-upload-id";
        String ossKey = "test-md5-key";

        Video video = new Video();
        video.setId(videoId);
        video.setOssKey(ossKey);
        video.setDeleted(0);

        // 设置 mock 行为
        when(videoMapper.selectVideoById(videoId)).thenReturn(video);

        // 执行测试
        assertDoesNotThrow(() -> videoService.abortUpload(videoId, uploadId));

        // 验证行为
        verify(videoMapper).selectVideoById(videoId);
        verify(ossService).abortMultipartUpload(ossKey, uploadId);
        verify(uploadChunkMapper).deleteByUploadId(uploadId);
        verify(videoMapper).deleteVideoById(videoId);
    }

    /**
     * 测试 abortUpload 方法当视频不存在时不会执行任何操作
     */
    @Test
    void testAbortUploadWithNonExistentVideo() {
        // 准备测试数据
        Long videoId = 999L;
        String uploadId = "valid-upload-id";

        // 设置 mock 行为 - 视频不存在
        when(videoMapper.selectVideoById(videoId)).thenReturn(null);

        // 执行测试 - 不应该抛出异常
        assertDoesNotThrow(() -> videoService.abortUpload(videoId, uploadId));

        // 验证行为 - 不应调用任何后续方法
        verify(videoMapper).selectVideoById(videoId);
        verify(ossService, never()).abortMultipartUpload(any(), any());
        verify(uploadChunkMapper, never()).deleteByUploadId(any());
        verify(videoMapper, never()).deleteVideoById(any());
    }

    /**
     * 测试 abortUpload 方法当 OSS 操作失败时仍然删除数据库记录
     */
    @Test
    void testAbortUploadWhenOssFails() {
        // 准备测试数据
        Long videoId = 1L;
        String uploadId = "valid-upload-id";
        String ossKey = "test-md5-key";

        Video video = new Video();
        video.setId(videoId);
        video.setOssKey(ossKey);
        video.setDeleted(0);

        // 设置 mock 行为 - OSS 操作抛出异常
        when(videoMapper.selectVideoById(videoId)).thenReturn(video);
        doThrow(new RuntimeException("OSS operation failed"))
                .when(ossService).abortMultipartUpload(ossKey, uploadId);

        // 执行测试 - 不应抛出异常（因为有 try-catch）
        assertDoesNotThrow(() -> videoService.abortUpload(videoId, uploadId));

        // 验证行为 - 即使 OSS 失败，数据库记录仍应被删除
        verify(videoMapper).deleteVideoById(videoId);
    }
}

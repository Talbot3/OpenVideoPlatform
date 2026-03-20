package com.ruoyi.video.service.impl;

import com.ruoyi.video.config.OssConfig;
import com.ruoyi.video.service.IOssService;
import com.ruoyi.video.service.IThumbnailService;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URL;
import java.util.Date;

/**
 * JavaCV 视频缩略图服务实现
 * 使用 @Lazy 延迟初始化，避免启动时加载 FFmpeg 本地库
 *
 * @author ruoyi
 */
@Service
@Lazy
public class ThumbnailServiceImpl implements IThumbnailService {

    private static final Logger log = LoggerFactory.getLogger(ThumbnailServiceImpl.class);

    @Autowired
    private IOssService ossService;

    @Autowired
    private OssConfig ossConfig;

    static {
        // 设置日志级别，减少FFmpeg的日志输出
        avutil.av_log_set_level(avutil.AV_LOG_ERROR);
    }

    @Override
    public boolean generateThumbnail(InputStream videoInputStream, OutputStream outputStream,
                                     int width, int height, Double frameTime) {
        FFmpegFrameGrabber grabber = null;
        Java2DFrameConverter converter = null;
        File tempFile = null;

        try {
            // JavaCV 需要从文件或URL读取，先将输入流保存到临时文件
            tempFile = File.createTempFile("video_", ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = videoInputStream.read(buffer)) != -1) {
                    fos.write(buffer, 0, bytesRead);
                }
            }

            // 使用FFmpegFrameGrabber读取视频
            grabber = new FFmpegFrameGrabber(tempFile);
            grabber.start();

            // 获取视频总时长（微秒）
            long duration = grabber.getLengthInTime();
            if (duration <= 0) {
                duration = grabber.getFormatContext().duration();
            }

            // 确定截图时间点
            double targetTime;
            if (frameTime != null) {
                targetTime = frameTime * 1000000; // 转换为微秒
            } else {
                targetTime = duration / 2; // 默认中间帧
            }

            // 设置抓取位置
            grabber.setTimestamp((long) targetTime);

            // 抓取帧
            Frame frame = grabber.grabImage();
            if (frame == null) {
                log.error("无法抓取视频帧");
                return false;
            }

            // 转换为BufferedImage
            converter = new Java2DFrameConverter();
            BufferedImage originalImage = converter.getBufferedImage(frame);

            // 缩放图片
            BufferedImage thumbnail = resizeImage(originalImage, width, height);

            // 写入输出流（JPEG格式）
            ImageIO.write(thumbnail, "jpg", outputStream);

            log.info("缩略图生成成功，尺寸：{}x{}", width, height);
            return true;

        } catch (Exception e) {
            log.error("生成缩略图失败: {}", e.getMessage(), e);
            return false;
        } finally {
            // 清理资源
            if (converter != null) {
                try {
                    converter.close();
                } catch (Exception ignored) {}
            }
            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.release();
                } catch (Exception ignored) {}
            }
            // 删除临时文件
            if (tempFile != null && tempFile.exists()) {
                tempFile.delete();
            }
        }
    }

    @Override
    public String generateAndUploadThumbnail(String ossKey, String thumbnailKey, int width, int height) {
        try {
            log.info("开始生成缩略图，视频：{}，缩略图：{}", ossKey, thumbnailKey);

            // 获取视频下载URL
            URL videoUrl = ossService.getPresignedUrl(ossKey);

            // 下载视频并生成缩略图
            ByteArrayOutputStream thumbnailOutput = new ByteArrayOutputStream();
            boolean success;

            try (InputStream videoStream = videoUrl.openStream()) {
                success = generateThumbnail(videoStream, thumbnailOutput, width, height);
            }

            if (!success) {
                log.error("生成缩略图失败");
                return null;
            }

            // 上传到OSS
            byte[] thumbnailBytes = thumbnailOutput.toByteArray();
            // 这里需要实现上传到OSS的逻辑，可以通过OSS SDK直接上传
            // 暂时返回一个占位符URL
            log.info("缩略图生成完成，大小：{} bytes", thumbnailBytes.length);

            // TODO: 实现OSS上传逻辑
            return uploadThumbnailToOss(thumbnailKey, thumbnailBytes);

        } catch (Exception e) {
            log.error("生成并上传缩略图失败: {}", e.getMessage(), e);
            return null;
        }
    }

    /**
     * 缩放图片
     */
    private BufferedImage resizeImage(BufferedImage originalImage, int width, int height) {
        BufferedImage resizedImage = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D g = resizedImage.createGraphics();

        // 设置高质量渲染
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // 计算缩放比例，保持宽高比
        int originalWidth = originalImage.getWidth();
        int originalHeight = originalImage.getHeight();
        double scale = Math.min((double) width / originalWidth, (double) height / originalHeight);

        int newWidth = (int) (originalWidth * scale);
        int newHeight = (int) (originalHeight * scale);

        // 居中绘制
        int x = (width - newWidth) / 2;
        int y = (height - newHeight) / 2;

        // 填充黑色背景
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, width, height);

        // 绘制缩放后的图片
        g.drawImage(originalImage, x, y, newWidth, newHeight, null);
        g.dispose();

        return resizedImage;
    }

    /**
     * 上传缩略图到OSS
     */
    private String uploadThumbnailToOss(String thumbnailKey, byte[] data) {
        try {
            // 上传到OSS
            ossService.putObject(thumbnailKey, data, "image/jpeg");

            // 生成预签名URL
            URL presignedUrl = ossService.getPresignedUrl(thumbnailKey);
            return presignedUrl.toString();
        } catch (Exception e) {
            log.error("上传缩略图到OSS失败: {}", e.getMessage(), e);
            return null;
        }
    }
}

package com.ruoyi.video.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 视频模块定时任务配置
 * 启用 Spring 定时任务功能
 *
 * @author ruoyi
 */
@Configuration
@EnableScheduling
public class VideoScheduleConfig {
    // 启用 @Scheduled 注解支持
}

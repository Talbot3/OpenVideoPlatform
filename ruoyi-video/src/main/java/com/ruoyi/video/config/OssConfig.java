package com.ruoyi.video.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 阿里云OSS配置属性
 *
 * @author ruoyi
 */
@Configuration
@ConfigurationProperties(prefix = "aliyun.oss")
public class OssConfig {

    /** OSS端点，如 oss-cn-hangzhou.aliyuncs.com */
    private String endpoint;

    /** 访问密钥ID */
    private String accessKeyId;

    /** 访问密钥Secret */
    private String accessKeySecret;

    /** 存储桶名称 */
    private String bucketName;

    /** 预签名URL过期时间(分钟) */
    private Integer presignedUrlExpiration = 60;

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getAccessKeyId() {
        return accessKeyId;
    }

    public void setAccessKeyId(String accessKeyId) {
        this.accessKeyId = accessKeyId;
    }

    public String getAccessKeySecret() {
        return accessKeySecret;
    }

    public void setAccessKeySecret(String accessKeySecret) {
        this.accessKeySecret = accessKeySecret;
    }

    public String getBucketName() {
        return bucketName;
    }

    public void setBucketName(String bucketName) {
        this.bucketName = bucketName;
    }

    public Integer getPresignedUrlExpiration() {
        return presignedUrlExpiration;
    }

    public void setPresignedUrlExpiration(Integer presignedUrlExpiration) {
        this.presignedUrlExpiration = presignedUrlExpiration;
    }
}
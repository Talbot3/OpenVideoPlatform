package com.ruoyi.video.config;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.ClientBuilderConfiguration;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OSS 客户端配置
 */
@Configuration
public class OssClientConfig {

    private static final Logger log = LoggerFactory.getLogger(OssClientConfig.class);

    @Autowired
    private OssConfig ossConfig;

    private OSS ossClient;

    @Bean
    public OSS ossClient() {
        log.info("Initializing OSS client, endpoint: {}, bucket: {}",
            ossConfig.getEndpoint(), ossConfig.getBucketName());

        ClientBuilderConfiguration conf = new ClientBuilderConfiguration();
        conf.setCrcCheckEnabled(false); // 禁用 CRC 校验

        this.ossClient = new OSSClientBuilder().build(
            ossConfig.getEndpoint(),
            ossConfig.getAccessKeyId(),
            ossConfig.getAccessKeySecret(),
            conf
        );

        return this.ossClient;
    }

    @PreDestroy
    public void destroy() {
        if (ossClient != null) {
            log.info("Shutting down OSS client");
            ossClient.shutdown();
        }
    }
}
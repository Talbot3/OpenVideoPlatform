package com.ruoyi.video.service.impl;

import com.aliyun.oss.OSS;
import com.aliyun.oss.model.*;
import com.ruoyi.video.config.OssConfig;
import com.ruoyi.video.service.IOssService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 阿里云OSS存储服务实现
 * 使用服务器中转模式，隐藏OSS真实地址
 *
 * @author ruoyi
 */
@Service
public class OssServiceImpl implements IOssService {

    private static final Logger log = LoggerFactory.getLogger(OssServiceImpl.class);

    @Autowired
    private OssConfig ossConfig;

    @Autowired(required = false)
    private OSS ossClient;

    /**
     * 检查 OSS 客户端是否可用
     */
    private void checkOssClient() {
        if (ossClient == null) {
            throw new RuntimeException("OSS 服务未配置，请在 application.yml 中配置 aliyun.oss 相关参数");
        }
    }

    @Override
    public String initMultipartUpload(String ossKey) {
        checkOssClient();
        try {
            log.info("Initiating multipart upload for key: {}", ossKey);
            InitiateMultipartUploadRequest request = new InitiateMultipartUploadRequest(
                    ossConfig.getBucketName(),
                    ossKey
            );
            InitiateMultipartUploadResult result = ossClient.initiateMultipartUpload(request);
            log.info("Multipart upload initiated, uploadId: {}", result.getUploadId());
            return result.getUploadId();
        } catch (Exception e) {
            log.error("初始化分片上传失败: {}", e.getMessage(), e);
            throw new RuntimeException("初始化分片上传失败: " + e.getMessage());
        }
    }

    /**
     * 服务器中转上传分片
     */
    @Override
    public String uploadPart(String ossKey, String uploadId, int partNumber, byte[] data) {
        checkOssClient();
        try {
            log.info("Uploading part via server proxy, key: {}, partNumber: {}, size: {}",
                    ossKey, partNumber, data.length);

            UploadPartRequest request = new UploadPartRequest();
            request.setBucketName(ossConfig.getBucketName());
            request.setKey(ossKey);
            request.setUploadId(uploadId);
            request.setInputStream(new ByteArrayInputStream(data));
            request.setPartSize(data.length);
            request.setPartNumber(partNumber);
            // 不设置 MD5，OSS 会自动计算

            UploadPartResult result = ossClient.uploadPart(request);
            String etag = result.getPartETag().getETag();

            log.info("Part uploaded successfully via proxy, key: {}, partNumber: {}",
                    ossKey, partNumber);
            return etag;
        } catch (Exception e) {
            log.error("服务器中转上传分片失败: {}", e.getMessage(), e);
            throw new RuntimeException("上传分片失败: " + e.getMessage());
        }
    }

    @Override
    public boolean completeMultipartUpload(String ossKey, String uploadId, List<PartETag> parts) {
        checkOssClient();
        try {
            log.info("Completing multipart upload, key: {}, uploadId: {}, parts: {}", ossKey, uploadId, parts.size());

            List<com.aliyun.oss.model.PartETag> ossParts = new ArrayList<>();
            for (PartETag part : parts) {
                ossParts.add(new com.aliyun.oss.model.PartETag(part.getPartNumber(), part.getEtag()));
            }

            CompleteMultipartUploadRequest request = new CompleteMultipartUploadRequest(
                    ossConfig.getBucketName(),
                    ossKey,
                    uploadId,
                    ossParts
            );

            ossClient.completeMultipartUpload(request);
            log.info("Multipart upload completed successfully");
            return true;
        } catch (Exception e) {
            log.error("完成分片上传失败: {}", e.getMessage(), e);
            return false;
        }
    }

    @Override
    public void abortMultipartUpload(String ossKey, String uploadId) {
        if (ossClient == null) {
            log.warn("OSS 服务未配置，跳过取消分片上传");
            return;
        }
        try {
            log.info("Aborting multipart upload, key: {}, uploadId: {}", ossKey, uploadId);
            AbortMultipartUploadRequest request = new AbortMultipartUploadRequest(
                    ossConfig.getBucketName(),
                    ossKey,
                    uploadId
            );
            ossClient.abortMultipartUpload(request);
            log.info("Multipart upload aborted");
        } catch (Exception e) {
            log.error("取消分片上传失败: {}", e.getMessage(), e);
        }
    }

    @Override
    public List<PartETag> listUploadedParts(String ossKey, String uploadId) {
        checkOssClient();
        try {
            log.info("Listing uploaded parts, key: {}, uploadId: {}", ossKey, uploadId);
            List<PartETag> parts = new ArrayList<>();
            ListPartsRequest request = new ListPartsRequest(ossConfig.getBucketName(), ossKey, uploadId);
            PartListing partListing = ossClient.listParts(request);

            for (PartSummary part : partListing.getParts()) {
                parts.add(new PartETag(part.getPartNumber(), part.getETag()));
            }

            log.info("Found {} uploaded parts", parts.size());
            return parts;
        } catch (Exception e) {
            log.error("获取已上传分片列表失败: {}", e.getMessage(), e);
            return new ArrayList<>();
        }
    }

    @Override
    public URL getPresignedUrl(String ossKey) {
        checkOssClient();
        try {
            Date expiration = new Date(System.currentTimeMillis() + ossConfig.getPresignedUrlExpiration() * 60 * 1000L);
            URL url = ossClient.generatePresignedUrl(ossConfig.getBucketName(), ossKey, expiration);
            log.debug("Generated presigned URL");
            return url;
        } catch (Exception e) {
            log.error("获取预签名URL失败: {}", e.getMessage(), e);
            throw new RuntimeException("获取预签名URL失败: " + e.getMessage());
        }
    }

    @Override
    public void deleteObject(String ossKey) {
        if (ossClient == null) {
            log.warn("OSS 服务未配置，跳过删除对象");
            return;
        }
        try {
            ossClient.deleteObject(ossConfig.getBucketName(), ossKey);
            log.info("Object deleted: {}", ossKey);
        } catch (Exception e) {
            log.error("删除对象失败: {}", e.getMessage(), e);
        }
    }

    @Override
    public boolean objectExists(String ossKey) {
        if (ossClient == null) {
            return false;
        }
        try {
            return ossClient.doesObjectExist(ossConfig.getBucketName(), ossKey);
        } catch (Exception e) {
            log.error("检查对象是否存在失败: {}", e.getMessage(), e);
            return false;
        }
    }

    @Override
    public void putObject(String ossKey, byte[] data, String contentType) {
        checkOssClient();
        try {
            log.info("Uploading object to OSS, key: {}, size: {} bytes", ossKey, data.length);
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentLength(data.length);
            metadata.setContentType(contentType);
            ossClient.putObject(ossConfig.getBucketName(), ossKey, new ByteArrayInputStream(data), metadata);
            log.info("Object uploaded successfully: {}", ossKey);
        } catch (Exception e) {
            log.error("上传对象失败: {}", e.getMessage(), e);
            throw new RuntimeException("上传对象失败: " + e.getMessage());
        }
    }

    @Override
    public List<String> listObjects(String prefix) {
        if (ossClient == null) {
            return new ArrayList<>();
        }
        try {
            List<String> keys = new ArrayList<>();
            ObjectListing objectListing = ossClient.listObjects(ossConfig.getBucketName(), prefix);
            for (OSSObjectSummary objectSummary : objectListing.getObjectSummaries()) {
                keys.add(objectSummary.getKey());
            }
            return keys;
        } catch (Exception e) {
            log.error("列出对象失败: {}", e.getMessage(), e);
            return new ArrayList<>();
        }
    }

    @Override
    public byte[] getObject(String ossKey) {
        checkOssClient();
        try {
            log.debug("Getting object from OSS: {}", ossKey);
            OSSObject ossObject = ossClient.getObject(ossConfig.getBucketName(), ossKey);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int bytesRead;
            try (InputStream inputStream = ossObject.getObjectContent()) {
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    baos.write(buffer, 0, bytesRead);
                }
            }
            byte[] data = baos.toByteArray();
            log.debug("Got object from OSS: {}, size: {} bytes", ossKey, data.length);
            return data;
        } catch (Exception e) {
            log.error("获取对象失败: {}", ossKey, e);
            throw new RuntimeException("获取对象失败: " + e.getMessage());
        }
    }

    @Override
    public byte[] getObjectRange(String ossKey, long start, long end) {
        checkOssClient();
        try {
            log.debug("Getting object range from OSS: {}, bytes={}-{}", ossKey, start, end);
            GetObjectRequest request = new GetObjectRequest(ossConfig.getBucketName(), ossKey);
            request.setRange(start, end);
            OSSObject ossObject = ossClient.getObject(request);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int bytesRead;
            try (InputStream inputStream = ossObject.getObjectContent()) {
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    baos.write(buffer, 0, bytesRead);
                }
            }
            return baos.toByteArray();
        } catch (Exception e) {
            log.error("获取对象范围失败: {}, range={}-{}", ossKey, start, end, e);
            throw new RuntimeException("获取对象范围失败: " + e.getMessage());
        }
    }

    @Override
    public Map<String, Object> getObjectMetadata(String ossKey) {
        if (ossClient == null) {
            return null;
        }
        try {
            ObjectMetadata metadata = ossClient.getObjectMetadata(ossConfig.getBucketName(), ossKey);
            Map<String, Object> result = new HashMap<>();
            result.put("contentLength", metadata.getContentLength());
            result.put("contentType", metadata.getContentType());
            result.put("lastModified", metadata.getLastModified());
            result.put("etag", metadata.getETag());
            return result;
        } catch (Exception e) {
            log.error("获取对象元数据失败: {}", e.getMessage(), e);
            return null;
        }
    }
}

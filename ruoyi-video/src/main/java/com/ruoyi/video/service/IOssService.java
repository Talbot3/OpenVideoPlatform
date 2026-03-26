package com.ruoyi.video.service;

import java.net.URL;
import java.util.List;
import java.util.Map;

/**
 * OSS存储服务接口
 *
 * @author ruoyi
 */
public interface IOssService {

    /**
     * 初始化分片上传
     *
     * @param ossKey 对象存储键
     * @return uploadId
     */
    String initMultipartUpload(String ossKey);

    /**
     * 完成分片上传
     *
     * @param ossKey 对象存储键
     * @param uploadId 上传ID
     * @param parts 分片信息列表
     * @return 是否成功
     */
    boolean completeMultipartUpload(String ossKey, String uploadId, List<PartETag> parts);

    /**
     * 取消分片上传
     *
     * @param ossKey 对象存储键
     * @param uploadId 上传ID
     */
    void abortMultipartUpload(String ossKey, String uploadId);

    /**
     * 获取对象访问预签名URL
     *
     * @param ossKey 对象存储键
     * @return 预签名URL
     */
    URL getPresignedUrl(String ossKey);

    /**
     * 删除对象
     *
     * @param ossKey 对象存储键
     */
    void deleteObject(String ossKey);

    /**
     * 检查对象是否存在
     *
     * @param ossKey 对象存储键
     * @return 是否存在
     */
    boolean objectExists(String ossKey);

    /**
     * 列出已上传的分片
     *
     * @param ossKey 对象存储键
     * @param uploadId 上传ID
     * @return 已上传分片列表
     */
    List<PartETag> listUploadedParts(String ossKey, String uploadId);

    /**
     * 服务器中转上传分片
     *
     * @param ossKey 对象存储键
     * @param uploadId 上传ID
     * @param partNumber 分片编号
     * @param data 分片数据
     * @return 分片ETag
     */
    String uploadPart(String ossKey, String uploadId, int partNumber, byte[] data);

    /**
     * 上传字节数组到OSS
     *
     * @param ossKey 对象存储键
     * @param data 字节数组数据
     * @param contentType 内容类型
     */
    void putObject(String ossKey, byte[] data, String contentType);

    /**
     * 列出指定前缀的对象
     *
     * @param prefix 前缀
     * @return 对象键列表
     */
    List<String> listObjects(String prefix);

    /**
     * 获取对象元数据
     *
     * @param ossKey 对象存储键
     * @return 元数据
     */
    Map<String, Object> getObjectMetadata(String ossKey);

    /**
     * 获取对象内容
     *
     * @param ossKey 对象存储键
     * @return 对象内容字节数组
     */
    byte[] getObject(String ossKey);

    /**
     * 获取对象范围内容（支持 Range 请求）
     *
     * @param ossKey 对象存储键
     * @param start  起始字节位置
     * @param end    结束字节位置
     * @return 对象内容字节数组
     */
    byte[] getObjectRange(String ossKey, long start, long end);

    /**
     * 分片ETag信息
     */
    class PartETag {
        private int partNumber;
        private String etag;

        public PartETag(int partNumber, String etag) {
            this.partNumber = partNumber;
            this.etag = etag;
        }

        public int getPartNumber() {
            return partNumber;
        }

        public void setPartNumber(int partNumber) {
            this.partNumber = partNumber;
        }

        public String getEtag() {
            return etag;
        }

        public void setEtag(String etag) {
            this.etag = etag;
        }
    }
}

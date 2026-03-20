package com.ruoyi.video.domain;

import java.io.Serializable;
import java.util.Date;

/**
 * 分片上传记录表 upload_chunk
 *
 * @author ruoyi
 */
public class UploadChunk implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 记录ID */
    private Long id;

    /** S3上传ID */
    private String uploadId;

    /** 视频ID */
    private Long videoId;

    /** 分片索引 */
    private Integer chunkIndex;

    /** 分片大小(字节) */
    private Long chunkSize;

    /** 分片ETag */
    private String etag;

    /** 上传状态(0-未上传 1-已上传) */
    private Integer uploaded;

    /** 创建时间 */
    private Date createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUploadId() {
        return uploadId;
    }

    public void setUploadId(String uploadId) {
        this.uploadId = uploadId;
    }

    public Long getVideoId() {
        return videoId;
    }

    public void setVideoId(Long videoId) {
        this.videoId = videoId;
    }

    public Integer getChunkIndex() {
        return chunkIndex;
    }

    public void setChunkIndex(Integer chunkIndex) {
        this.chunkIndex = chunkIndex;
    }

    public Long getChunkSize() {
        return chunkSize;
    }

    public void setChunkSize(Long chunkSize) {
        this.chunkSize = chunkSize;
    }

    public String getEtag() {
        return etag;
    }

    public void setEtag(String etag) {
        this.etag = etag;
    }

    public Integer getUploaded() {
        return uploaded;
    }

    public void setUploaded(Integer uploaded) {
        this.uploaded = uploaded;
    }

    public Date getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
    }
}
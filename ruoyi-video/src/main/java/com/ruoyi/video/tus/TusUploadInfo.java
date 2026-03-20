package com.ruoyi.video.tus;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.Base64;

/**
 * Tus 上传信息
 */
public class TusUploadInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    private String id;
    private long offset;
    private Long length;
    private Map<String, String> metadata;
    private long creationTime;
    private Long expirationTime;

    public TusUploadInfo() {
        this.offset = 0;
        this.metadata = new HashMap<>();
        this.creationTime = System.currentTimeMillis();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public long getOffset() { return offset; }
    public void setOffset(long offset) { this.offset = offset; }

    public Long getLength() { return length; }
    public void setLength(Long length) { this.length = length; }

    public Map<String, String> getMetadata() { return metadata; }
    public void setMetadata(Map<String, String> metadata) { this.metadata = metadata; }

    public long getCreationTime() { return creationTime; }
    public void setCreationTime(long creationTime) { this.creationTime = creationTime; }

    public Long getExpirationTime() { return expirationTime; }
    public void setExpirationTime(Long expirationTime) { this.expirationTime = expirationTime; }

    public boolean isComplete() {
        return length != null && offset >= length;
    }

    public boolean isExpired() {
        return expirationTime != null && System.currentTimeMillis() > expirationTime;
    }
}
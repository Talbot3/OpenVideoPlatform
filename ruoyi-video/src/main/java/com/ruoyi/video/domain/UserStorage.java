package com.ruoyi.video.domain;

import java.io.Serializable;
import java.util.Date;

/**
 * 用户存储配额表 user_storage
 *
 * @author ruoyi
 */
public class UserStorage implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 记录ID */
    private Long id;

    /** 用户ID */
    private Long userId;

    /** 已使用存储量(字节) */
    private Long totalBytes;

    /** 配额限制(默认10GB) */
    private Long quotaBytes;

    /** 更新时间 */
    private Date updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getTotalBytes() {
        return totalBytes;
    }

    public void setTotalBytes(Long totalBytes) {
        this.totalBytes = totalBytes;
    }

    public Long getQuotaBytes() {
        return quotaBytes;
    }

    public void setQuotaBytes(Long quotaBytes) {
        this.quotaBytes = quotaBytes;
    }

    public Date getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Date updatedAt) {
        this.updatedAt = updatedAt;
    }

    /**
     * 获取已使用存储量(GB)
     */
    public double getUsedGB() {
        return totalBytes != null ? totalBytes / (1024.0 * 1024 * 1024) : 0;
    }

    /**
     * 获取配额限制(GB)
     */
    public double getQuotaGB() {
        return quotaBytes != null ? quotaBytes / (1024.0 * 1024 * 1024) : 10;
    }

    /**
     * 检查是否超出配额
     */
    public boolean isOverQuota() {
        return totalBytes != null && quotaBytes != null && totalBytes > quotaBytes;
    }
}
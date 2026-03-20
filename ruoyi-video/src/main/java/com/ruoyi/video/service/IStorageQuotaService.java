package com.ruoyi.video.service;

import com.ruoyi.video.domain.UserStorage;

import java.util.List;

/**
 * 存储配额服务接口
 *
 * @author ruoyi
 */
public interface IStorageQuotaService {

    /**
     * 获取用户存储信息
     */
    UserStorage getByUserId(Long userId);

    /**
     * 初始化用户存储配额
     */
    void initUserStorage(Long userId);

    /**
     * 检查用户是否有足够配额
     *
     * @param userId 用户ID
     * @param bytes 需要的字节数
     * @return 是否有足够配额
     */
    boolean hasQuota(Long userId, Long bytes);

    /**
     * 增加已使用存储量
     */
    void addUsedStorage(Long userId, Long bytes);

    /**
     * 减少已使用存储量
     */
    void reduceUsedStorage(Long userId, Long bytes);

    /**
     * 更新配额限制(管理员)
     */
    void updateQuota(Long userId, Long quotaBytes);

    /**
     * 重新计算用户已使用存储量
     */
    void recalculateUsedStorage(Long userId);

    /**
     * 获取所有用户存储信息
     */
    List<UserStorage> getAllUserStorage();
}
package com.ruoyi.video.service.impl;

import com.ruoyi.video.domain.UserStorage;
import com.ruoyi.video.mapper.UserStorageMapper;
import com.ruoyi.video.mapper.VideoMapper;
import com.ruoyi.video.service.IStorageQuotaService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

/**
 * 存储配额服务实现
 *
 * @author ruoyi
 */
@Service
public class StorageQuotaServiceImpl implements IStorageQuotaService {

    /** 默认配额10GB */
    private static final Long DEFAULT_QUOTA = 10L * 1024 * 1024 * 1024;

    @Autowired
    private UserStorageMapper userStorageMapper;

    @Autowired
    private VideoMapper videoMapper;

    @Override
    public UserStorage getByUserId(Long userId) {
        UserStorage storage = userStorageMapper.selectByUserId(userId);
        if (storage == null) {
            // 自动初始化
            initUserStorage(userId);
            storage = userStorageMapper.selectByUserId(userId);
        }
        return storage;
    }

    @Override
    public void initUserStorage(Long userId) {
        UserStorage existing = userStorageMapper.selectByUserId(userId);
        if (existing != null) {
            return;
        }

        UserStorage storage = new UserStorage();
        storage.setUserId(userId);
        storage.setTotalBytes(0L);
        storage.setQuotaBytes(DEFAULT_QUOTA);
        storage.setUpdatedAt(new Date());
        userStorageMapper.insertUserStorage(storage);
    }

    @Override
    public boolean hasQuota(Long userId, Long bytes) {
        UserStorage storage = getByUserId(userId);
        return storage.getTotalBytes() + bytes <= storage.getQuotaBytes();
    }

    @Override
    @Transactional
    public void addUsedStorage(Long userId, Long bytes) {
        UserStorage storage = getByUserId(userId);
        userStorageMapper.incrementUsedStorage(userId, bytes);
    }

    @Override
    @Transactional
    public void reduceUsedStorage(Long userId, Long bytes) {
        UserStorage storage = getByUserId(userId);
        long newTotal = Math.max(0, storage.getTotalBytes() - bytes);
        userStorageMapper.decrementUsedStorage(userId, bytes);
    }

    @Override
    @Transactional
    public void updateQuota(Long userId, Long quotaBytes) {
        UserStorage storage = getByUserId(userId);
        storage.setQuotaBytes(quotaBytes);
        storage.setUpdatedAt(new Date());
        userStorageMapper.updateUserStorage(storage);
    }

    @Override
    @Transactional
    public void recalculateUsedStorage(Long userId) {
        Long totalSize = videoMapper.sumFileSizeByUserId(userId);
        if (totalSize == null) {
            totalSize = 0L;
        }

        UserStorage storage = getByUserId(userId);
        storage.setTotalBytes(totalSize);
        storage.setUpdatedAt(new Date());
        userStorageMapper.updateUserStorage(storage);
    }

    @Override
    public List<UserStorage> getAllUserStorage() {
        return userStorageMapper.selectUserStorageList(new UserStorage());
    }
}
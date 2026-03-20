package com.ruoyi.video.controller;

import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.video.domain.UserStorage;
import com.ruoyi.video.service.IStorageQuotaService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 用户存储配额控制器
 *
 * @author ruoyi
 */
@RestController
@RequestMapping("/video/storage")
public class StorageController extends BaseController {

    @Autowired
    private IStorageQuotaService storageQuotaService;

    /**
     * 获取当前用户存储配额
     */
    @PreAuthorize("@ss.hasPermi('video:storage:list')")
    @GetMapping("/quota")
    public AjaxResult getMyQuota() {
        Long userId = SecurityUtils.getUserId();
        UserStorage storage = storageQuotaService.getByUserId(userId);

        Map<String, Object> data = new HashMap<>();
        data.put("usedBytes", storage.getTotalBytes());
        data.put("quotaBytes", storage.getQuotaBytes());
        data.put("usedGB", storage.getUsedGB());
        data.put("quotaGB", storage.getQuotaGB());
        data.put("availableBytes", storage.getQuotaBytes() - storage.getTotalBytes());
        data.put("isOverQuota", storage.isOverQuota());

        return success(data);
    }
}
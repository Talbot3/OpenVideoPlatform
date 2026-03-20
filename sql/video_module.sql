-- =============================================
-- 视频模块数据库表结构（包含断点续传、秒传、缩略图功能）
-- =============================================
use openvideo2;

-- 视频表
CREATE TABLE IF NOT EXISTS `video` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '视频ID',
    `title` VARCHAR(100) NOT NULL COMMENT '视频标题',
    `description` VARCHAR(500) DEFAULT NULL COMMENT '视频描述',
    `file_size` BIGINT NOT NULL COMMENT '文件大小(字节)',
    `file_type` VARCHAR(50) DEFAULT NULL COMMENT '文件类型',
    `file_md5` VARCHAR(32) DEFAULT NULL COMMENT '文件MD5（用于秒传和去重）',
    `oss_key` VARCHAR(255) NOT NULL COMMENT 'OSS存储键',
    `oss_bucket` VARCHAR(100) DEFAULT NULL COMMENT 'OSS上传ID（临时存储）',
    `status` TINYINT NOT NULL DEFAULT '0' COMMENT '状态(0-上传中 1-完成 2-失败)',
    `upload_user_id` BIGINT NOT NULL COMMENT '上传用户ID',
    `thumbnail_key` VARCHAR(255) DEFAULT NULL COMMENT '缩略图OSS键',
    `thumbnail_url` VARCHAR(500) DEFAULT NULL COMMENT '缩略图URL',
    `is_shared` TINYINT NOT NULL DEFAULT '0' COMMENT '是否共享文件(0-否 1-是)',
    `original_video_id` BIGINT DEFAULT NULL COMMENT '原始视频ID（共享文件指向的原文件）',
    `created_at` DATETIME NOT NULL COMMENT '创建时间',
    `updated_at` DATETIME DEFAULT NULL COMMENT '更新时间',
    `deleted` TINYINT NOT NULL DEFAULT '0' COMMENT '删除标志(0-存在 1-已删除)',
    PRIMARY KEY (`id`),
    KEY `idx_upload_user_id` (`upload_user_id`),
    KEY `idx_status` (`status`),
    KEY `idx_file_md5` (`file_md5`),
    KEY `idx_created_at` (`created_at`),
    KEY `idx_original_video_id` (`original_video_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='视频表';

-- 用户存储配额表
CREATE TABLE IF NOT EXISTS `video_user_storage` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT 'ID',
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `total_bytes` BIGINT NOT NULL DEFAULT '0' COMMENT '已使用字节数',
    `quota_bytes` BIGINT NOT NULL DEFAULT '10737418240' COMMENT '配额字节数（默认10GB）',
    `updated_at` DATETIME DEFAULT NULL COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_id` (`user_id`),
    KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户存储配额表';

-- 分片上传记录表（用于断点续传）
CREATE TABLE IF NOT EXISTS `video_upload_chunk` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT 'ID',
    `upload_id` VARCHAR(100) NOT NULL COMMENT 'OSS上传ID',
    `video_id` BIGINT NOT NULL COMMENT '视频ID',
    `chunk_index` INT NOT NULL DEFAULT '0' COMMENT '分片索引',
    `chunk_size` BIGINT DEFAULT '0' COMMENT '分片大小(字节)',
    `etag` VARCHAR(100) DEFAULT NULL COMMENT '分片ETag',
    `uploaded` TINYINT NOT NULL DEFAULT '0' COMMENT '是否已上传(0-否 1-是)',
    `created_at` DATETIME NOT NULL COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_upload_id` (`upload_id`),
    KEY `idx_video_id` (`video_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分片上传记录表';

-- =============================================
-- 权限菜单 SQL
-- =============================================

-- 插入视频管理菜单
INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '视频管理', 0, 5, 'video', NULL, 'M', '0', '', 'video', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_name` = '视频管理' AND `parent_id` = 0);

SET @video_menu_id = LAST_INSERT_ID();

-- 如果菜单已存在，获取其ID
SET @video_menu_id = (SELECT `menu_id` FROM `sys_menu` WHERE `menu_name` = '视频管理' AND `parent_id` = 0);

-- 视频列表菜单
INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '视频列表', @video_menu_id, 1, 'video', 'video/video/index', 'C', '0', 'video:video:list', 'list', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_name` = '视频列表' AND `parent_id` = @video_menu_id);

-- 存储配额菜单
INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '存储管理', @video_menu_id, 2, 'storage', 'video/storage/index', 'C', '0', 'video:storage:list', 'chart', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_name` = '存储管理' AND `parent_id` = @video_menu_id);

-- 获取视频列表菜单ID
SET @video_list_menu_id = (SELECT `menu_id` FROM `sys_menu` WHERE `menu_name` = '视频列表' AND `parent_id` = @video_menu_id);

-- 视频权限按钮
INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '视频查询', @video_list_menu_id, 1, 'F', '0', 'video:video:list', '#', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `perms` = 'video:video:list' AND `parent_id` = @video_list_menu_id);

INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '视频详情', @video_list_menu_id, 2, 'F', '0', 'video:video:query', '#', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `perms` = 'video:video:query' AND `parent_id` = @video_list_menu_id);

INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '视频上传', @video_list_menu_id, 3, 'F', '0', 'video:video:upload', '#', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `perms` = 'video:video:upload' AND `parent_id` = @video_list_menu_id);

INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '视频编辑', @video_list_menu_id, 4, 'F', '0', 'video:video:edit', '#', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `perms` = 'video:video:edit' AND `parent_id` = @video_list_menu_id);

INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '视频删除', @video_list_menu_id, 5, 'F', '0', 'video:video:remove', '#', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `perms` = 'video:video:remove' AND `parent_id` = @video_list_menu_id);

INSERT INTO `sys_menu` (`menu_name`, `parent_id`, `order_num`, `menu_type`, `visible`, `perms`, `icon`, `create_time`)
SELECT '视频播放', @video_list_menu_id, 6, 'F', '0', 'video:video:play', '#', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `perms` = 'video:video:play' AND `parent_id` = @video_list_menu_id);

-- =============================================
-- 角色初始化（上传者、观看者）
-- =============================================

-- 上传者角色
INSERT INTO `sys_role` (`role_name`, `role_key`, `role_sort`, `data_scope`, `status`, `create_time`)
SELECT '上传者', 'uploader', 3, '2', '0', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_role` WHERE `role_key` = 'uploader');

-- 观看者角色
INSERT INTO `sys_role` (`role_name`, `role_key`, `role_sort`, `data_scope`, `status`, `create_time`)
SELECT '观看者', 'viewer', 4, '2', '0', NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_role` WHERE `role_key` = 'viewer');

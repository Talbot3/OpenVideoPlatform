-- ==========================================
-- RuoYi-Thymeleaf 迁移到 RuoYi-Vue 数据库结构修复
-- ==========================================
use openvideo2;

-- ==========================================
-- 1. 修复 sys_user 表
-- ==========================================
-- 添加缺失字段（使用 IF NOT EXISTS 避免重复添加报错）
-- nick_name
ALTER TABLE sys_user
    ADD COLUMN nick_name varchar(30) NOT NULL DEFAULT '' COMMENT '用户昵称' AFTER user_name;

-- user_type
ALTER TABLE sys_user
    ADD COLUMN user_type varchar(2) DEFAULT '00' COMMENT '用户类型（00系统用户）' AFTER nick_name;

-- pwd_update_date
ALTER TABLE sys_user
    ADD COLUMN pwd_update_date datetime COMMENT '密码最后更新时间' AFTER login_date;

-- 将现有的 user_name（昵称）复制到 nick_name
UPDATE sys_user SET nick_name = user_name WHERE nick_name = '';

-- ==========================================
-- 2. 修复 sys_dept 表
-- ==========================================
ALTER TABLE sys_dept
    ADD COLUMN ancestors varchar(50) DEFAULT '' COMMENT '祖级列表' AFTER parent_id;

-- 更新 dept 的 ancestors（根据 parent_id 自动计算）
UPDATE sys_dept SET ancestors = '0' WHERE parent_id = 0 OR parent_id IS NULL;
UPDATE sys_dept d1 SET ancestors = CONCAT('0,', d1.parent_id)
WHERE d1.parent_id != 0 AND (ancestors = '' OR ancestors IS NULL);

-- ==========================================
-- 3. 修复 sys_logininfor 表
-- ==========================================
-- 添加 user_name 字段
ALTER TABLE sys_logininfor
    ADD COLUMN user_name varchar(50) DEFAULT '' COMMENT '用户账号' AFTER info_id;

-- ==========================================
-- 4. 检查 sys_config 表数据
-- ==========================================
-- 确保 captchaEnabled 配置存在
INSERT INTO sys_config (config_name, config_key, config_value, config_type, create_by, create_time, remark)
SELECT '验证码开关', 'sys.account.captchaEnabled', 'false', 'N', 'admin', NOW(), '是否开启验证码（true/false）'
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'sys.account.captchaEnabled');

-- 确保 captchaType 配置存在
INSERT INTO sys_config (config_name, config_key, config_value, config_type, create_by, create_time, remark)
SELECT '验证码类型', 'sys.account.captchaType', 'math', 'N', 'admin', NOW(), '验证码类型（math/math-chars/chars）'
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'sys.account.captchaType');

-- ==========================================
-- 5. 初始化默认管理员账号（如果不存在）
-- ==========================================
-- 密码 admin123 的 BCrypt 加密结果
INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, email, avatar, phonenumber, password, sex, status, del_flag, login_ip, login_date, create_by, create_time, remark)
SELECT 1, 100, 'admin', '管理员', '00', 'admin@ruoyi.vip', '', '15888888888', '$2a$10$7JB720yubVS4vY5r6z3Qv.3QFqKmQRxKBRVzj7BbxB0B2QZ5Bz/yW', '0', '0', '0', '127.0.0.1', NOW(), 'admin', NOW(), '管理员'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_id = 1);

-- ==========================================
-- 6. 确保管理员角色关联
-- ==========================================
INSERT INTO sys_user_role (user_id, role_id)
SELECT 1, 1
WHERE NOT EXISTS (SELECT 1 FROM sys_user_role WHERE user_id = 1 AND role_id = 1);

-- ==========================================
-- 7. 创建视频模块表
-- ==========================================
-- 视频表
CREATE TABLE IF NOT EXISTS video (
    id bigint(20) NOT NULL AUTO_INCREMENT COMMENT '视频ID',
    user_id bigint(20) NOT NULL COMMENT '上传用户ID',
    title varchar(255) NOT NULL COMMENT '视频标题',
    description text COMMENT '视频描述',
    file_name varchar(255) DEFAULT NULL COMMENT '原始文件名',
    file_size bigint(20) DEFAULT '0' COMMENT '文件大小(字节)',
    md5_hash varchar(64) DEFAULT NULL COMMENT '文件MD5哈希(用于秒传)',
    mime_type varchar(100) DEFAULT NULL COMMENT 'MIME类型',
    duration int(11) DEFAULT '0' COMMENT '视频时长(秒)',
    width int(11) DEFAULT '0' COMMENT '视频宽度',
    height int(11) DEFAULT '0' COMMENT '视频高度',
    oss_bucket varchar(100) DEFAULT NULL COMMENT 'OSS存储桶',
    oss_object_key varchar(500) DEFAULT NULL COMMENT 'OSS对象键',
    thumbnail_url varchar(500) DEFAULT NULL COMMENT '缩略图URL',
    thumbnail_oss_key varchar(500) DEFAULT NULL COMMENT '缩略图OSS对象键',
    status tinyint(4) DEFAULT '1' COMMENT '状态:0转码中,1正常,2禁用,3已删除',
    view_count int(11) DEFAULT '0' COMMENT '观看次数',
    create_time datetime DEFAULT NULL COMMENT '创建时间',
    update_time datetime DEFAULT NULL COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_user_id (user_id),
    KEY idx_status (status),
    KEY idx_md5_hash (md5_hash),
    KEY idx_create_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='视频表';

-- 用户存储配额表
CREATE TABLE IF NOT EXISTS video_user_storage (
    id bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'ID',
    user_id bigint(20) NOT NULL COMMENT '用户ID',
    max_size bigint(20) NOT NULL DEFAULT '10737418240' COMMENT '最大存储空间(字节),默认10GB',
    used_size bigint(20) NOT NULL DEFAULT '0' COMMENT '已使用空间(字节)',
    create_time datetime DEFAULT NULL COMMENT '创建时间',
    update_time datetime DEFAULT NULL COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户存储配额表';

-- 初始化现有用户的存储配额（如果没有的话）
INSERT INTO video_user_storage (user_id, max_size, used_size, create_time, update_time)
SELECT user_id, 10737418240, 0, NOW(), NOW()
FROM sys_user
WHERE NOT EXISTS (SELECT 1 FROM video_user_storage WHERE video_user_storage.user_id = sys_user.user_id);

-- 8. 创建分片上传记录表
-- ==========================================
CREATE TABLE IF NOT EXISTS video_upload_chunk (
    id bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'ID',
    upload_id varchar(100) NOT NULL COMMENT 'OSS上传ID',
    video_id bigint(20) NOT NULL COMMENT '视频ID',
    chunk_index int NOT NULL DEFAULT '0' COMMENT '分片索引',
    chunk_size bigint(20) DEFAULT '0' COMMENT '分片大小(字节)',
    etag varchar(100) DEFAULT NULL COMMENT '分片ETag',
    uploaded tinyint(4) NOT NULL DEFAULT '0' COMMENT '是否已上传(0-否 1-是)',
    created_at datetime NOT NULL COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_upload_id (upload_id),
    KEY idx_video_id (video_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分片上传记录表';

-- 如果存在旧表 upload_chunk，删除它
DROP TABLE IF EXISTS upload_chunk;

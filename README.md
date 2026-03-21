<p align="center">
	<img alt="logo" src="https://oscimg.oschina.net/oscnet/up-d3d0a9303e11d522a06cd263f3079027715.png">
</p>
<h1 align="center" style="margin: 30px 0 30px; font-weight: bold;">OpenVideoPlatform v1.0.0</h1>
<h4 align="center">基于 RuoYi-Vue 扩展的开源视频平台</h4>
<p align="center">
	<a href="https://github.com/Talbot3/OpenVideoPlatform"><img src="https://img.shields.io/badge/Project-OpenVideoPlatform-brightgreen.svg"></a>
	<a href="https://gitee.com/y_project/RuoYi-Vue"><img src="https://img.shields.io/badge/RuoYi-v3.9.1-blue.svg"></a>
	<a href="https://github.com/Talbot3/OpenVideoPlatform/blob/master/LICENSE"><img src="https://img.shields.io/github/license/mashape/apistatus.svg"></a>
</p>

## 项目简介

**OpenVideoPlatform** 是一个基于 [RuoYi-Vue](https://gitee.com/y_project/RuoYi-Vue) 开源快速开发平台扩展实现的视频管理平台，专注于视频文件的上传、存储、管理和播放。

本项目在 RuoYi-Vue 基础上新增了完整的视频模块，支持大文件断点续传、秒传、OSS 云存储等功能。

### 核心特性

- **Tus 协议上传** - 实现 tus v1.0.0 协议，支持大文件断点续传
- **秒传功能** - 基于 MD5 文件去重，相同文件秒传
- **OSS 存储** - 阿里云 OSS 对象存储，文件唯一性保证
- **存储配额** - 用户存储配额管理
- **缩略图生成** - 自动生成视频缩略图
- **视频权限** - 基于角色的视频访问控制

### 技术栈

**后端**
- Spring Boot 4.x (JDK 17+)
- Spring Security + JWT
- MyBatis + MySQL
- Redis 缓存
- 阿里云 OSS
- Tus 协议

**前端**
- Vue 2.6 + Element UI
- Uppy 上传组件 (@uppy/tus)
- Axios

## 项目结构

```
OpenVideoPlatform/
├── ruoyi-admin/          # 主应用入口模块
├── ruoyi-framework/      # 框架核心（配置、安全、拦截器等）
├── ruoyi-system/         # 系统业务模块
├── ruoyi-quartz/         # 定时任务模块
├── ruoyi-generator/      # 代码生成模块
├── ruoyi-common/         # 通用工具模块
├── ruoyi-video/          # 视频模块（新增）⭐
│   ├── controller/       # 视频控制器
│   ├── service/          # 视频服务
│   ├── tus/              # Tus 协议实现
│   │   ├── TusController.java       # Tus 控制器
│   │   ├── TusStorageService.java   # 临时存储服务
│   │   ├── TusUploadProcessor.java  # 异步处理服务
│   │   └── TusUploadInfo.java       # 上传信息实体
│   ├── config/           # OSS 配置
│   └── domain/           # 视频实体
├── ruoyi-ui/             # Vue 前端项目
│   └── src/views/video/  # 视频管理页面
└── sql/                  # 数据库 SQL 脚本
```

## 快速开始

### 环境要求

- JDK 17+
- Node.js 16+
- MySQL 8.0+
- Redis 6.0+

### 后端启动

```bash
# 1. 创建数据库并导入 SQL
mysql -u root -p < sql/ry_20250522.sql
mysql -u root -p < sql/video_module.sql

# 2. 修改数据库配置
# 编辑 ruoyi-admin/src/main/resources/application-druid.yml

# 3. 配置 OSS
# 编辑 ruoyi-admin/src/main/resources/application.yml 中的 OSS 配置

# 4. 编译运行
mvn clean install
cd ruoyi-admin && mvn spring-boot:run
```

### 前端启动

```bash
cd ruoyi-ui
npm install
npm run dev
```

访问 http://localhost 访问系统。

## 视频模块功能

### Tus 上传协议

支持 tus v1.0.0 协议核心功能：

| 方法 | 说明 |
|------|------|
| OPTIONS | 获取服务器能力 |
| POST | 创建新上传 |
| HEAD | 获取上传状态 |
| PATCH | 上传数据 |
| DELETE | 取消上传 |

### 上传优化

| 功能 | 说明 |
|------|------|
| 文件类型校验 | 仅支持 MP4, AVI, MOV, MKV |
| 秒传 | MD5 已存在时跳过上传 |
| OSS 唯一性 | 相同 MD5 文件只存储一份 |
| 存储配额 | 检查用户配额 |
| 异步处理 | OSS 上传异步执行，不阻塞前端 |

## 致谢

本项目基于以下开源项目：

- [RuoYi-Vue](https://gitee.com/y_project/RuoYi-Vue) - 后台管理框架
- [Uppy](https://uppy.io/) - 文件上传组件
- [Tus](https://tus.io/) - 开放可恢复文件上传协议

## 许可证

本项目遵循 MIT 许可证，同时保留 RuoYi 原始许可协议。

---

## RuoYi 原版说明

若依是一套全部开源的快速开发平台，毫无保留给个人及企业免费使用。

* 前端采用Vue、Element UI。
* 后端采用Spring Boot、Spring Security、Redis & Jwt。
* 权限认证使用Jwt，支持多终端认证系统。
* 支持加载动态权限菜单，多方式轻松权限控制。
* 高效率开发，使用代码生成器可以一键生成前后端代码。

### RuoYi 内置功能

1.  用户管理：用户是系统操作者，该功能主要完成系统用户配置。
2.  部门管理：配置系统组织机构（公司、部门、小组），树结构展现支持数据权限。
3.  岗位管理：配置系统用户所属担任职务。
4.  菜单管理：配置系统菜单，操作权限，按钮权限标识等。
5.  角色管理：角色菜单权限分配、设置角色按机构进行数据范围权限划分。
6.  字典管理：对系统中经常使用的一些较为固定的数据进行维护。
7.  参数管理：对系统动态配置常用参数。
8.  通知公告：系统通知公告信息发布维护。
9.  操作日志：系统正常操作日志记录和查询；系统异常信息日志记录和查询。
10. 登录日志：系统登录日志记录查询包含登录异常。
11. 在线用户：当前系统中活跃用户状态监控。
12. 定时任务：在线（添加、修改、删除)任务调度包含执行结果日志。
13. 代码生成：前后端代码的生成（java、html、xml、sql）支持CRUD下载。
14. 系统接口：根据业务代码自动生成相关的api接口文档。
15. 服务监控：监视当前系统CPU、内存、磁盘、堆栈等相关信息。
16. 缓存监控：对系统的缓存信息查询，命令统计等。
17. 在线构建器：拖动表单元素生成相应的HTML代码。
18. 连接池监视：监视当前系统数据库连接池状态，可进行分析SQL找出系统性能瓶颈。

### RuoYi 相关链接

- 演示地址：http://vue.ruoyi.vip
- 文档地址：http://doc.ruoyi.vip
- 原项目地址：https://gitee.com/y_project/RuoYi-Vue
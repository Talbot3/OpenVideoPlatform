# OpenVideoPlatform 前端

基于 [RuoYi-Vue](https://gitee.com/y_project/RuoYi-Vue) 扩展的视频管理平台前端项目。

## 技术栈

- **Vue 2.6** - 渐进式 JavaScript 框架
- **Element UI 2.15** - Vue 2.0 组件库
- **Vuex 3.6** - 状态管理
- **Vue Router 3.4** - 路由管理
- **Axios 0.28** - HTTP 请求库
- **Uppy** - 文件上传组件，支持 Tus 协议

## 新增功能

### 视频模块

- **Tus 协议上传** - 基于 @uppy/tus 实现大文件断点续传
- **视频管理** - 视频列表、详情、删除
- **缩略图预览** - 自动生成视频缩略图

## 开发

```bash
# 克隆项目
git clone https://github.com/Talbot3/OpenVideoPlatform

# 进入项目目录
cd ruoyi-ui

# 安装依赖
npm install

# 建议使用国内镜像加速
npm install --registry=https://registry.npmmirror.com

# 启动服务
npm run dev
```

浏览器访问 http://localhost:80

## 发布

```bash
# 构建测试环境
npm run build:stage

# 构建生产环境
npm run build:prod
```

## 目录结构

```
src/
├── api/                 # API 接口
│   └── video/           # 视频模块 API
├── views/               # 页面组件
│   └── video/           # 视频管理页面
│       └── index.vue    # 视频上传与管理
├── components/          # 公共组件
├── utils/               # 工具函数
│   ├── video.js         # 视频工具函数
│   └── sse.js           # SSE 工具
└── store/               # Vuex 状态管理
```

## 相关链接

- [后端项目](https://github.com/Talbot3/OpenVideoPlatform)
- [RuoYi-Vue 原项目](https://gitee.com/y_project/RuoYi-Vue)
- [Uppy 文档](https://uppy.io/docs/)
- [Tus 协议](https://tus.io/)
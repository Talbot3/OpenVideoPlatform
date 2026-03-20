<template>
  <div class="uppy-upload-container">
    <div ref="dashboardContainer" class="uppy-dashboard-wrapper"></div>
  </div>
</template>

<script>
import Uppy from '@uppy/core'
import Dashboard from '@uppy/dashboard'
import ThumbnailGenerator from '@uppy/thumbnail-generator'
import Tus from '@uppy/tus'
import zh_CN from '@uppy/locales/lib/zh_CN'

import '@uppy/core/dist/style.min.css'
import '@uppy/dashboard/dist/style.min.css'

import { getStorageQuota } from '@/api/video/storage'

export default {
  name: 'UppyUpload',

  props: {
    // 是否显示 Dashboard
    inline: {
      type: Boolean,
      default: true
    },
    // 宽度
    width: {
      type: [Number, String],
      default: 700
    },
    // 高度
    height: {
      type: [Number, String],
      default: 500
    },
    // 主题
    theme: {
      type: String,
      default: 'light' // 'light' | 'dark'
    },
    // 最大文件数量
    maxNumberOfFiles: {
      type: Number,
      default: 20
    },
    // 最大文件大小（字节）
    maxFileSize: {
      type: Number,
      default: 2 * 1024 * 1024 * 1024 // 2GB
    },
    // 允许的文件类型
    allowedFileTypes: {
      type: Array,
      default: () => ['video/*']
    },
    // 是否自动上传
    autoProceed: {
      type: Boolean,
      default: false
    },
    // 是否显示元数据编辑
    metaFields: {
      type: Array,
      default: () => [
        { id: 'title', name: '视频标题', placeholder: '请输入视频标题' },
        { id: 'description', name: '视频描述', placeholder: '请输入视频描述（可选）' }
      ]
    },
    // 是否禁用
    disabled: {
      type: Boolean,
      default: false
    }
  },

  data() {
    return {
      uppy: null,
      storage: {
        usedBytes: 0,
        quotaBytes: 0,
        availableBytes: 0
      }
    }
  },

  computed: {
    normalizedWidth() {
      return typeof this.width === 'number' ? `${this.width}px` : this.width
    },
    normalizedHeight() {
      return typeof this.height === 'number' ? `${this.height}px` : this.height
    }
  },

  mounted() {
    this.initUppy()
    this.getStorageInfo()
  },

  beforeDestroy() {
    this.destroyUppy()
  },

  methods: {
    /**
     * 初始化 Uppy
     */
    initUppy() {
      // 创建 Uppy 实例
      this.uppy = new Uppy({
        id: 'video-uploader',
        autoProceed: this.autoProceed,
        allowMultipleUploadBatches: true,
        debug: false,
        restrictions: {
          maxFileSize: this.maxFileSize,
          maxNumberOfFiles: this.maxNumberOfFiles,
          allowedFileTypes: this.allowedFileTypes
        },
        meta: {
          title: '',
          description: ''
        },
        locale: zh_CN,
        onBeforeFileAdded: (currentFile, files) => {
          // 检查存储配额
          if (this.storage.availableBytes < currentFile.size) {
            this.$message.error('存储空间不足，请清理视频或联系管理员扩容')
            return false
          }
          return true
        },
        onBeforeUpload: (files) => {
          // 检查总大小
          const totalSize = Object.values(files).reduce((sum, file) => sum + file.size, 0)
          if (this.storage.availableBytes < totalSize) {
            this.$message.error('存储空间不足，无法上传这些文件')
            return false
          }
          return true
        }
      })

      // 使用 Dashboard UI
      this.uppy.use(Dashboard, {
        target: this.$refs.dashboardContainer,
        inline: this.inline,
        width: this.normalizedWidth,
        height: this.normalizedHeight,
        theme: this.theme,
        showProgressDetails: true,
        hideUploadButton: false,
        hideRetryButton: false,
        hidePauseResumeButton: false,
        hideCancelButton: false,
        showLinkToFileUploadResult: false,
        showRemoveButtonAfterComplete: true,
        closeModalOnClickOutside: false,
        closeAfterFinish: false,
        disablePageScrollWhenModalOpen: true,
        animateOpenClose: true,
        proudlyDisplayPoweredByUppy: false,
        showSelectedFiles: true,
        metaFields: this.metaFields,
        disabled: this.disabled,
        note: `支持 mp4、avi、mov、mkv 等常见视频格式，单文件最大 2GB`
      })

      // 使用缩略图生成器
      this.uppy.use(ThumbnailGenerator, {
        thumbnailWidth: 200,
        thumbnailHeight: 200,
        thumbnailType: 'image/jpeg',
        waitForThumbnailsBeforeUpload: false
      })

      // 使用 Tus 上传插件
      this.uppy.use(Tus, {
        endpoint: process.env.VUE_APP_BASE_API + '/tus', // Tus 服务端地址（不带尾随斜杠）
        chunkSize: 5 * 1024 * 1024, // 5MB 分片
        retryDelays: [0, 1000, 3000, 5000], // 重试延迟
        limit: 3, // 并发上传数
        headers: () => {
          // 返回额外的请求头
          const token = this.$store.getters.token
          return {
            'Authorization': token ? 'Bearer ' + token : ''
          }
        },
        onAfterResponse: (req, res) => {
          // 从响应头获取上传信息
          const videoId = res.getHeader('X-Video-Id')
          if (videoId) {
            // 存储视频ID用于后续引用
            const file = this.uppy.getFile(req.getHeader('X-Upload-Id'))
            if (file) {
              this.uppy.setFileMeta(file.id, { videoId })
            }
          }
        }
      })

      // 修正 Tus 上传 URL：监听 post-create-upload 事件，修正 uploadUrl
      this.uppy.on('post-create-upload', (file, uploadURL) => {
        // uploadURL 是后端返回的 Location，需要添加 API 前缀
        if (uploadURL && uploadURL.startsWith('/tus/')) {
          const correctedUrl = process.env.VUE_APP_BASE_API + uploadURL
          // 更新文件的 tus.uploadUrl
          this.uppy.setFileState(file.id, {
            tus: {
              ...file.tus,
              uploadUrl: correctedUrl
            }
          })
          console.log('[Uppy] 修正上传 URL:', uploadURL, '->', correctedUrl)
        }
      })

      // 监听事件
      this.setupEventListeners()
    },

    /**
     * 设置事件监听
     */
    setupEventListeners() {
      // 文件添加
      this.uppy.on('file-added', (file) => {
        console.log('[Uppy] 文件添加:', file.name)

        // 自动设置标题
        if (!file.meta.title) {
          this.uppy.setFileMeta(file.id, {
            title: file.name.replace(/\.[^/.]+$/, '').substring(0, 100)
          })
        }
      })

      // 文件移除
      this.uppy.on('file-removed', (file) => {
        console.log('[Uppy] 文件移除:', file.name)
        this.$emit('file-removed', file)
      })

      // 上传开始
      this.uppy.on('upload', (data) => {
        console.log('[Uppy] 上传开始:', data)
        this.$emit('upload-start', data)
      })

      // 上传进度
      this.uppy.on('upload-progress', (file, progress) => {
        this.$emit('upload-progress', {
          file,
          progress: progress.progress,
          bytesUploaded: progress.bytesUploaded,
          bytesTotal: progress.bytesTotal
        })
      })

      // 上传成功
      this.uppy.on('upload-success', (file, response) => {
        console.log('[Uppy] 上传成功:', file.name, response)

        this.$message.success(`文件 "${file.name}" 上传成功`)

        this.$emit('upload-success', {
          file,
          uploadUrl: response.uploadURL,
          videoId: file.meta.videoId
        })

        // 刷新存储信息
        this.getStorageInfo()
      })

      // 上传错误
      this.uppy.on('upload-error', (file, error, response) => {
        console.error('[Uppy] 上传错误:', file.name, error)
        this.$message.error(`文件 "${file.name}" 上传失败: ${error.message}`)
        this.$emit('upload-error', { file, error })
      })

      // 上传完成（所有文件）
      this.uppy.on('complete', (result) => {
        console.log('[Uppy] 上传完成:', result)
        this.$emit('complete', result)
      })

      // 上传取消
      this.uppy.on('cancel-all', () => {
        console.log('[Uppy] 取消所有上传')
        this.$emit('cancel-all')
      })

      // 缩略图生成
      this.uppy.on('thumbnail:generated', (file, preview) => {
        console.log('[Uppy] 缩略图生成:', file.name)
      })
    },

    /**
     * 获取存储配额信息
     */
    async getStorageInfo() {
      try {
        const response = await getStorageQuota()
        if (response.code === 200) {
          this.storage = response.data
        }
      } catch (error) {
        console.error('获取存储信息失败:', error)
      }
    },

    /**
     * 销毁 Uppy
     */
    destroyUppy() {
      if (this.uppy) {
        this.uppy.close()
        this.uppy = null
      }
    },

    /**
     * 手动开始上传
     */
    upload() {
      if (this.uppy) {
        this.uppy.upload()
      }
    },

    /**
     * 取消所有上传
     */
    cancelAll() {
      if (this.uppy) {
        this.uppy.cancelAll()
      }
    },

    /**
     * 获取所有文件
     */
    getFiles() {
      return this.uppy ? this.uppy.getFiles() : []
    },

    /**
     * 添加文件
     */
    addFile(file) {
      if (this.uppy) {
        try {
          this.uppy.addFile({
            name: file.name,
            type: file.type,
            data: file,
            source: 'Local',
            isRemote: false
          })
        } catch (error) {
          console.error('添加文件失败:', error)
        }
      }
    },

    /**
     * 移除文件
     */
    removeFile(fileId) {
      if (this.uppy) {
        this.uppy.removeFile(fileId)
      }
    },

    /**
     * 暂停上传
     */
    pauseUpload(fileId) {
      if (this.uppy) {
        this.uppy.pauseResume(fileId)
      }
    },

    /**
     * 重试上传
     */
    retryUpload(fileId) {
      if (this.uppy) {
        this.uppy.retryUpload(fileId)
      }
    },

    /**
     * 重置
     */
    reset() {
      if (this.uppy) {
        this.uppy.cancelAll()
      }
    },

    /**
     * 打开 Dashboard 模态框
     */
    openModal() {
      if (this.uppy) {
        const dashboard = this.uppy.getPlugin('Dashboard')
        if (dashboard) {
          dashboard.openModal()
        }
      }
    },

    /**
     * 关闭 Dashboard 模态框
     */
    closeModal() {
      if (this.uppy) {
        const dashboard = this.uppy.getPlugin('Dashboard')
        if (dashboard) {
          dashboard.closeModal()
        }
      }
    }
  }
}
</script>

<style scoped>
.uppy-upload-container {
  width: 100%;
  height: 100%;
}

.uppy-dashboard-wrapper {
  width: 100%;
  height: 100%;
}

/* 自定义样式覆盖 */
.uppy-upload-container >>> .uppy-Dashboard-inner {
  border-radius: 8px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
}

.uppy-upload-container >>> .uppy-Dashboard-AddFiles {
  border: 2px dashed #409eff;
  border-radius: 8px;
  background: #f5f7fa;
}

.uppy-upload-container >>> .uppy-Dashboard-AddFiles:hover {
  border-color: #66b1ff;
  background: #ecf5ff;
}

.uppy-upload-container >>> .uppy-Dashboard-AddFiles-title {
  color: #606266;
  font-size: 16px;
}

.uppy-upload-container >>> .uppy-DashboardItem-progressInner {
  background: #409eff;
}

.uppy-upload-container >>> .uppy-DashboardItem-status {
  color: #909399;
}

/* 深色主题 */
.uppy-upload-container >>> .uppy-Dashboard--dark .uppy-Dashboard-inner {
  background: #1e1e1e;
}

.uppy-upload-container >>> .uppy-Dashboard--dark .uppy-Dashboard-AddFiles {
  border-color: #4a4a4a;
  background: #2a2a2a;
}
</style>
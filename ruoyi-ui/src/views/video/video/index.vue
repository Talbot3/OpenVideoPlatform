<template>
  <div class="app-container">
    <el-row :gutter="20">
      <!-- 左侧：视频列表 -->
      <el-col :span="18">
        <el-form :model="queryParams" ref="queryForm" size="small" :inline="true" v-show="showSearch" label-width="68px">
          <el-form-item label="视频标题" prop="title">
            <el-input
              v-model="queryParams.title"
              placeholder="请输入视频标题"
              clearable
              style="width: 200px"
              @keyup.enter.native="handleQuery"
            />
          </el-form-item>
          <el-form-item label="状态" prop="status">
            <el-select v-model="queryParams.status" placeholder="请选择状态" clearable style="width: 150px">
              <el-option label="上传中" :value="0" />
              <el-option label="已完成" :value="1" />
              <el-option label="失败" :value="2" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" icon="el-icon-search" size="mini" @click="handleQuery">搜索</el-button>
            <el-button icon="el-icon-refresh" size="mini" @click="resetQuery">重置</el-button>
          </el-form-item>
        </el-form>

        <el-row :gutter="10" class="mb8">
          <el-col :span="1.5">
            <el-button
              type="primary"
              plain
              icon="el-icon-upload2"
              size="mini"
              @click="handleUpload"
              v-hasPermi="['video:video:upload']"
              v-if="canUpload"
            >上传视频</el-button>
          </el-col>
          <el-col :span="1.5">
            <el-button
              type="danger"
              plain
              icon="el-icon-delete"
              size="mini"
              :disabled="multiple"
              @click="handleDelete"
              v-hasPermi="['video:video:remove']"
            >删除</el-button>
          </el-col>
          <right-toolbar :showSearch.sync="showSearch" @queryTable="getList"></right-toolbar>
        </el-row>

        <el-table v-loading="loading" :data="videoList" @selection-change="handleSelectionChange" @row-click="handleRowClick">
          <el-table-column type="selection" width="50" align="center" />
          <el-table-column label="ID" align="center" prop="id" width="70" />
          <el-table-column label="预览" align="center" width="120">
            <template slot-scope="scope">
              <div class="video-thumbnail" @click.stop="handlePlay(scope.row)">
                <!-- 缩略图已生成 -->
                <img v-if="scope.row.thumbnailUrl && !scope.row.thumbnailError" :src="scope.row.thumbnailUrl" class="thumb-img" :class="{ 'just-updated': scope.row.justUpdated }" />
                <!-- 缩略图生成中 -->
                <div v-else-if="scope.row.status === 1 && (scope.row.thumbnailProgress || scope.row.thumbnailProgress === 0) && !scope.row.thumbnailError" class="thumb-generating">
                  <i class="el-icon-loading"></i>
                  <span>生成中 {{ scope.row.thumbnailProgress }}%</span>
                </div>
                <!-- 缩略图生成失败 -->
                <div v-else-if="scope.row.thumbnailError" class="thumb-error" @click.stop="refreshThumbnail(scope.row)">
                  <i class="el-icon-warning"></i>
                  <span>点击重试</span>
                </div>
                <!-- 无缩略图占位 -->
                <div v-else class="thumb-placeholder">
                  <i class="el-icon-video-camera"></i>
                </div>
                <!-- 播放按钮覆盖层 -->
                <div class="play-overlay" v-if="scope.row.status === 1">
                  <i class="el-icon-video-play"></i>
                </div>
                <!-- 新生成标记 -->
                <div v-if="scope.row.justUpdated" class="new-badge">NEW</div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="视频标题" align="left" prop="title" :show-overflow-tooltip="true">
            <template slot-scope="scope">
              <el-link type="primary" @click="handleDetail(scope.row)">{{ escapeHtml(scope.row.title) }}</el-link>
              <el-tag v-if="scope.row.isShared === 1" size="mini" type="success" style="margin-left: 5px">共享</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="文件大小" align="center" width="100">
            <template slot-scope="scope">
              {{ formatFileSize(scope.row.fileSize) }}
            </template>
          </el-table-column>
          <el-table-column label="状态" align="center" prop="status" width="90">
            <template slot-scope="scope">
              <el-tag v-if="scope.row.status === 0" type="warning" size="small">上传中</el-tag>
              <el-tag v-else-if="scope.row.status === 1" type="success" size="small">已完成</el-tag>
              <el-tag v-else type="danger" size="small">失败</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" align="center" prop="createdAt" width="160">
            <template slot-scope="scope">
              <span>{{ parseTime(scope.row.createdAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" align="center" class-name="small-padding fixed-width" width="180">
            <template slot-scope="scope">
              <el-button
                size="mini"
                type="text"
                icon="el-icon-video-play"
                @click.stop="handlePlay(scope.row)"
                v-hasPermi="['video:video:play']"
                v-if="scope.row.status === 1"
              >播放</el-button>
              <el-button
                size="mini"
                type="text"
                icon="el-icon-edit"
                @click.stop="handleUpdate(scope.row)"
                v-hasPermi="['video:video:edit']"
              >修改</el-button>
              <el-button
                size="mini"
                type="text"
                icon="el-icon-delete"
                @click.stop="handleDelete(scope.row)"
                v-hasPermi="['video:video:remove']"
              >删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <pagination
          v-show="total > 0"
          :total="total"
          :page.sync="queryParams.pageNum"
          :limit.sync="queryParams.pageSize"
          @pagination="getList"
        />
      </el-col>

      <!-- 右侧：存储配额信息 -->
      <el-col :span="6">
        <el-card class="box-card">
          <div slot="header" class="clearfix">
            <span>存储配额</span>
            <el-button style="float: right; padding: 3px 0" type="text" icon="el-icon-refresh" @click="refreshStorage">刷新</el-button>
          </div>
          <div class="storage-info">
            <div class="storage-item">
              <span class="label">已使用</span>
              <span class="value">{{ formatFileSize(storage.usedBytes) }}</span>
            </div>
            <div class="storage-item">
              <span class="label">总配额</span>
              <span class="value">{{ formatFileSize(storage.quotaBytes) }}</span>
            </div>
            <el-progress
              :percentage="storageUsagePercent"
              :color="storageColor"
              :stroke-width="10"
              style="margin: 15px 0"
            />
            <div class="storage-item" v-if="storage.isOverQuota">
              <el-alert
                title="存储空间已超限"
                type="error"
                :closable="false"
                show-icon
              />
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 上传对话框 -->
    <el-dialog title="上传视频" :visible.sync="uploadOpen" width="900px" append-to-body :close-on-click-modal="false" class="upload-dialog">
      <div class="uppy-container">
        <uppy-upload
          ref="uppyUpload"
          :inline="true"
          :width="850"
          :height="450"
          :theme="uppyTheme"
          :max-number-of-files="20"
          :max-file-size="2 * 1024 * 1024 * 1024"
          :auto-proceed="false"
          :disabled="false"
          @upload-success="handleUppyUploadSuccess"
          @upload-error="handleUppyUploadError"
          @complete="handleUppyComplete"
          @cancel-all="handleUppyCancelAll"
        />
      </div>
      <div slot="footer" class="dialog-footer">
        <el-button @click="uploadOpen = false">关 闭</el-button>
      </div>
    </el-dialog>

    <!-- 修改对话框 -->
    <el-dialog :title="title" :visible.sync="open" width="500px" append-to-body>
      <el-form ref="form" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="视频标题" prop="title">
          <el-input v-model="form.title" placeholder="请输入视频标题" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item label="视频描述" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="请输入视频描述" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <div slot="footer" class="dialog-footer">
        <el-button type="primary" icon="el-icon-check" @click="submitForm">确 定</el-button>
        <el-button icon="el-icon-close" @click="open = false">取 消</el-button>
      </div>
    </el-dialog>

    <!-- 视频详情对话框 -->
    <el-dialog title="视频详情" :visible.sync="detailOpen" width="700px" append-to-body>
      <el-descriptions :column="2" border v-if="currentVideo">
        <el-descriptions-item label="视频标题" :span="2">{{ escapeHtml(currentVideo.title) }}</el-descriptions-item>
        <el-descriptions-item label="视频描述" :span="2">{{ escapeHtml(currentVideo.description) || '暂无描述' }}</el-descriptions-item>
        <el-descriptions-item label="文件大小">{{ formatFileSize(currentVideo.fileSize) }}</el-descriptions-item>
        <el-descriptions-item label="文件类型">{{ currentVideo.fileType || '未知' }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag v-if="currentVideo.status === 0" type="warning">上传中</el-tag>
          <el-tag v-else-if="currentVideo.status === 1" type="success">已完成</el-tag>
          <el-tag v-else type="danger">失败</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ parseTime(currentVideo.createdAt) }}</el-descriptions-item>
        <el-descriptions-item label="更新时间">{{ parseTime(currentVideo.updatedAt) || '-' }}</el-descriptions-item>
      </el-descriptions>
      <div slot="footer" class="dialog-footer">
        <el-button type="primary" icon="el-icon-video-play" @click="handlePlay(currentVideo)" v-if="currentVideo && currentVideo.status === 1">播放视频</el-button>
        <el-button icon="el-icon-close" @click="detailOpen = false">关 闭</el-button>
      </div>
    </el-dialog>

    <!-- 视频播放对话框 -->
    <el-dialog title="视频播放" :visible.sync="playOpen" width="900px" append-to-body @close="handlePlayClose">
      <div class="video-container" v-if="playUrl">
        <video
          ref="videoPlayer"
          :src="playUrl"
          controls
          autoplay
          class="video-player"
        ></video>
      </div>
      <div slot="footer" class="dialog-footer">
        <el-button type="primary" icon="el-icon-link" @click="openInNewTab">在新窗口打开</el-button>
        <el-button icon="el-icon-close" @click="playOpen = false">关 闭</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script>
import { listVideo, getVideo, delVideo, updateVideo } from "@/api/video/video"
import { getStorageQuota } from "@/api/video/storage"
import { formatFileSize, escapeHtml, debounce, calcUsagePercent, getProgressColor } from "@/utils/video"
import sseManager from "@/utils/sse-manager"
import UppyUpload from "@/components/UppyUpload"

export default {
  name: "VideoIndex",
  components: {
    UppyUpload
  },
  data() {
    return {
      loading: true,
      ids: [],
      multiple: true,
      showSearch: true,
      total: 0,
      videoList: [],
      title: "",
      open: false,
      detailOpen: false,
      currentVideo: null,
      playOpen: false,
      playUrl: "",
      uploadOpen: false,
      canUpload: false,
      pendingSubscriptions: new Set(),
      uppyTheme: 'light',
      storage: {
        usedBytes: 0,
        quotaBytes: 0,
        usedGB: 0,
        quotaGB: 0,
        availableBytes: 0,
        isOverQuota: false
      },
      queryParams: {
        pageNum: 1,
        pageSize: 10,
        title: null,
        status: null
      },
      form: {},
      rules: {
        title: [
          { required: true, message: "视频标题不能为空", trigger: "blur" },
          { min: 2, max: 100, message: "标题长度在 2 到 100 个字符", trigger: "blur" }
        ]
      }
    }
  },
  computed: {
    storageUsagePercent() {
      return calcUsagePercent(this.storage.usedBytes, this.storage.quotaBytes)
    },
    storageColor() {
      return getProgressColor(this.storageUsagePercent)
    }
  },
  created() {
    this.getList()
    this.checkUploadPermission()
    this.getStorageInfo()
    this.connectSSE()
  },
  beforeDestroy() {
    this.disconnectSSE()
    if (this.$refs.videoPlayer) {
      this.$refs.videoPlayer.pause()
      this.$refs.videoPlayer.src = ''
      this.$refs.videoPlayer.load()
    }
  },
  methods: {
    formatFileSize,
    escapeHtml,

    getList() {
      this.loading = true
      listVideo(this.queryParams).then(response => {
        this.videoList = response.rows
        this.total = response.total
        this.loading = false
      }).catch(() => {
        this.loading = false
      })
    },
    checkUploadPermission() {
      const roles = this.$store.getters.roles
      this.canUpload = roles.includes('admin') || roles.includes('uploader')
    },
    getStorageInfo() {
      getStorageQuota().then(response => {
        if (response.code === 200) {
          this.storage = response.data
        }
      })
    },
    refreshStorage() {
      this.getStorageInfo()
      this.$modal.msgSuccess("刷新成功")
    },
    cancel() {
      this.open = false
      this.reset()
    },
    reset() {
      this.form = { id: null, title: null, description: null }
      this.resetForm("form")
    },
    handleQuery: debounce(function() {
      this.queryParams.pageNum = 1
      this.getList()
    }, 300),
    resetQuery() {
      this.resetForm("queryForm")
      this.handleQuery()
    },
    handleSelectionChange(selection) {
      this.ids = selection.map(item => item.id)
      this.multiple = !selection.length
    },
    handleRowClick(row) {
      this.handleDetail(row)
    },
    handleDetail(row) {
      getVideo(row.id).then(response => {
        this.currentVideo = response.data.video || response.data
        this.detailOpen = true
      })
    },
    handleUpdate(row) {
      this.reset()
      const id = row.id
      getVideo(id).then(response => {
        this.form = response.data.video || response.data
        this.open = true
        this.title = "修改视频"
      })
    },
    submitForm() {
      this.$refs["form"].validate(valid => {
        if (valid) {
          updateVideo(this.form).then(response => {
            this.$modal.msgSuccess("修改成功")
            this.open = false
            this.getList()
          })
        }
      })
    },
    handleDelete(row) {
      const ids = row.id || this.ids
      this.$modal.confirm('是否确认删除所选视频？删除后将无法恢复！').then(function() {
        return delVideo(ids)
      }).then(() => {
        this.getList()
        this.getStorageInfo()
        this.$modal.msgSuccess("删除成功")
      }).catch(() => {})
    },
    handlePlay(row) {
      getVideo(row.id).then(response => {
        const url = response.data.playUrl
        if (url) {
          this.playUrl = url
          this.playOpen = true
        } else {
          this.$modal.msgError("无法获取播放地址")
        }
      })
    },
    handlePlayClose() {
      this.playUrl = ""
      if (this.$refs.videoPlayer) {
        this.$refs.videoPlayer.pause()
        this.$refs.videoPlayer.src = ''
        this.$refs.videoPlayer.load()
      }
    },
    openInNewTab() {
      if (this.playUrl) {
        window.open(this.playUrl, '_blank')
      }
    },

    // ========== 上传功能 ==========

    handleUpload() {
      this.uploadOpen = true
    },

    // ========== Uppy 上传回调 ==========

    handleUppyUploadSuccess(data) {
      console.log('[Uppy] 上传成功:', data)
      const { file, videoId } = data

      if (videoId) {
        this.subscribeVideo(videoId)
      }

      this.getList()
      this.getStorageInfo()
    },

    handleUppyUploadError(data) {
      console.error('[Uppy] 上传错误:', data)
    },

    handleUppyComplete(result) {
      console.log('[Uppy] 所有上传完成:', result)

      this.getList()
      this.getStorageInfo()

      if (result.failed && result.failed.length === 0) {
        this.$modal.msgSuccess('所有文件上传完成')
        setTimeout(() => {
          this.uploadOpen = false
        }, 1500)
      }
    },

    handleUppyCancelAll() {
      console.log('[Uppy] 取消所有上传')
    },

    // ========== SSE 订阅管理 ==========

    connectSSE() {
      console.log('[VideoList] 建立 SSE 全局订阅...')
    },

    disconnectSSE() {
      console.log('[VideoList] 断开所有 SSE 订阅')
      sseManager.unsubscribeAll()
      this.pendingSubscriptions.clear()
    },

    subscribeVideo(videoId) {
      const id = String(videoId)

      if (sseManager.isSubscribed(id)) {
        console.log(`[VideoList] 视频 ${id} 已订阅，跳过`)
        return
      }

      console.log(`[VideoList] 订阅视频：${id}`)

      sseManager.subscribe(id, {
        onThumbnail: (data) => {
          console.log(`[VideoList] 收到缩略图：videoId=${id}`, data)
          this.updateVideoThumbnail(id, data.thumbnailUrl)
        },
        onProgress: (data) => {
          console.log(`[VideoList] 收到进度：videoId=${id}`, data)
          this.updateVideoProgress(id, data.progress)
        },
        onError: (data) => {
          console.error(`[VideoList] 订阅错误：videoId=${id}`, data)
          if (data.videoId === id) {
            this.setVideoThumbnailError(id, data.message || '缩略图生成失败')
          }
          if (data.maxReconnectReached) {
            this.$message.warning('实时更新连接已断开，请刷新页面')
          }
        },
        onComplete: (data) => {
          console.log(`[VideoList] 订阅完成：videoId=${id}`)
          this.pendingSubscriptions.delete(id)
        },
        onStateChange: (data) => {
          console.log(`[VideoList] 订阅状态变更：${data.oldState} -> ${data.newState}`)
        }
      })

      this.pendingSubscriptions.add(id)
    },

    unsubscribeVideo(videoId) {
      const id = String(videoId)
      sseManager.unsubscribe(id)
      this.pendingSubscriptions.delete(id)
    },

    updateVideoThumbnail(videoId, thumbnailUrl) {
      const id = parseInt(videoId)
      const video = this.videoList.find(v => v.id === id)

      if (video) {
        video.thumbnailUrl = thumbnailUrl
        video.thumbnailProgress = 100
        video.thumbnailError = null
        video.justUpdated = true

        this.$message.success(`视频 "${video.title}" 缩略图已生成`)

        setTimeout(() => {
          video.justUpdated = false
        }, 3000)
      } else {
        console.log(`[VideoList] 视频 ${id} 不在当前列表，刷新列表`)
        this.getList()
      }
    },

    updateVideoProgress(videoId, progress) {
      const id = parseInt(videoId)
      const video = this.videoList.find(v => v.id === id)

      if (video) {
        video.thumbnailProgress = progress
        video.thumbnailError = null
      }
    },

    setVideoThumbnailError(videoId, errorMessage) {
      const id = parseInt(videoId)
      const video = this.videoList.find(v => v.id === id)

      if (video) {
        video.thumbnailError = errorMessage
        video.thumbnailProgress = null
      }

      this.$message.warning(errorMessage || '缩略图生成失败')
    },

    refreshThumbnail(row) {
      row.thumbnailError = null
      row.thumbnailProgress = 0

      this.subscribeVideo(row.id)

      getVideo(row.id).then(response => {
        if (response.code === 200 && response.data) {
          if (response.data.thumbnailUrl) {
            row.thumbnailUrl = response.data.thumbnailUrl
          }
        }
      }).catch(() => {
        this.$message.error('刷新失败')
      })
    },

    getActiveSubscriptions() {
      return sseManager.getActiveCount()
    }
  }
}
</script>

<style scoped>
.storage-info {
  padding: 10px 0;
}
.storage-item {
  display: flex;
  justify-content: space-between;
  margin-bottom: 10px;
}
.storage-item .label {
  color: #606266;
  font-size: 14px;
}
.storage-item .value {
  color: #303133;
  font-weight: bold;
  font-size: 14px;
}

/* 视频缩略图 */
.video-thumbnail {
  position: relative;
  width: 100px;
  height: 60px;
  background: #000;
  border-radius: 4px;
  overflow: hidden;
  cursor: pointer;
}
.video-thumbnail .thumb-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.video-thumbnail .thumb-img.just-updated {
  animation: pulse 0.5s ease-in-out 3;
}
.video-thumbnail .thumb-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #909399;
  font-size: 24px;
}
.video-thumbnail .thumb-generating {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #409eff;
  font-size: 12px;
  background: rgba(64, 158, 255, 0.1);
}
.video-thumbnail .thumb-generating i {
  font-size: 20px;
  margin-bottom: 2px;
}
.video-thumbnail .thumb-error {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #f56c6c;
  font-size: 12px;
  background: rgba(245, 108, 108, 0.1);
  cursor: pointer;
}
.video-thumbnail .thumb-error:hover {
  background: rgba(245, 108, 108, 0.2);
}
.video-thumbnail .thumb-error i {
  font-size: 20px;
  margin-bottom: 2px;
}
.video-thumbnail .play-overlay {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.3);
  opacity: 0;
  transition: opacity 0.3s;
}
.video-thumbnail:hover .play-overlay {
  opacity: 1;
}
.video-thumbnail .play-overlay i {
  color: #fff;
  font-size: 28px;
}
.video-thumbnail .new-badge {
  position: absolute;
  top: 2px;
  right: 2px;
  background: #f56c6c;
  color: white;
  padding: 1px 6px;
  border-radius: 8px;
  font-size: 10px;
  font-weight: bold;
  animation: pulse 1s infinite;
}

@keyframes pulse {
  0%, 100% { opacity: 1; transform: scale(1); }
  50% { opacity: 0.8; transform: scale(1.05); }
}

.video-container {
  display: flex;
  justify-content: center;
  background: #000;
  border-radius: 4px;
  overflow: hidden;
}
.video-player {
  width: 100%;
  max-height: 500px;
}

/* Uppy 上传对话框样式 */
.upload-dialog >>> .el-dialog__body {
  padding: 10px 20px;
}
.uppy-container {
  width: 100%;
  min-height: 450px;
}
</style>
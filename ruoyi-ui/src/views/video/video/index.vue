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

    <!-- 多文件上传对话框 -->
    <el-dialog :title="uploadTitle" :visible.sync="uploadOpen" width="900px" append-to-body :before-close="handleUploadClose" :close-on-click-modal="!uploading" class="uppy-upload-dialog">
      <!-- 使用 Uppy 上传组件 -->
      <div v-if="useUppy" class="uppy-container">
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
      <!-- 原有上传方式 -->
      <div v-else class="upload-queue">
        <!-- 添加文件按钮 -->
        <div class="add-file-area" v-if="!uploading">
          <el-upload
            ref="videoUpload"
            class="video-uploader"
            action="#"
            :auto-upload="false"
            :show-file-list="false"
            :on-change="handleFileChange"
            accept="video/*"
            drag
            multiple
          >
            <i class="el-icon-upload"></i>
            <div class="el-upload__text">将视频文件拖到此处，或<em>点击选择</em></div>
            <div class="el-upload__tip" slot="tip">支持 mp4、avi、mov、mkv 等常见视频格式，单文件最大 2GB，可同时选择多个文件</div>
          </el-upload>
        </div>

        <!-- 文件列表 -->
        <div class="file-list" v-if="uploadQueue.length > 0">
          <div v-for="(item, index) in uploadQueue" :key="index" class="file-item" :class="{ 'uploading': item.status === 'uploading', 'completed': item.status === 'completed', 'error': item.status === 'error' }">
            <div class="file-info-row">
              <i class="el-icon-document file-icon"></i>
              <span class="file-name" v-text="escapeHtml(item.file.name)"></span>
              <span class="file-size">{{ formatFileSize(item.file.size) }}</span>
              <span class="file-status">
                <el-tag v-if="item.status === 'waiting'" size="mini">等待中</el-tag>
                <el-tag v-else-if="item.status === 'calculating'" size="mini" type="info">计算MD5...</el-tag>
                <el-tag v-else-if="item.status === 'checking'" size="mini" type="info">检查中...</el-tag>
                <el-tag v-else-if="item.status === 'uploading'" size="mini" type="warning">上传中</el-tag>
                <el-tag v-else-if="item.status === 'completed'" size="mini" type="success">完成</el-tag>
                <el-tag v-else-if="item.status === 'error'" size="mini" type="danger">失败</el-tag>
                <el-tag v-else-if="item.status === 'duplicate'" size="mini" type="success">秒传</el-tag>
              </span>
              <el-button v-if="item.status === 'waiting' || item.status === 'error'" type="text" icon="el-icon-close" @click="removeFile(index)"></el-button>
            </div>

            <!-- 表单信息 -->
            <div class="file-form" v-if="item.status !== 'completed' && item.status !== 'duplicate'">
              <el-input v-model="item.title" placeholder="视频标题" size="small" :disabled="uploading" maxlength="100" show-word-limit />
              <el-input v-model="item.description" placeholder="视频描述（可选）" size="small" type="textarea" :rows="2" :disabled="uploading" maxlength="500" show-word-limit style="margin-top: 5px;" />
            </div>

            <!-- 进度条 -->
            <div class="file-progress" v-if="item.status === 'uploading' || item.status === 'calculating' || item.status === 'checking'">
              <el-progress :percentage="item.progress" :status="item.progressStatus" :stroke-width="8"></el-progress>
              <div class="progress-text">
                <span>{{ item.progressText }}</span>
                <span v-if="item.uploadSpeed" class="upload-speed">{{ item.uploadSpeed }}</span>
                <span v-if="item.timeRemaining" class="time-remaining">预计剩余: {{ item.timeRemaining }}</span>
              </div>
            </div>

            <!-- 控制按钮 -->
            <div class="file-controls" v-if="item.status === 'uploading' || item.status === 'pending'">
              <el-button v-if="!item.isPaused" type="warning" size="mini" icon="el-icon-video-pause" @click="pauseUpload(index)">暂停</el-button>
              <el-button v-else type="success" size="mini" icon="el-icon-video-play" @click="resumeUpload(index)">继续</el-button>
              <el-button type="danger" size="mini" icon="el-icon-close" @click="cancelUpload(index)">取消</el-button>
            </div>
            <!-- 优先级设置 -->
            <div class="priority-controls" v-if="item.status === 'waiting' || item.status === 'pending'">
              <el-dropdown @command="(priority) => setTaskPriority(index, priority)">
                <el-button type="text" size="mini">
                  优先级: {{ getPriorityLabel(item.priority) }} <i class="el-icon-arrow-down el-icon--right"></i>
                </el-button>
                <el-dropdown-menu slot="dropdown">
                  <el-dropdown-item :command="0">最高 (优先上传)</el-dropdown-item>
                  <el-dropdown-item :command="1">高</el-dropdown-item>
                  <el-dropdown-item :command="2">普通</el-dropdown-item>
                  <el-dropdown-item :command="3">低</el-dropdown-item>
                </el-dropdown-menu>
              </el-dropdown>
            </div>
          </div>
        </div>
      </div>

      <div slot="footer" class="dialog-footer">
        <div class="upload-mode-switch">
          <span>上传模式：</span>
          <el-switch
            v-model="useUppy"
            active-text="Uppy 模式"
            inactive-text="经典模式"
            :disabled="uploading"
          />
        </div>
        <el-button @click="cancelAllUploads" :disabled="uploading && uploadQueue.some(item => item.status === 'uploading')">取 消</el-button>
        <el-button v-if="!useUppy" type="primary" @click="startUpload" :loading="uploading" :disabled="uploadQueue.length === 0 || uploadQueue.every(item => item.status === 'completed' || item.status === 'duplicate')">开始上传</el-button>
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
import { listVideo, getVideo, delVideo, updateVideo, initUpload, completeUpload, abortUpload, checkFile, uploadPart } from "@/api/video/video"
import { getStorageQuota } from "@/api/video/storage"
import { formatFileSize, escapeHtml, debounce, calcUsagePercent, getProgressColor, clearUploadProgress } from "@/utils/video"
import sseManager from "@/utils/sse-manager"
import { UploadQueueManager, Priority } from "@/utils/upload-queue-manager"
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
      uploadTitle: "上传视频",
      uploadOpen: false,
      uploading: false,
      canUpload: false,
      uploadQueue: [], // 多文件上传队列
      currentUploadIndex: -1, // 当前正在上传的索引
      pendingSubscriptions: new Set(), // 待订阅的视频ID（上传中）
      // 队列管理器
      queueManager: null,  // UploadQueueManager 实例
      // Uppy 相关
      useUppy: true,  // 是否使用 Uppy 上传模式
      uppyTheme: 'light',  // Uppy 主题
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
    this.initQueueManager()
    window.addEventListener('beforeunload', this.handleBeforeUnload)
  },
  beforeDestroy() {
    window.removeEventListener('beforeunload', this.handleBeforeUnload)
    // 断开 SSE 连接
    this.disconnectSSE()
    // 销毁队列管理器
    if (this.queueManager) {
      this.queueManager.destroy()
      this.queueManager = null
    }
    if (this.$refs.videoPlayer) {
      this.$refs.videoPlayer.pause()
      this.$refs.videoPlayer.src = ''
      this.$refs.videoPlayer.load()
    }
  },
  methods: {
    formatFileSize,
    escapeHtml,

    /**
     * 获取优先级标签文本
     */
    getPriorityLabel(priority) {
      const labels = {
        0: '最高',
        1: '高',
        2: '普通',
        3: '低'
      }
      return labels[priority] || '普通'
    },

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

    // ========== 多文件上传功能 ==========

    handleUpload() {
      this.uploadQueue = []
      this.uploadOpen = true
      this.uploading = false
      this.currentUploadIndex = -1
    },

    handleUploadClose(done) {
      if (this.uploading && this.uploadQueue.some(item => item.status === 'uploading')) {
        this.$confirm('有文件正在上传中，确定要取消吗？', '提示', {
          confirmButtonText: '确定',
          cancelButtonText: '继续上传',
          type: 'warning'
        }).then(() => {
          this.cancelAllUploads().then(() => {
            done()
          })
        }).catch(() => {})
      } else {
        done()
      }
    },

    handleFileChange(file) {
      // 检查文件大小
      const maxSize = 2 * 1024 * 1024 * 1024 // 2GB
      if (file.size > maxSize) {
        this.$modal.msgError(`文件 ${file.name} 超过 2GB 限制`)
        return
      }

      // 检查剩余配额
      if (this.storage.availableBytes < file.size) {
        this.$modal.msgError("存储空间不足，请清理视频或联系管理员扩容")
        return
      }

      // 添加到上传队列
      this.uploadQueue.push({
        file: file.raw,
        title: file.name.replace(/\.[^/.]+$/, "").substring(0, 100),
        description: "",
        status: 'waiting',
        progress: 0,
        progressStatus: null,
        progressText: "",
        uploadSpeed: '',
        timeRemaining: '',
        isPaused: false,
        priority: Priority.NORMAL,  // 默认普通优先级
        videoId: null,
        uploadId: null,
        ossKey: null,
        uploadedParts: [],
        fileMd5: null,
        error: null,
        taskId: null  // 队列管理器任务ID
      })
    },

    removeFile(index) {
      if (this.uploadQueue[index].status === 'uploading') {
        return
      }
      this.uploadQueue.splice(index, 1)
    },

    /**
     * 初始化队列管理器
     */
    initQueueManager() {
      this.queueManager = new UploadQueueManager({
        queuesPerBatch: 3,
        concurrentPerQueue: 3,
        // 注入API函数
        initUpload: initUpload,
        completeUpload: completeUpload,
        abortUpload: abortUpload,
        checkFile: checkFile,
        uploadPart: uploadPart,
        // 回调函数
        onProgress: (data) => {
          this.handleQueueProgress(data)
        },
        onComplete: (data) => {
          this.handleQueueComplete(data)
        },
        onError: (data) => {
          this.handleQueueError(data)
        },
        onTaskStart: (data) => {
          this.handleQueueTaskStart(data)
        }
      })

      console.log('[VideoIndex] 队列管理器已初始化')
    },

    /**
     * 开始多队列并发上传
     */
    async startUpload() {
      if (this.uploadQueue.length === 0) return

      this.uploading = true

      // 准备任务数据
      const files = []
      const metadatas = []
      const priorities = []

      for (const item of this.uploadQueue) {
        if (item.status === 'waiting' || item.status === 'error') {
          files.push(item.file)
          metadatas.push({
            title: item.title,
            description: item.description,
            fileType: item.file.type
          })
          priorities.push(item.priority)
        }
      }

      if (files.length === 0) {
        this.uploading = false
        return
      }

      // 初始化队列管理器（如果未初始化）
      if (!this.queueManager) {
        this.initQueueManager()
      }

      // 批量添加任务到队列管理器
      const taskIds = this.queueManager.addTasks(files, metadatas, priorities)

      // 关联任务ID到上传队列项
      let taskIndex = 0
      for (let i = 0; i < this.uploadQueue.length; i++) {
        const item = this.uploadQueue[i]
        if (item.status === 'waiting' || item.status === 'error') {
          item.taskId = taskIds[taskIndex]
          item.status = 'pending'
          taskIndex++
        }
      }

      console.log(`[VideoIndex] 开始上传 ${files.length} 个文件`)
    },

    /**
     * 处理队列进度更新
     */
    handleQueueProgress(data) {
      const { taskId, progress, speed, timeRemaining } = data
      const item = this.uploadQueue.find(q => q.taskId === taskId)

      if (item) {
        item.status = 'uploading'
        item.progress = progress
        item.uploadSpeed = speed || ''
        item.timeRemaining = timeRemaining || ''
        item.progressText = `上传中... ${progress}%`
      }
    },

    /**
     * 处理队列任务开始
     */
    handleQueueTaskStart(data) {
      const { taskId } = data
      const item = this.uploadQueue.find(q => q.taskId === taskId)

      if (item) {
        item.status = 'calculating'
        item.progressText = '计算文件指纹...'
      }
    },

    /**
     * 处理队列任务完成
     */
    handleQueueComplete(data) {
      const { taskId, videoId, duplicate } = data
      const item = this.uploadQueue.find(q => q.taskId === taskId)

      if (item) {
        if (duplicate) {
          item.status = 'duplicate'
          item.progress = 100
          item.progressText = '秒传成功！'
          this.$modal.msgSuccess(`文件 "${item.file.name}" 秒传成功`)
        } else {
          item.status = 'completed'
          item.progress = 100
          item.progressStatus = 'success'
          item.progressText = '上传完成！正在生成缩略图...'

          // 订阅缩略图生成事件
          if (videoId) {
            this.subscribeVideo(videoId)
          }

          // 刷新列表
          this.getList()
        }

        clearUploadProgress(videoId)
      }

      // 检查是否所有任务完成
      this.checkAllUploadsComplete()
    },

    /**
     * 处理队列任务错误
     */
    handleQueueError(data) {
      const { taskId, error } = data
      const item = this.uploadQueue.find(q => q.taskId === taskId)

      if (item) {
        item.status = 'error'
        item.progressStatus = 'exception'
        item.error = error
        item.progressText = `上传失败: ${error}`
        this.$modal.msgError(`文件 "${item.file.name}" 上传失败: ${error}`)
      }

      // 检查是否所有任务完成
      this.checkAllUploadsComplete()
    },

    /**
     * 检查是否所有上传任务完成
     */
    checkAllUploadsComplete() {
      const hasUploading = this.uploadQueue.some(
        item => item.status === 'uploading' || item.status === 'calculating' || item.status === 'checking' || item.status === 'pending'
      )

      if (!hasUploading) {
        this.uploading = false

        // 刷新列表和存储信息
        this.getList()
        this.getStorageInfo()

        // 检查是否有失败的
        const hasError = this.uploadQueue.some(item => item.status === 'error')
        if (!hasError) {
          this.$modal.msgSuccess("所有文件上传完成")
          setTimeout(() => {
            this.uploadOpen = false
          }, 1500)
        }
      }
    },

    /**
     * 设置任务优先级
     */
    setTaskPriority(index, priority) {
      const item = this.uploadQueue[index]
      if (item && item.taskId && this.queueManager) {
        item.priority = priority
        this.queueManager.setPriority(item.taskId, priority)
        this.$modal.msgSuccess('优先级已更新')
      }
    },

    /**
     * 暂停上传
     */
    pauseUpload(index) {
      const item = this.uploadQueue[index]
      if (item && item.taskId && this.queueManager) {
        this.queueManager.pauseTask(item.taskId)
        item.isPaused = true
        item.progressText = "已暂停"
      }
    },

    /**
     * 继续上传
     */
    resumeUpload(index) {
      const item = this.uploadQueue[index]
      if (item && item.taskId && this.queueManager) {
        this.queueManager.resumeTask(item.taskId)
        item.isPaused = false
        item.progressText = "继续上传..."
      }
    },

    /**
     * 取消上传
     */
    async cancelUpload(index) {
      const item = this.uploadQueue[index]
      if (item && item.taskId && this.queueManager) {
        await this.queueManager.cancelTask(item.taskId)
        item.status = 'error'
        item.progressText = "已取消"
      }
    },

    /**
     * 取消所有上传
     */
    async cancelAllUploads() {
      if (this.queueManager) {
        for (const item of this.uploadQueue) {
          if (item.taskId && (item.status === 'uploading' || item.status === 'pending' || item.status === 'calculating')) {
            await this.queueManager.cancelTask(item.taskId)
            item.status = 'error'
            item.progressText = "已取消"
          }
        }
      }
      this.uploading = false
    },

    handleBeforeUnload(e) {
      if (this.uploading && this.uploadQueue.some(item => item.status === 'uploading')) {
        e.preventDefault()
        e.returnValue = ''
        return ''
      }
    },

    // ========== Uppy 上传相关方法 ==========

    /**
     * Uppy 上传成功回调
     */
    handleUppyUploadSuccess(data) {
      console.log('[Uppy] 上传成功:', data)
      const { file, videoId, duplicate } = data

      if (videoId) {
        // 订阅缩略图生成事件
        this.subscribeVideo(videoId)
      }

      // 刷新列表
      this.getList()
    },

    /**
     * Uppy 上传错误回调
     */
    handleUppyUploadError(data) {
      console.error('[Uppy] 上传错误:', data)
    },

    /**
     * Uppy 完成回调（所有文件上传完成）
     */
    handleUppyComplete(result) {
      console.log('[Uppy] 所有上传完成:', result)

      // 刷新列表和存储信息
      this.getList()
      this.getStorageInfo()

      // 检查是否有失败的
      if (result.failed && result.failed.length === 0) {
        this.$modal.msgSuccess('所有文件上传完成')
        // 延迟关闭对话框
        setTimeout(() => {
          this.uploadOpen = false
        }, 1500)
      }
    },

    /**
     * Uppy 取消所有上传回调
     */
    handleUppyCancelAll() {
      console.log('[Uppy] 取消所有上传')
    },

    // 获取视频缩略图（上传完成后调用）
    async fetchVideoThumbnail(videoId) {
      try {
        const res = await getVideo(videoId)
        if (res.code === 200 && res.data && res.data.thumbnailUrl) {
          // 更新视频列表中的缩略图
          const video = this.videoList.find(v => v.id === videoId)
          if (video) {
            video.thumbnailUrl = res.data.thumbnailUrl
          }
        }
      } catch (e) {
        console.warn('获取缩略图失败:', e)
      }
    },

    // ========== SSE 订阅生命周期管理 ==========

    /**
     * 建立 SSE 连接（全局订阅，用于接收所有视频的通知）
     */
    connectSSE() {
      console.log('[VideoList] 建立 SSE 全局订阅...')
      // 全局订阅不需要显式连接，在需要时订阅特定视频
    },

    /**
     * 断开所有 SSE 订阅
     */
    disconnectSSE() {
      console.log('[VideoList] 断开所有 SSE 订阅')
      sseManager.unsubscribeAll()
      this.pendingSubscriptions.clear()
    },

    /**
     * 订阅特定视频的缩略图更新
     * @param {string|number} videoId - 视频ID
     */
    subscribeVideo(videoId) {
      const id = String(videoId)

      // 检查是否已订阅
      if (sseManager.isSubscribed(id)) {
        console.log(`[VideoList] 视频 ${id} 已订阅，跳过`)
        return
      }

      console.log(`[VideoList] 订阅视频：${id}`)

      sseManager.subscribe(id, {
        // 收到缩略图就绪通知
        onThumbnail: (data) => {
          console.log(`[VideoList] 收到缩略图：videoId=${id}`, data)
          this.updateVideoThumbnail(id, data.thumbnailUrl)
        },

        // 收到进度更新
        onProgress: (data) => {
          console.log(`[VideoList] 收到进度：videoId=${id}`, data)
          this.updateVideoProgress(id, data.progress)
        },

        // 错误处理
        onError: (data) => {
          console.error(`[VideoList] 订阅错误：videoId=${id}`, data)
          if (data.videoId === id) {
            this.setVideoThumbnailError(id, data.message || '缩略图生成失败')
          }
          if (data.maxReconnectReached) {
            this.$message.warning('实时更新连接已断开，请刷新页面')
          }
        },

        // 订阅完成（自动取消后触发）
        onComplete: (data) => {
          console.log(`[VideoList] 订阅完成：videoId=${id}`)
          this.pendingSubscriptions.delete(id)
        },

        // 状态变更
        onStateChange: (data) => {
          console.log(`[VideoList] 订阅状态变更：${data.oldState} -> ${data.newState}`)
        }
      })

      this.pendingSubscriptions.add(id)
    },

    /**
     * 取消订阅特定视频
     */
    unsubscribeVideo(videoId) {
      const id = String(videoId)
      sseManager.unsubscribe(id)
      this.pendingSubscriptions.delete(id)
    },

    /**
     * 更新视频缩略图
     */
    updateVideoThumbnail(videoId, thumbnailUrl) {
      const id = parseInt(videoId)
      const video = this.videoList.find(v => v.id === id)

      if (video) {
        video.thumbnailUrl = thumbnailUrl
        video.thumbnailProgress = 100
        video.thumbnailError = null
        video.justUpdated = true

        // 显示通知
        this.$message.success(`视频 "${video.title}" 缩略图已生成`)

        // 3秒后移除 NEW 标记
        setTimeout(() => {
          video.justUpdated = false
        }, 3000)
      } else {
        // 视频不在当前列表中，刷新列表
        console.log(`[VideoList] 视频 ${id} 不在当前列表，刷新列表`)
        this.getList()
      }
    },

    /**
     * 更新视频缩略图进度
     */
    updateVideoProgress(videoId, progress) {
      const id = parseInt(videoId)
      const video = this.videoList.find(v => v.id === id)

      if (video) {
        video.thumbnailProgress = progress
        video.thumbnailError = null
      }
    },

    /**
     * 设置视频缩略图错误状态
     */
    setVideoThumbnailError(videoId, errorMessage) {
      const id = parseInt(videoId)
      const video = this.videoList.find(v => v.id === id)

      if (video) {
        video.thumbnailError = errorMessage
        video.thumbnailProgress = null
      }

      this.$message.warning(errorMessage || '缩略图生成失败')
    },

    /**
     * 刷新缩略图（重试生成失败的）
     */
    refreshThumbnail(row) {
      row.thumbnailError = null
      row.thumbnailProgress = 0

      // 重新订阅
      this.subscribeVideo(row.id)

      // 重新获取视频信息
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

    /**
     * 获取活跃订阅数（用于显示）
     */
    getActiveSubscriptions() {
      return sseManager.getActiveCount()
    },

    // ========== 兼容旧方法（保持向后兼容） ==========

    handleSSEThumbnail(data) {
      this.updateVideoThumbnail(data.videoId, data.thumbnailUrl)
    },

    handleSSEProgress(data) {
      this.updateVideoProgress(data.videoId, data.progress)
    },

    handleSSEError(data) {
      if (data.videoId) {
        this.setVideoThumbnailError(data.videoId, data.message)
      }
    },

    handleSSEMaxReconnect(data) {
      this.$message.warning('实时更新连接已断开，请刷新页面')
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

/* 上传队列 */
.upload-queue {
  max-height: 500px;
  overflow-y: auto;
}
.add-file-area {
  margin-bottom: 15px;
}
.video-uploader {
  width: 100%;
}
.video-uploader >>> .el-upload-dragger {
  width: 100%;
  height: 120px;
}

/* 文件列表 */
.file-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.file-item {
  padding: 12px;
  background: #f5f7fa;
  border-radius: 4px;
  border: 1px solid #e4e7ed;
}
.file-item.uploading {
  border-color: #409eff;
  background: #ecf5ff;
}
.file-item.completed {
  border-color: #67c23a;
  background: #f0f9eb;
}
.file-item.error {
  border-color: #f56c6c;
  background: #fef0f0;
}
.file-info-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.file-icon {
  font-size: 20px;
  color: #409eff;
}
.file-name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: #303133;
}
.file-size {
  color: #909399;
  font-size: 12px;
  white-space: nowrap;
}
.file-status {
  white-space: nowrap;
}
.file-form {
  margin-top: 10px;
}
.file-progress {
  margin-top: 10px;
}
.progress-text {
  text-align: center;
  color: #909399;
  font-size: 12px;
  margin-top: 5px;
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 15px;
}
.progress-text .upload-speed {
  color: #409eff;
  font-weight: 500;
}
.progress-text .time-remaining {
  color: #67c23a;
  font-weight: 500;
}
.file-controls {
  margin-top: 10px;
  text-align: center;
}
.file-controls .el-button {
  margin: 0 5px;
}
.priority-controls {
  margin-top: 8px;
  text-align: center;
}
.priority-controls .el-button {
  font-size: 12px;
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
.uppy-upload-dialog >>> .el-dialog__body {
  padding: 10px 20px;
}
.uppy-container {
  width: 100%;
  min-height: 450px;
}
.upload-mode-switch {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-right: auto;
}
.upload-mode-switch span {
  color: #606266;
  font-size: 14px;
}
</style>

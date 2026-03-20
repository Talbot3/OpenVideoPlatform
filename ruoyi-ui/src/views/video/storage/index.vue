<template>
  <div class="app-container">
    <el-row :gutter="20">
      <el-col :span="16">
        <el-card class="box-card">
          <div slot="header" class="clearfix">
            <span>存储配额使用情况</span>
            <el-button style="float: right; padding: 3px 0" type="text" icon="el-icon-refresh" @click="refreshQuota">刷新</el-button>
          </div>
          <div class="storage-content">
            <el-row :gutter="40">
              <el-col :span="12">
                <div class="storage-stat">
                  <div class="stat-icon used">
                    <i class="el-icon-folder-opened"></i>
                  </div>
                  <div class="stat-info">
                    <div class="stat-value">{{ formatFileSize(storage.usedBytes) }}</div>
                    <div class="stat-label">已使用空间</div>
                  </div>
                </div>
              </el-col>
              <el-col :span="12">
                <div class="storage-stat">
                  <div class="stat-icon available">
                    <i class="el-icon-folder"></i>
                  </div>
                  <div class="stat-info">
                    <div class="stat-value">{{ formatFileSize(storage.availableBytes) }}</div>
                    <div class="stat-label">可用空间</div>
                  </div>
                </div>
              </el-col>
            </el-row>

            <div class="progress-section">
              <div class="progress-header">
                <span>使用率</span>
                <span class="progress-value">{{ usagePercent }}%</span>
              </div>
              <el-progress
                :percentage="usagePercent"
                :color="progressColor"
                :stroke-width="20"
                :show-text="false"
              />
              <div class="progress-desc">
                已使用 {{ formatFileSize(storage.usedBytes) }} / 总配额 {{ formatFileSize(storage.quotaBytes) }}
              </div>
            </div>

            <el-alert
              v-if="storage.isOverQuota"
              title="您的存储空间已超限"
              type="error"
              description="请清理不需要的视频文件，或联系管理员扩容。"
              show-icon
              :closable="false"
              style="margin-top: 20px"
            />
            <el-alert
              v-else-if="usagePercent > 80"
              title="存储空间即将用尽"
              type="warning"
              description="建议清理不需要的视频文件，避免影响上传。"
              show-icon
              :closable="false"
              style="margin-top: 20px"
            />
          </div>
        </el-card>

        <!-- 使用统计图表 -->
        <el-card class="box-card" style="margin-top: 20px">
          <div slot="header" class="clearfix">
            <span>存储使用分析</span>
          </div>
          <div class="chart-section">
            <div class="chart-placeholder">
              <el-empty description="暂无统计数据" :image-size="100" v-if="!hasData" />
              <div v-else class="storage-bars">
                <div class="bar-item">
                  <div class="bar-label">视频文件</div>
                  <div class="bar-wrapper">
                    <div class="bar" :style="{ width: usagePercent + '%', backgroundColor: progressColor }"></div>
                  </div>
                  <div class="bar-value">{{ formatFileSize(storage.usedBytes) }}</div>
                </div>
                <div class="bar-item">
                  <div class="bar-label">剩余空间</div>
                  <div class="bar-wrapper">
                    <div class="bar available-bar" :style="{ width: (100 - usagePercent) + '%' }"></div>
                  </div>
                  <div class="bar-value">{{ formatFileSize(storage.availableBytes) }}</div>
                </div>
              </div>
            </div>
          </div>
        </el-card>
      </el-col>

      <el-col :span="8">
        <!-- 快速操作 -->
        <el-card class="box-card">
          <div slot="header" class="clearfix">
            <span>快速操作</span>
          </div>
          <div class="quick-actions">
            <el-button type="primary" icon="el-icon-upload" @click="goToUpload" :disabled="!canUpload || storage.isOverQuota">
              上传视频
            </el-button>
            <el-button icon="el-icon-video-camera" @click="goToVideos">
              查看视频
            </el-button>
          </div>
        </el-card>

        <!-- 配额信息 -->
        <el-card class="box-card" style="margin-top: 20px">
          <div slot="header" class="clearfix">
            <span>配额详情</span>
          </div>
          <div class="quota-details">
            <div class="detail-item">
              <span class="label">总配额</span>
              <span class="value">{{ formatFileSize(storage.quotaBytes) }}</span>
            </div>
            <div class="detail-item">
              <span class="label">已使用</span>
              <span class="value used">{{ formatFileSize(storage.usedBytes) }}</span>
            </div>
            <div class="detail-item">
              <span class="label">可用空间</span>
              <span class="value available">{{ formatFileSize(storage.availableBytes) }}</span>
            </div>
            <div class="detail-item">
              <span class="label">使用比例</span>
              <span class="value">{{ usagePercent }}%</span>
            </div>
          </div>
        </el-card>

        <!-- 使用提示 -->
        <el-card class="box-card" style="margin-top: 20px">
          <div slot="header" class="clearfix">
            <span>使用提示</span>
          </div>
          <div class="tips">
            <p><i class="el-icon-info"></i> 默认配额为 10GB</p>
            <p><i class="el-icon-info"></i> 删除视频可释放存储空间</p>
            <p><i class="el-icon-info"></i> 如需扩容请联系管理员</p>
            <p><i class="el-icon-warning"></i> 上传前请确保有足够空间</p>
          </div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script>
import { getStorageQuota } from "@/api/video/storage"
import { formatFileSize, calcUsagePercent, getProgressColor } from "@/utils/video"

export default {
  name: "Storage",
  data() {
    return {
      loading: false,
      storage: {
        usedBytes: 0,
        quotaBytes: 0,
        usedGB: 0,
        quotaGB: 0,
        availableBytes: 0,
        isOverQuota: false
      },
      canUpload: false
    }
  },
  computed: {
    usagePercent() {
      return calcUsagePercent(this.storage.usedBytes, this.storage.quotaBytes)
    },
    progressColor() {
      return getProgressColor(this.usagePercent)
    },
    hasData() {
      return this.storage.quotaBytes > 0
    }
  },
  created() {
    this.getQuota()
    this.checkUploadPermission()
  },
  methods: {
    // 引入工具函数
    formatFileSize,

    getQuota() {
      this.loading = true
      getStorageQuota().then(response => {
        if (response.code === 200) {
          this.storage = response.data
        }
      }).finally(() => {
        this.loading = false
      })
    },
    refreshQuota() {
      this.getQuota()
      this.$modal.msgSuccess("刷新成功")
    },
    checkUploadPermission() {
      const roles = this.$store.getters.roles
      this.canUpload = roles.includes('admin') || roles.includes('uploader')
    },
    goToUpload() {
      this.$router.push('/video/video')
    },
    goToVideos() {
      this.$router.push('/video/video')
    }
  }
}
</script>

<style scoped>
.storage-content {
  padding: 20px 0;
}

.storage-stat {
  display: flex;
  align-items: center;
  padding: 20px;
  background: #f5f7fa;
  border-radius: 8px;
}

.stat-icon {
  width: 60px;
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  font-size: 28px;
  margin-right: 20px;
}

.stat-icon.used {
  background: rgba(64, 158, 255, 0.1);
  color: #409eff;
}

.stat-icon.available {
  background: rgba(103, 194, 58, 0.1);
  color: #67c23a;
}

.stat-info .stat-value {
  font-size: 24px;
  font-weight: bold;
  color: #303133;
}

.stat-info .stat-label {
  font-size: 14px;
  color: #909399;
  margin-top: 5px;
}

.progress-section {
  margin-top: 30px;
}

.progress-header {
  display: flex;
  justify-content: space-between;
  margin-bottom: 10px;
  font-size: 14px;
  color: #606266;
}

.progress-value {
  font-weight: bold;
  color: #303133;
}

.progress-desc {
  text-align: center;
  color: #909399;
  font-size: 12px;
  margin-top: 10px;
}

.quick-actions {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.quick-actions .el-button {
  width: 100%;
}

.quota-details {
  padding: 10px 0;
}

.detail-item {
  display: flex;
  justify-content: space-between;
  padding: 12px 0;
  border-bottom: 1px solid #ebeef5;
}

.detail-item:last-child {
  border-bottom: none;
}

.detail-item .label {
  color: #606266;
}

.detail-item .value {
  font-weight: bold;
  color: #303133;
}

.detail-item .value.used {
  color: #409eff;
}

.detail-item .value.available {
  color: #67c23a;
}

.tips {
  font-size: 13px;
  color: #606266;
  line-height: 2;
}

.tips i {
  margin-right: 5px;
}

.tips p {
  margin: 0;
}

.chart-section {
  min-height: 150px;
}

.storage-bars {
  padding: 20px 0;
}

.bar-item {
  display: flex;
  align-items: center;
  margin-bottom: 20px;
}

.bar-label {
  width: 80px;
  font-size: 14px;
  color: #606266;
}

.bar-wrapper {
  flex: 1;
  height: 20px;
  background: #f5f7fa;
  border-radius: 10px;
  overflow: hidden;
  margin: 0 15px;
}

.bar {
  height: 100%;
  background: #409eff;
  border-radius: 10px;
  transition: width 0.3s ease;
}

.available-bar {
  background: #67c23a;
}

.bar-value {
  width: 80px;
  text-align: right;
  font-size: 14px;
  color: #303133;
}
</style>

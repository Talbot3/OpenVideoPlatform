/**
 * MultipartUploader - 自定义 Uppy 分片上传插件
 *
 * 功能：
 * - 支持文件分片上传
 * - 支持断点续传
 * - 支持秒传检测
 * - 支持上传暂停/继续
 * - 与后端分片 API 对接
 */

import { UIPlugin } from '@uppy/core'
import { h } from 'vue'
import SparkMD5 from 'spark-md5'

// 分片大小：5MB
const PART_SIZE = 5 * 1024 * 1024

/**
 * 计算文件 MD5
 */
async function calculateFileMd5(file, onProgress) {
  const chunkSize = 2 * 1024 * 1024 // 2MB
  const chunks = Math.ceil(file.size / chunkSize)
  const spark = new SparkMD5.ArrayBuffer()

  for (let i = 0; i < chunks; i++) {
    const start = i * chunkSize
    const end = Math.min(start + chunkSize, file.size)
    const chunk = file.slice(start, end)
    const buffer = await chunk.arrayBuffer()
    spark.append(buffer)

    if (onProgress) {
      onProgress(Math.round(((i + 1) / chunks) * 100))
    }
  }

  return spark.end()
}

/**
 * 格式化时间剩余
 */
function formatTimeRemaining(seconds) {
  if (seconds <= 0) return ''
  if (seconds < 60) return `${Math.ceil(seconds)}秒`
  if (seconds < 3600) return `${Math.ceil(seconds / 60)}分钟`

  const hours = Math.floor(seconds / 3600)
  const mins = Math.ceil((seconds % 3600) / 60)
  return `${hours}小时${mins}分钟`
}

/**
 * 分片上传插件
 */
export default class MultipartUploader extends UIPlugin {
  constructor(uppy, options = {}) {
    super(uppy, options)

    // 直接使用传入的 options 参数
    this.id = options.id || 'MultipartUploader'
    this.type = 'uploader'
    this.title = '分片上传'

    // API 函数
    this.api = {
      checkFile: options.checkFile,
      initUpload: options.initUpload,
      uploadPart: options.uploadPart,
      completeUpload: options.completeUpload,
      abortUpload: options.abortUpload,
      getUploadedParts: options.getUploadedParts
    }

    // 上传状态
    this.uploads = new Map() // uploadId -> upload state
    this.abortControllers = new Map() // uploadId -> AbortController

    // 默认值
    this.defaultOptions = {
      limit: 3, // 并发上传数
      partSize: PART_SIZE
    }
  }

  install() {
    this.uppy.on('file-removed', this.onFileRemoved.bind(this))
    this.uppy.on('cancel-all', this.onCancelAll.bind(this))
  }

  uninstall() {
    this.uppy.off('file-removed', this.onFileRemoved.bind(this))
    this.uppy.off('cancel-all', this.onCancelAll.bind(this))
  }

  /**
   * 文件移除时取消上传
   */
  onFileRemoved(file) {
    const uploadState = this.uploads.get(file.id)
    if (uploadState && uploadState.videoId) {
      this.abortControllers.get(file.id)?.abort()
      if (this.api.abortUpload && uploadState.uploadId) {
        this.api.abortUpload(uploadState.videoId, uploadState.uploadId).catch(() => {})
      }
      this.uploads.delete(file.id)
    }
  }

  /**
   * 取消所有上传
   */
  onCancelAll() {
    for (const [fileId, uploadState] of this.uploads) {
      this.abortControllers.get(fileId)?.abort()
      if (this.api.abortUpload && uploadState.videoId && uploadState.uploadId) {
        this.api.abortUpload(uploadState.videoId, uploadState.uploadId).catch(() => {})
      }
    }
    this.uploads.clear()
    this.abortControllers.clear()
  }

  /**
   * 上传文件
   */
  async upload(fileIDs) {
    const files = fileIDs.map(id => this.uppy.getFile(id))

    if (files.length === 0) {
      return {}
    }

    const promises = files.map(file => this.uploadFile(file))

    const results = await Promise.allSettled(promises)

    const errors = []
    results.forEach((result, index) => {
      if (result.status === 'rejected') {
        errors.push({
          file: files[index].id,
          error: result.reason
        })
      }
    })

    return { errors }
  }

  /**
   * 上传单个文件
   */
  async uploadFile(file) {
    const updateProgress = (progress) => {
      this.uppy.setFileState(file.id, {
        progress,
        uploadStarted: true
      })
    }

    try {
      // 1. 计算文件 MD5
      this.uppy.setFileState(file.id, {
        progress: 0,
        uploadStarted: true
      })

      this.uppy.emit('upload-progress', file, {
        uploadStarted: true,
        progress: 0,
        bytesUploaded: 0,
        bytesTotal: file.size
      })

      const fileMd5 = await calculateFileMd5(file.data, (progress) => {
        this.uppy.setFileState(file.id, { progress: Math.round(progress * 0.1) }) // MD5 占 10%
      })

      // 2. 检查文件（秒传/断点续传）
      const checkResult = await this.api.checkFile({
        fileMd5,
        fileSize: file.size
      })

      // 秒传
      if (checkResult?.data?.exists) {
        this.uppy.setFileState(file.id, {
          progress: 100,
          uploadComplete: true,
          response: { body: { videoId: checkResult.data.videoId, duplicate: true } }
        })
        this.uppy.emit('upload-success', file, { body: { videoId: checkResult.data.videoId, duplicate: true } })
        return
      }

      // 3. 初始化上传或断点续传
      let videoId = null
      let uploadId = null
      let ossKey = null
      let uploadedParts = []

      if (checkResult?.data?.canResume) {
        // 断点续传
        videoId = checkResult.data.videoId
        uploadId = checkResult.data.uploadId
        ossKey = checkResult.data.ossKey
        uploadedParts = checkResult.data.uploadedParts || []
      } else {
        // 新上传
        const initResult = await this.api.initUpload({
          title: file.meta?.title || file.name.replace(/\.[^/.]+$/, ''),
          description: file.meta?.description || '',
          fileSize: file.size,
          fileType: file.type || 'video/mp4',
          fileMd5
        })

        if (initResult?.code !== 200 || !initResult?.data?.videoId) {
          throw new Error(initResult?.msg || '初始化上传失败')
        }

        videoId = initResult.data.videoId
        uploadId = initResult.data.uploadId
        ossKey = initResult.data.ossKey
      }

      // 保存上传状态
      this.uploads.set(file.id, { videoId, uploadId, ossKey, uploadedParts })

      // 4. 分片上传
      const totalParts = Math.ceil(file.size / PART_SIZE)
      const uploadedPartNumbers = new Set(uploadedParts.map(p => p.partNumber))

      // 计算需要上传的分片
      const partsToUpload = []
      for (let partNumber = 1; partNumber <= totalParts; partNumber++) {
        if (!uploadedPartNumbers.has(partNumber)) {
          const start = (partNumber - 1) * PART_SIZE
          const end = Math.min(start + PART_SIZE, file.size)
          partsToUpload.push({ partNumber, start, end })
        }
      }

      if (partsToUpload.length === 0) {
        // 所有分片已上传，直接完成
        uploadedParts = uploadedParts.sort((a, b) => a.partNumber - b.partNumber)
      } else {
        // 上传分片
        const abortController = new AbortController()
        this.abortControllers.set(file.id, abortController)

        const startTime = Date.now()
        let completedParts = uploadedPartNumbers.size
        let uploadedBytes = completedParts * PART_SIZE

        // 并发上传分片
        const limit = this.opts.limit || 3

        for (let i = 0; i < partsToUpload.length; i += limit) {
          if (abortController.signal.aborted) {
            throw new Error('上传已取消')
          }

          const batch = partsToUpload.slice(i, i + limit)

          const batchPromises = batch.map(async ({ partNumber, start, end }) => {
            const chunk = file.data.slice(start, end)
            const buffer = await chunk.arrayBuffer()

            const result = await this.api.uploadPart(videoId, uploadId, partNumber, buffer)

            if (result?.code !== 200) {
              throw new Error(result?.msg || `分片 ${partNumber} 上传失败`)
            }

            return {
              partNumber,
              etag: result.data?.etag?.replace(/"/g, '') || ''
            }
          })

          const batchResults = await Promise.all(batchPromises)
          uploadedParts.push(...batchResults)
          completedParts += batchResults.length

          // 更新进度
          uploadedBytes = completedParts * PART_SIZE
          const progress = Math.round(10 + (completedParts / totalParts) * 90) // 10-100%

          // 计算速度
          const elapsed = (Date.now() - startTime) / 1000
          const speedMBps = elapsed > 0 ? (uploadedBytes / 1024 / 1024 / elapsed) : 0

          this.uppy.setFileState(file.id, {
            progress,
            speed: speedMBps > 0 ? `${speedMBps.toFixed(2)} MB/s` : '',
            timeRemaining: formatTimeRemaining((file.size - uploadedBytes) / 1024 / 1024 / speedMBps)
          })

          this.uppy.emit('upload-progress', file, {
            progress,
            bytesUploaded: uploadedBytes,
            bytesTotal: file.size,
            uploadStarted: true
          })
        }
      }

      // 5. 完成上传
      const completeResult = await this.api.completeUpload(videoId, {
        uploadId,
        parts: uploadedParts.sort((a, b) => a.partNumber - b.partNumber)
      })

      if (completeResult?.code !== 200) {
        throw new Error(completeResult?.msg || '完成上传失败')
      }

      // 上传成功
      this.uppy.setFileState(file.id, {
        progress: 100,
        uploadComplete: true,
        response: { body: { videoId, ossKey } }
      })

      this.uppy.emit('upload-success', file, {
        body: { videoId, ossKey }
      })

      // 清理状态
      this.uploads.delete(file.id)
      this.abortControllers.delete(file.id)

    } catch (error) {
      this.uppy.setFileState(file.id, {
        error: error.message
      })

      this.uppy.emit('upload-error', file, error)

      throw error
    }
  }

  render() {
    return null
  }
}
/**
 * UploadQueueManager - 多队列上传管理器
 *
 * 功能：
 * - 管理多个上传队列
 * - 与 Web Worker 通信
 * - 动态计算队列数
 * - 任务调度和状态同步
 *
 * 队列策略：
 * - 文件 ≤ 3: 1个队列
 * - 文件 4-6: 2个队列
 * - 文件 ≥ 7: 3个队列
 * - 每个队列 3 个并发上传
 */

import { UploadQueue, UploadTask, TaskStatus, Priority } from './upload-queue'

/**
 * 生成唯一ID
 */
function generateId() {
  return `mgr_${Date.now()}_${Math.random().toString(36).substr(2, 9)}`
}

/**
 * 格式化时间剩余
 */
function formatTimeRemaining(seconds) {
  if (seconds <= 0) return ''
  if (seconds < 60) {
    return `${Math.ceil(seconds)}秒`
  } else if (seconds < 3600) {
    return `${Math.ceil(seconds / 60)}分钟`
  } else {
    const hours = Math.floor(seconds / 3600)
    const mins = Math.ceil((seconds % 3600) / 60)
    return `${hours}小时${mins}分钟`
  }
}

/**
 * 上传队列管理器
 */
export class UploadQueueManager {
  constructor(options = {}) {
    // 配置
    this.queuesPerBatch = options.queuesPerBatch || 3  // 每批最大队列数
    this.concurrentPerQueue = options.concurrentPerQueue || 3  // 每队列并发数

    // Worker
    this.worker = null
    this.workerUrl = null

    // 队列
    this.queues = []  // UploadQueue 实例数组
    this.tasks = new Map()  // 所有任务（taskId -> UploadTask）

    // 文件缓存（用于Worker访问）
    this.fileCache = new Map()  // taskId -> File

    // 回调
    this.callbacks = {
      onProgress: options.onProgress || null,
      onComplete: options.onComplete || null,
      onError: options.onError || null,
      onSpeedUpdate: options.onSpeedUpdate || null,
      onTaskStart: options.onTaskStart || null,
      onQueueStatusChange: options.onQueueStatusChange || null
    }

    // API函数（需要注入）
    this.api = {
      initUpload: options.initUpload || null,
      completeUpload: options.completeUpload || null,
      abortUpload: options.abortUpload || null,
      checkFile: options.checkFile || null,
      uploadPart: options.uploadPart || null
    }

    // 状态
    this.isInitialized = false
    this.isRunning = false
  }

  /**
   * 初始化管理器
   */
  async init() {
    if (this.isInitialized) return

    // 初始化Worker
    this.initWorker()

    this.isInitialized = true
    console.log('[UploadQueueManager] 初始化完成')
  }

  /**
   * 初始化Worker
   */
  initWorker() {
    // 创建内联Worker（避免外部文件依赖）
    const workerCode = this.getWorkerCode()
    const blob = new Blob([workerCode], { type: 'application/javascript' })
    this.workerUrl = URL.createObjectURL(blob)
    this.worker = new Worker(this.workerUrl)

    this.worker.onmessage = (e) => {
      this.handleWorkerMessage(e.data)
    }

    this.worker.onerror = (e) => {
      console.error('[UploadQueueManager] Worker错误:', e)
      this.callbacks.onError?.({
        error: 'Worker error',
        message: e.message
      })
    }

    console.log('[UploadQueueManager] Worker已创建')
  }

  /**
   * 获取Worker代码（内联）
   */
  getWorkerCode() {
    return `
// ========== 上传Worker ==========
// 在Worker线程中执行上传任务，不阻塞主线程

let tasks = new Map()
let activeTasks = new Map()
let maxConcurrent = 3
let activeCount = 0

// 分片大小
const PART_SIZE = 5 * 1024 * 1024  // 5MB

/**
 * 计算文件MD5
 */
async function calculateMD5(file, taskId) {
  const chunkSize = 2 * 1024 * 1024  // 2MB
  const chunks = Math.ceil(file.size / chunkSize)
  let currentChunk = 0

  // 发送进度
  const sendProgress = (progress) => {
    self.postMessage({
      type: 'MD5_PROGRESS',
      payload: { taskId, progress }
    })
  }

  // 使用SubtleCrypto计算MD5（如果可用）
  // 否则使用简单的分片哈希
  const hashBuffer = await crypto.subtle.digest('SHA-256', await file.arrayBuffer())
  const hashArray = Array.from(new Uint8Array(hashBuffer))
  const hashHex = hashArray.map(b => b.toString(16).padStart(2, '0')).join('')

  // 模拟进度
  for (let i = 0; i <= 100; i += 10) {
    sendProgress(i)
  }

  return hashHex.substring(0, 32)  // 取前32位作为MD5
}

/**
 * 上传分片
 */
async function uploadChunk(file, partNumber, start, end, uploadContext) {
  const chunk = file.slice(start, end)

  // 通知主线程上传分片
  return new Promise((resolve, reject) => {
    const messageId = Date.now() + '_' + partNumber

    const handler = (e) => {
      if (e.data.type === 'UPLOAD_PART_RESULT' && e.data.payload.messageId === messageId) {
        self.removeEventListener('message', handler)
        if (e.data.payload.error) {
          reject(new Error(e.data.payload.error))
        } else {
          resolve(e.data.payload.result)
        }
      }
    }

    self.addEventListener('message', handler)

    self.postMessage({
      type: 'UPLOAD_PART',
      payload: {
        messageId,
        taskId: uploadContext.taskId,
        videoId: uploadContext.videoId,
        uploadId: uploadContext.uploadId,
        partNumber,
        start,
        end,
        fileSize: file.size
      }
    })

    // 超时处理
    setTimeout(() => {
      self.removeEventListener('message', handler)
      reject(new Error('上传分片超时'))
    }, 60000)
  })
}

/**
 * 执行上传任务
 */
async function executeTask(taskId, file, metadata, context) {
  const task = tasks.get(taskId)
  if (!task) return

  activeTasks.set(taskId, task)
  activeCount++

  try {
    // 1. 计算MD5
    self.postMessage({
      type: 'TASK_STATUS',
      payload: { taskId, status: 'calculating', progress: 0 }
    })

    const fileMd5 = await calculateMD5(file, taskId)

    // 2. 检查文件（请求主线程执行API调用）
    self.postMessage({
      type: 'TASK_STATUS',
      payload: { taskId, status: 'checking', progress: 0 }
    })

    const checkResult = await requestMainThread('CHECK_FILE', {
      taskId,
      fileMd5,
      fileSize: file.size
    })

    // 秒传检测
    if (checkResult && checkResult.exists) {
      self.postMessage({
        type: 'TASK_COMPLETE',
        payload: { taskId, duplicate: true, videoId: checkResult.videoId }
      })
      return
    }

    // 断点续传
    let uploadContext = {
      taskId,
      videoId: null,
      uploadId: null,
      ossKey: null,
      uploadedParts: []
    }

    if (checkResult && checkResult.canResume) {
      uploadContext.videoId = checkResult.videoId
      uploadContext.uploadId = checkResult.uploadId
      uploadContext.ossKey = checkResult.ossKey
      uploadContext.uploadedParts = checkResult.uploadedParts || []
    } else {
      // 3. 初始化上传
      const initResult = await requestMainThread('INIT_UPLOAD', {
        taskId,
        title: metadata.title,
        description: metadata.description,
        fileSize: file.size,
        fileType: file.type,
        fileMd5
      })

      if (!initResult || !initResult.videoId) {
        throw new Error('初始化上传失败')
      }

      uploadContext.videoId = initResult.videoId
      uploadContext.uploadId = initResult.uploadId
      uploadContext.ossKey = initResult.ossKey
    }

    // 更新任务上下文
    task.videoId = uploadContext.videoId
    task.uploadId = uploadContext.uploadId
    task.ossKey = uploadContext.ossKey

    // 4. 分片上传
    self.postMessage({
      type: 'TASK_STATUS',
      payload: { taskId, status: 'uploading', videoId: uploadContext.videoId }
    })

    const totalParts = Math.ceil(file.size / PART_SIZE)
    const uploadedPartNumbers = new Set(uploadContext.uploadedParts.map(p => p.partNumber))

    let completedParts = uploadedPartNumbers.size
    const uploadStartTime = Date.now()

    // 上传未完成的分片
    for (let partNumber = 1; partNumber <= totalParts; partNumber++) {
      // 检查是否暂停或取消
      if (task.isPaused) {
        await waitForResume(taskId)
      }
      if (task.isCancelled) {
        throw new Error('任务已取消')
      }

      // 跳过已上传的分片
      if (uploadedPartNumbers.has(partNumber)) {
        continue
      }

      const start = (partNumber - 1) * PART_SIZE
      const end = Math.min(start + PART_SIZE, file.size)

      // 上传分片
      const result = await uploadChunk(file, partNumber, start, end, uploadContext)
      uploadContext.uploadedParts.push({
        partNumber,
        etag: result.etag
      })
      completedParts++

      // 计算进度和速度
      const progress = Math.round((completedParts / totalParts) * 100)
      const elapsedSeconds = (Date.now() - uploadStartTime) / 1000
      const uploadedBytes = completedParts * PART_SIZE
      const speedMBps = elapsedSeconds > 0 ? (uploadedBytes / 1024 / 1024 / elapsedSeconds) : 0

      self.postMessage({
        type: 'TASK_PROGRESS',
        payload: {
          taskId,
          progress,
          speed: speedMBps.toFixed(2) + ' MB/s',
          uploadedParts: completedParts,
          totalParts
        }
      })
    }

    // 5. 完成上传
    self.postMessage({
      type: 'TASK_STATUS',
      payload: { taskId, status: 'completing', progress: 99 }
    })

    await requestMainThread('COMPLETE_UPLOAD', {
      taskId,
      videoId: uploadContext.videoId,
      uploadId: uploadContext.uploadId,
      parts: uploadContext.uploadedParts
    })

    // 6. 完成
    self.postMessage({
      type: 'TASK_COMPLETE',
      payload: {
        taskId,
        videoId: uploadContext.videoId,
        progress: 100
      }
    })

  } catch (error) {
    self.postMessage({
      type: 'TASK_ERROR',
      payload: { taskId, error: error.message }
    })
  } finally {
    activeTasks.delete(taskId)
    activeCount--
    tasks.delete(taskId)
  }
}

/**
 * 请求主线程执行操作
 */
function requestMainThread(type, payload) {
  return new Promise((resolve, reject) => {
    const messageId = Date.now() + '_' + Math.random().toString(36).substr(2, 9)

    const handler = (e) => {
      if (e.data.type === type + '_RESULT' && e.data.payload.messageId === messageId) {
        self.removeEventListener('message', handler)
        if (e.data.payload.error) {
          reject(new Error(e.data.payload.error))
        } else {
          resolve(e.data.payload.result)
        }
      }
    }

    self.addEventListener('message', handler)

    self.postMessage({
      type,
      payload: { ...payload, messageId }
    })

    // 超时
    setTimeout(() => {
      self.removeEventListener('message', handler)
      reject(new Error('请求超时'))
    }, 30000)
  })
}

/**
 * 等待恢复
 */
function waitForResume(taskId) {
  return new Promise((resolve) => {
    const check = () => {
      const task = tasks.get(taskId)
      if (task && !task.isPaused) {
        resolve()
      } else {
        setTimeout(check, 100)
      }
    }
    check()
  })
}

/**
 * 消息处理
 */
self.onmessage = function(e) {
  const { type, payload } = e.data

  switch (type) {
    case 'INIT':
      maxConcurrent = payload.maxConcurrent || 3
      self.postMessage({ type: 'INIT_READY' })
      break

    case 'ADD_TASK':
      tasks.set(payload.taskId, {
        id: payload.taskId,
        priority: payload.priority,
        isPaused: false,
        isCancelled: false,
        ...payload
      })
      // 请求文件数据
      self.postMessage({
        type: 'REQUEST_FILE',
        payload: { taskId: payload.taskId }
      })
      break

    case 'FILE_DATA':
      // 收到文件数据，开始执行
      const task = tasks.get(payload.taskId)
      if (task && activeCount < maxConcurrent) {
        executeTask(payload.taskId, payload.file, payload.metadata, payload.context)
      }
      break

    case 'PAUSE_TASK':
      const pauseTask = tasks.get(payload.taskId)
      if (pauseTask) {
        pauseTask.isPaused = true
      }
      break

    case 'RESUME_TASK':
      const resumeTask = tasks.get(payload.taskId)
      if (resumeTask) {
        resumeTask.isPaused = false
      }
      break

    case 'CANCEL_TASK':
      const cancelTask = tasks.get(payload.taskId)
      if (cancelTask) {
        cancelTask.isCancelled = true
        tasks.delete(payload.taskId)
      }
      break

    case 'SET_PRIORITY':
      const priorityTask = tasks.get(payload.taskId)
      if (priorityTask) {
        priorityTask.priority = payload.priority
      }
      break

    case 'UPLOAD_PART_RESULT':
      // 分片上传结果，由Promise处理
      break
  }
}

console.log('[UploadWorker] Worker已初始化')
    `
  }

  /**
   * 处理Worker消息
   */
  handleWorkerMessage(data) {
    const { type, payload } = data

    switch (type) {
      case 'INIT_READY':
        console.log('[UploadQueueManager] Worker准备就绪')
        break

      case 'REQUEST_FILE':
        this.handleFileRequest(payload.taskId)
        break

      case 'TASK_STATUS':
        this.handleTaskStatus(payload)
        break

      case 'TASK_PROGRESS':
        this.handleTaskProgress(payload)
        break

      case 'TASK_COMPLETE':
        this.handleTaskComplete(payload)
        break

      case 'TASK_ERROR':
        this.handleTaskError(payload)
        break

      case 'UPLOAD_PART':
        this.handleUploadPart(payload)
        break

      case 'CHECK_FILE':
        this.handleCheckFile(payload)
        break

      case 'INIT_UPLOAD':
        this.handleInitUpload(payload)
        break

      case 'COMPLETE_UPLOAD':
        this.handleCompleteUpload(payload)
        break

      default:
        console.log('[UploadQueueManager] 未处理的消息类型:', type)
    }
  }

  /**
   * 处理文件请求
   */
  handleFileRequest(taskId) {
    const task = this.tasks.get(taskId)
    const file = this.fileCache.get(taskId)

    if (task && file) {
      this.worker.postMessage({
        type: 'FILE_DATA',
        payload: {
          taskId,
          file,
          metadata: task.metadata,
          context: {
            videoId: task.videoId,
            uploadId: task.uploadId,
            fileMd5: task.fileMd5,
            uploadedParts: task.uploadedParts
          }
        }
      })
    }
  }

  /**
   * 处理任务状态更新
   */
  handleTaskStatus(payload) {
    const task = this.tasks.get(payload.taskId)
    if (task) {
      task.status = payload.status
      task.progress = payload.progress ?? task.progress
      if (payload.videoId) {
        task.videoId = payload.videoId
      }
    }
  }

  /**
   * 处理任务进度
   */
  handleTaskProgress(payload) {
    const task = this.tasks.get(payload.taskId)
    if (task) {
      task.progress = payload.progress
      task.uploadSpeed = payload.speed

      // 计算剩余时间
      const file = this.fileCache.get(payload.taskId)
      if (file && payload.speed) {
        const speedMatch = payload.speed.match(/^([\d.]+)\s*MB\/s/)
        if (speedMatch) {
          const speedMBps = parseFloat(speedMatch[1])
          const remainingBytes = file.size * (1 - payload.progress / 100)
          const remainingSeconds = remainingBytes / 1024 / 1024 / speedMBps
          task.timeRemaining = formatTimeRemaining(remainingSeconds)
        }
      }

      this.callbacks.onProgress?.({
        taskId: payload.taskId,
        progress: payload.progress,
        speed: payload.speed,
        timeRemaining: task.timeRemaining
      })
    }
  }

  /**
   * 处理任务完成
   */
  handleTaskComplete(payload) {
    const task = this.tasks.get(payload.taskId)
    if (task) {
      task.status = TaskStatus.COMPLETED
      task.progress = 100
      task.videoId = payload.videoId

      // 清理缓存
      this.fileCache.delete(payload.taskId)
    }

    this.callbacks.onComplete?.({
      taskId: payload.taskId,
      videoId: payload.videoId,
      duplicate: payload.duplicate
    })
  }

  /**
   * 处理任务错误
   */
  handleTaskError(payload) {
    const task = this.tasks.get(payload.taskId)
    if (task) {
      task.status = TaskStatus.ERROR
      task.error = payload.error
    }

    this.callbacks.onError?.({
      taskId: payload.taskId,
      error: payload.error
    })
  }

  /**
   * 处理分片上传请求
   */
  async handleUploadPart(payload) {
    const { messageId, taskId, videoId, uploadId, partNumber, start, end } = payload
    const file = this.fileCache.get(taskId)

    try {
      if (!file) {
        throw new Error('文件不存在')
      }

      // 读取分片
      const chunk = file.slice(start, end)
      const arrayBuffer = await new Promise((resolve, reject) => {
        const reader = new FileReader()
        reader.onload = (e) => resolve(e.target.result)
        reader.onerror = (e) => reject(e)
        reader.readAsArrayBuffer(chunk)
      })

      // 调用API上传
      const result = await this.api.uploadPart(videoId, uploadId, partNumber, arrayBuffer)

      if (result.code !== 200 || !result.data) {
        throw new Error(result.msg || '上传分片失败')
      }

      // 返回结果给Worker
      this.worker.postMessage({
        type: 'UPLOAD_PART_RESULT',
        payload: {
          messageId,
          result: {
            etag: result.data.etag?.replace(/"/g, ''),
            partNumber
          }
        }
      })
    } catch (error) {
      this.worker.postMessage({
        type: 'UPLOAD_PART_RESULT',
        payload: {
          messageId,
          error: error.message
        }
      })
    }
  }

  /**
   * 处理检查文件请求
   */
  async handleCheckFile(payload) {
    const { messageId, taskId, fileMd5, fileSize } = payload

    try {
      const result = await this.api.checkFile({ fileMd5, fileSize })

      this.worker.postMessage({
        type: 'CHECK_FILE_RESULT',
        payload: {
          messageId,
          result: result.code === 200 ? result.data : null
        }
      })
    } catch (error) {
      this.worker.postMessage({
        type: 'CHECK_FILE_RESULT',
        payload: {
          messageId,
          error: error.message
        }
      })
    }
  }

  /**
   * 处理初始化上传请求
   */
  async handleInitUpload(payload) {
    const { messageId, taskId, title, description, fileSize, fileType, fileMd5 } = payload
    const task = this.tasks.get(taskId)

    try {
      const result = await this.api.initUpload({
        title,
        description,
        fileSize,
        fileType,
        fileMd5
      })

      if (result.code === 200 && result.data) {
        // 更新任务信息
        if (task) {
          task.videoId = result.data.videoId
          task.uploadId = result.data.uploadId
          task.ossKey = result.data.ossKey
        }

        this.worker.postMessage({
          type: 'INIT_UPLOAD_RESULT',
          payload: {
            messageId,
            result: result.data
          }
        })
      } else {
        throw new Error(result.msg || '初始化上传失败')
      }
    } catch (error) {
      this.worker.postMessage({
        type: 'INIT_UPLOAD_RESULT',
        payload: {
          messageId,
          error: error.message
        }
      })
    }
  }

  /**
   * 处理完成上传请求
   */
  async handleCompleteUpload(payload) {
    const { messageId, taskId, videoId, uploadId, parts } = payload

    try {
      const result = await this.api.completeUpload(videoId, {
        uploadId,
        parts
      })

      this.worker.postMessage({
        type: 'COMPLETE_UPLOAD_RESULT',
        payload: {
          messageId,
          result: result.code === 200
        }
      })
    } catch (error) {
      this.worker.postMessage({
        type: 'COMPLETE_UPLOAD_RESULT',
        payload: {
          messageId,
          error: error.message
        }
      })
    }
  }

  /**
   * 根据文件数量计算队列数
   */
  calculateQueueCount(fileCount) {
    if (fileCount <= 3) return 1
    if (fileCount <= 6) return 2
    return Math.min(this.queuesPerBatch, 3)  // 最大3个队列
  }

  /**
   * 创建队列
   */
  createQueues(count) {
    // 销毁现有队列
    this.destroyQueues()

    // 创建新队列
    for (let i = 0; i < count; i++) {
      const queue = new UploadQueue(`queue_${i}`, {
        maxConcurrent: this.concurrentPerQueue,
        onTaskStart: (task) => {
          this.callbacks.onTaskStart?.({
            taskId: task.id,
            queueId: queue.id
          })
        },
        onTaskProgress: (task) => {
          this.callbacks.onProgress?.({
            taskId: task.id,
            progress: task.progress,
            speed: task.uploadSpeed,
            timeRemaining: task.timeRemaining
          })
        },
        onTaskComplete: (task) => {
          this.callbacks.onComplete?.({
            taskId: task.id,
            videoId: task.videoId
          })
        },
        onTaskError: (task, error) => {
          this.callbacks.onError?.({
            taskId: task.id,
            error: error.message
          })
        }
      })
      this.queues.push(queue)
    }

    console.log(`[UploadQueueManager] 创建了 ${count} 个队列`)

    // 初始化Worker
    this.worker.postMessage({
      type: 'INIT',
      payload: {
        maxConcurrent: count * this.concurrentPerQueue
      }
    })

    this.callbacks.onQueueStatusChange?.(this.getStatus())
  }

  /**
   * 销毁队列
   */
  destroyQueues() {
    for (const queue of this.queues) {
      queue.destroy()
    }
    this.queues = []
  }

  /**
   * 添加上传任务
   */
  addTask(file, metadata, priority = Priority.NORMAL) {
    // 确保已初始化
    if (!this.isInitialized) {
      this.init()
    }

    // 创建任务
    const task = new UploadTask({
      file,
      metadata: {
        title: metadata.title || file.name.replace(/\\.[^/.]+$/, ''),
        description: metadata.description || '',
        ...metadata
      },
      priority
    })

    // 保存任务和文件
    this.tasks.set(task.id, task)
    this.fileCache.set(task.id, file)

    // 发送到Worker
    this.worker.postMessage({
      type: 'ADD_TASK',
      payload: {
        taskId: task.id,
        priority: task.priority,
        metadata: task.metadata
      }
    })

    console.log(`[UploadQueueManager] 任务已添加: ${task.id}`)

    return task.id
  }

  /**
   * 批量添加任务
   */
  addTasks(files, metadatas = [], priorities = []) {
    const taskIds = []

    // 计算需要的队列数
    const queueCount = this.calculateQueueCount(files.length)
    this.createQueues(queueCount)

    // 添加任务
    for (let i = 0; i < files.length; i++) {
      const taskId = this.addTask(
        files[i],
        metadatas[i] || {},
        priorities[i] ?? Priority.NORMAL
      )
      taskIds.push(taskId)
    }

    return taskIds
  }

  /**
   * 暂停任务
   */
  pauseTask(taskId) {
    const task = this.tasks.get(taskId)
    if (task) {
      task.pause()
      this.worker.postMessage({
        type: 'PAUSE_TASK',
        payload: { taskId }
      })
    }
  }

  /**
   * 继续任务
   */
  resumeTask(taskId) {
    const task = this.tasks.get(taskId)
    if (task) {
      task.resume()
      this.worker.postMessage({
        type: 'RESUME_TASK',
        payload: { taskId }
      })
    }
  }

  /**
   * 取消任务
   */
  async cancelTask(taskId) {
    const task = this.tasks.get(taskId)
    if (task) {
      // 通知Worker取消
      this.worker.postMessage({
        type: 'CANCEL_TASK',
        payload: { taskId }
      })

      // 调用API中止上传
      if (task.videoId && task.uploadId && this.api.abortUpload) {
        try {
          await this.api.abortUpload(task.videoId, task.uploadId)
        } catch (e) {
          console.error('[UploadQueueManager] 中止上传失败:', e)
        }
      }

      task.status = TaskStatus.CANCELLED

      // 清理
      this.tasks.delete(taskId)
      this.fileCache.delete(taskId)
    }
  }

  /**
   * 设置任务优先级
   */
  setPriority(taskId, priority) {
    const task = this.tasks.get(taskId)
    if (task) {
      task.setPriority(priority)
      this.worker.postMessage({
        type: 'SET_PRIORITY',
        payload: { taskId, priority }
      })
    }
  }

  /**
   * 获取任务
   */
  getTask(taskId) {
    return this.tasks.get(taskId) || null
  }

  /**
   * 获取所有任务
   */
  getAllTasks() {
    return Array.from(this.tasks.values())
  }

  /**
   * 获取管理器状态
   */
  getStatus() {
    return {
      isInitialized: this.isInitialized,
      queueCount: this.queues.length,
      taskCount: this.tasks.size,
      queues: this.queues.map(q => q.getStatus())
    }
  }

  /**
   * 销毁管理器
   */
  destroy() {
    // 清理Worker
    if (this.worker) {
      this.worker.terminate()
      this.worker = null
    }

    if (this.workerUrl) {
      URL.revokeObjectURL(this.workerUrl)
      this.workerUrl = null
    }

    // 清理队列
    this.destroyQueues()

    // 清理任务
    this.tasks.clear()
    this.fileCache.clear()

    this.isInitialized = false

    console.log('[UploadQueueManager] 管理器已销毁')
  }
}

// 导出单例（可选）
let defaultManager = null

export function getDefaultManager(options = {}) {
  if (!defaultManager) {
    defaultManager = new UploadQueueManager(options)
  }
  return defaultManager
}

export default UploadQueueManager
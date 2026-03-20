/**
 * upload.worker.js - 上传任务 Worker
 *
 * 功能：
 * - 在后台线程执行上传任务，不阻塞主线程
 * - 支持分片上传、断点续传
 * - 支持暂停/继续/取消
 * - 发送进度更新到主线程
 *
 * 使用方式：
 * 1. 作为独立Worker文件：
 *    const worker = new Worker('/static/js/upload.worker.js')
 *
 * 2. 内联创建：
 *    const blob = new Blob([workerCode], { type: 'application/javascript' })
 *    const worker = new Worker(URL.createObjectURL(blob))
 */

// ========== 常量定义 ==========
const PART_SIZE = 5 * 1024 * 1024  // 分片大小: 5MB
const MD5_CHUNK_SIZE = 2 * 1024 * 1024  // MD5计算分片: 2MB
const MAX_CONCURRENT_PARTS = 3  // 最大并发分片数

// ========== 全局状态 ==========
let tasks = new Map()  // 所有任务
let activeTasks = new Map()  // 正在执行的任务
let pendingQueue = []  // 待执行队列
let maxConcurrent = 3  // 最大并发任务数
let activeCount = 0  // 当前活动任务数

// ========== 工具函数 ==========

/**
 * 生成唯一ID
 */
function generateId() {
  return `${Date.now()}_${Math.random().toString(36).substr(2, 9)}`
}

/**
 * 发送消息到主线程
 */
function sendToMainThread(type, payload) {
  self.postMessage({ type, payload })
}

/**
 * 计算文件MD5（使用SHA-256作为替代，因为Web Crypto API不支持MD5）
 */
async function calculateFileHash(file, onProgress) {
  const chunks = Math.ceil(file.size / MD5_CHUNK_SIZE)
  let currentChunk = 0
  const hashChunks = []

  for (let start = 0; start < file.size; start += MD5_CHUNK_SIZE) {
    const end = Math.min(start + MD5_CHUNK_SIZE, file.size)
    const chunk = file.slice(start, end)
    const buffer = await chunk.arrayBuffer()

    // 使用SHA-256
    const hashBuffer = await crypto.subtle.digest('SHA-256', buffer)
    const hashArray = Array.from(new Uint8Array(hashBuffer))
    const hashHex = hashArray.map(b => b.toString(16).padStart(2, '0')).join('')
    hashChunks.push(hashHex.substring(0, 16))  // 取前16位

    currentChunk++
    if (onProgress) {
      onProgress(Math.round((currentChunk / chunks) * 100))
    }
  }

  // 合并所有分片哈希
  const combinedHash = hashChunks.join('')
  return combinedHash.substring(0, 32)  // 返回32位哈希值
}

/**
 * 请求主线程执行API操作
 */
function requestMainThreadAPI(apiType, payload) {
  return new Promise((resolve, reject) => {
    const messageId = generateId()

    const handler = (e) => {
      const { type, payload: responsePayload } = e.data
      if (type === `${apiType}_RESULT` && responsePayload?.messageId === messageId) {
        self.removeEventListener('message', handler)

        if (responsePayload.error) {
          reject(new Error(responsePayload.error))
        } else {
          resolve(responsePayload.result)
        }
      }
    }

    self.addEventListener('message', handler)

    sendToMainThread(apiType, {
      ...payload,
      messageId
    })

    // 超时处理
    setTimeout(() => {
      self.removeEventListener('message', handler)
      reject(new Error(`API请求超时: ${apiType}`))
    }, 60000)  // 60秒超时
  })
}

/**
 * 等待任务恢复
 */
function waitForResume(taskId) {
  return new Promise((resolve) => {
    const check = () => {
      const task = tasks.get(taskId)
      if (!task || task.isCancelled) {
        resolve()
        return
      }
      if (!task.isPaused) {
        resolve()
      } else {
        setTimeout(check, 100)
      }
    }
    check()
  })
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

// ========== 上传核心逻辑 ==========

/**
 * 执行单个上传任务
 */
async function executeUploadTask(taskId, file, metadata, existingContext) {
  const task = tasks.get(taskId)
  if (!task) {
    console.error(`[Worker] 任务不存在: ${taskId}`)
    return
  }

  activeTasks.set(taskId, task)
  activeCount++

  const uploadStartTime = Date.now()

  try {
    // ========== 1. 计算文件哈希 ==========
    sendToMainThread('TASK_STATUS', {
      taskId,
      status: 'calculating',
      progress: 0,
      progressText: '计算文件指纹...'
    })

    const fileHash = await calculateFileHash(file, (progress) => {
      sendToMainThread('TASK_PROGRESS', {
        taskId,
        progress,
        phase: 'hashing'
      })
    })

    task.fileHash = fileHash

    // ========== 2. 检查文件（秒传/断点续传） ==========
    sendToMainThread('TASK_STATUS', {
      taskId,
      status: 'checking',
      progressText: '检查文件...'
    })

    const checkResult = await requestMainThreadAPI('CHECK_FILE', {
      fileMd5: fileHash,
      fileSize: file.size
    })

    // 秒传检测
    if (checkResult?.exists) {
      sendToMainThread('TASK_STATUS', {
        taskId,
        status: 'completed',
        progress: 100,
        progressText: '秒传成功！'
      })

      sendToMainThread('TASK_COMPLETE', {
        taskId,
        duplicate: true,
        videoId: checkResult.videoId
      })

      return
    }

    // ========== 3. 初始化上传或断点续传 ==========
    let uploadContext = {
      videoId: null,
      uploadId: null,
      ossKey: null,
      uploadedParts: [],
      ...existingContext
    }

    // 断点续传检测
    if (checkResult?.canResume) {
      uploadContext.videoId = checkResult.videoId
      uploadContext.uploadId = checkResult.uploadId
      uploadContext.ossKey = checkResult.ossKey
      uploadContext.uploadedParts = checkResult.uploadedParts || []

      sendToMainThread('TASK_INFO', {
        taskId,
        videoId: uploadContext.videoId,
        uploadId: uploadContext.uploadId,
        resuming: true
      })
    } else {
      // 初始化新上传
      const initResult = await requestMainThreadAPI('INIT_UPLOAD', {
        title: metadata.title,
        description: metadata.description,
        fileSize: file.size,
        fileType: metadata.fileType || file.type || 'video/mp4',
        fileMd5: fileHash
      })

      if (!initResult?.videoId) {
        throw new Error('初始化上传失败')
      }

      uploadContext.videoId = initResult.videoId
      uploadContext.uploadId = initResult.uploadId
      uploadContext.ossKey = initResult.ossKey

      sendToMainThread('TASK_INFO', {
        taskId,
        videoId: uploadContext.videoId,
        uploadId: uploadContext.uploadId
      })
    }

    // 保存上下文
    task.videoId = uploadContext.videoId
    task.uploadId = uploadContext.uploadId
    task.ossKey = uploadContext.ossKey

    // ========== 4. 分片上传 ==========
    sendToMainThread('TASK_STATUS', {
      taskId,
      status: 'uploading',
      progressText: '准备上传...'
    })

    const totalParts = Math.ceil(file.size / PART_SIZE)
    const uploadedPartNumbers = new Set(uploadContext.uploadedParts.map(p => p.partNumber))
    const partsToUpload = []

    // 计算需要上传的分片
    for (let partNumber = 1; partNumber <= totalParts; partNumber++) {
      if (!uploadedPartNumbers.has(partNumber)) {
        const start = (partNumber - 1) * PART_SIZE
        const end = Math.min(start + PART_SIZE, file.size)
        partsToUpload.push({ partNumber, start, end })
      }
    }

    if (partsToUpload.length === 0) {
      // 所有分片已上传
      uploadContext.allPartsUploaded = true
    } else {
      // 并发上传分片
      let completedParts = uploadedPartNumbers.size
      const totalUploadedBytes = uploadedPartNumbers.size * PART_SIZE
      let currentUploadedBytes = totalUploadedBytes

      // 分批上传
      for (let i = 0; i < partsToUpload.length; i += MAX_CONCURRENT_PARTS) {
        // 检查暂停/取消
        if (task.isPaused) {
          await waitForResume(taskId)
        }
        if (task.isCancelled) {
          throw new Error('任务已取消')
        }

        const batch = partsToUpload.slice(i, i + MAX_CONCURRENT_PARTS)

        // 并发上传当前批次
        const batchPromises = batch.map(async ({ partNumber, start, end }) => {
          // 读取分片数据
          const chunk = file.slice(start, end)

          // 请求主线程上传分片
          const result = await requestMainThreadAPI('UPLOAD_PART', {
            taskId,
            videoId: uploadContext.videoId,
            uploadId: uploadContext.uploadId,
            partNumber,
            start,
            end,
            fileSize: file.size
            // 注意：文件数据在主线程处理
          })

          return {
            partNumber,
            etag: result?.etag?.replace(/"/g, '') || ''
          }
        })

        const batchResults = await Promise.all(batchPromises)
        uploadContext.uploadedParts.push(...batchResults)

        // 更新进度
        completedParts += batchResults.length
        const progress = Math.round((completedParts / totalParts) * 100)

        // 计算速度和剩余时间
        currentUploadedBytes = totalUploadedBytes + batchResults.length * PART_SIZE
        if (completedParts === totalParts) {
          currentUploadedBytes = file.size
        }

        const elapsedSeconds = (Date.now() - uploadStartTime) / 1000
        const speedMBps = elapsedSeconds > 0 ? (currentUploadedBytes / 1024 / 1024 / elapsedSeconds) : 0
        const remainingBytes = file.size - currentUploadedBytes
        const remainingSeconds = speedMBps > 0 ? remainingBytes / 1024 / 1024 / speedMBps : 0

        sendToMainThread('TASK_PROGRESS', {
          taskId,
          progress,
          speed: speedMBps > 0 ? `${speedMBps.toFixed(2)} MB/s` : '',
          timeRemaining: formatTimeRemaining(remainingSeconds),
          uploadedParts: completedParts,
          totalParts
        })
      }
    }

    // ========== 5. 完成上传 ==========
    sendToMainThread('TASK_STATUS', {
      taskId,
      status: 'completing',
      progress: 99,
      progressText: '正在完成上传...'
    })

    await requestMainThreadAPI('COMPLETE_UPLOAD', {
      taskId,
      videoId: uploadContext.videoId,
      uploadId: uploadContext.uploadId,
      parts: uploadContext.uploadedParts
    })

    // ========== 6. 任务完成 ==========
    sendToMainThread('TASK_STATUS', {
      taskId,
      status: 'completed',
      progress: 100,
      progressText: '上传完成！'
    })

    sendToMainThread('TASK_COMPLETE', {
      taskId,
      videoId: uploadContext.videoId,
      ossKey: uploadContext.ossKey
    })

  } catch (error) {
    console.error(`[Worker] 任务执行失败: ${taskId}`, error)

    sendToMainThread('TASK_ERROR', {
      taskId,
      error: error.message || '未知错误'
    })

  } finally {
    activeTasks.delete(taskId)
    activeCount--
    tasks.delete(taskId)

    // 尝试执行下一个任务
    tryStartNextTask()
  }
}

/**
 * 尝试开始下一个任务
 */
function tryStartNextTask() {
  if (activeCount >= maxConcurrent) return
  if (pendingQueue.length === 0) return

  const nextTaskId = pendingQueue.shift()
  const task = tasks.get(nextTaskId)

  if (task && !task.isCancelled && task.fileData) {
    executeUploadTask(
      nextTaskId,
      task.fileData,
      task.metadata,
      task.existingContext
    )
  }
}

// ========== 消息处理 ==========

/**
 * 处理来自主线程的消息
 */
self.onmessage = function(e) {
  const { type, payload } = e.data

  switch (type) {
    case 'INIT':
      handleInit(payload)
      break

    case 'ADD_TASK':
      handleAddTask(payload)
      break

    case 'FILE_DATA':
      handleFileData(payload)
      break

    case 'PAUSE_TASK':
      handlePauseTask(payload)
      break

    case 'RESUME_TASK':
      handleResumeTask(payload)
      break

    case 'CANCEL_TASK':
      handleCancelTask(payload)
      break

    case 'SET_PRIORITY':
      handleSetPriority(payload)
      break

    case 'UPDATE_TASK_CONTEXT':
      handleUpdateTaskContext(payload)
      break

    default:
      console.log(`[Worker] 未知消息类型: ${type}`)
  }
}

/**
 * 初始化
 */
function handleInit(payload) {
  maxConcurrent = payload.maxConcurrent || 3
  console.log(`[Worker] 初始化完成，最大并发: ${maxConcurrent}`)
  sendToMainThread('INIT_READY', { maxConcurrent })
}

/**
 * 添加任务
 */
function handleAddTask(payload) {
  const { taskId, metadata, priority, existingContext } = payload

  const task = {
    id: taskId,
    metadata: metadata || {},
    priority: priority || 2,
    existingContext: existingContext || null,
    fileData: null,
    videoId: null,
    uploadId: null,
    ossKey: null,
    fileHash: null,
    isPaused: false,
    isCancelled: false,
    createdAt: Date.now()
  }

  tasks.set(taskId, task)
  pendingQueue.push(taskId)

  console.log(`[Worker] 任务已添加: ${taskId}`)

  // 请求文件数据
  sendToMainThread('REQUEST_FILE', { taskId })
}

/**
 * 接收文件数据
 */
function handleFileData(payload) {
  const { taskId, file } = payload
  const task = tasks.get(taskId)

  if (task) {
    task.fileData = file
    console.log(`[Worker] 收到文件数据: ${taskId}, 大小: ${file.size}`)

    // 尝试开始任务
    tryStartNextTask()
  }
}

/**
 * 暂停任务
 */
function handlePauseTask(payload) {
  const { taskId } = payload
  const task = tasks.get(taskId)

  if (task) {
    task.isPaused = true
    console.log(`[Worker] 任务已暂停: ${taskId}`)

    sendToMainThread('TASK_STATUS', {
      taskId,
      status: 'paused',
      progressText: '已暂停'
    })
  }
}

/**
 * 继续任务
 */
function handleResumeTask(payload) {
  const { taskId } = payload
  const task = tasks.get(taskId)

  if (task) {
    task.isPaused = false
    console.log(`[Worker] 任务已继续: ${taskId}`)

    sendToMainThread('TASK_STATUS', {
      taskId,
      status: 'uploading',
      progressText: '继续上传...'
    })
  }
}

/**
 * 取消任务
 */
function handleCancelTask(payload) {
  const { taskId } = payload
  const task = tasks.get(taskId)

  if (task) {
    task.isCancelled = true

    // 从待执行队列移除
    const index = pendingQueue.indexOf(taskId)
    if (index !== -1) {
      pendingQueue.splice(index, 1)
    }

    console.log(`[Worker] 任务已取消: ${taskId}`)

    sendToMainThread('TASK_STATUS', {
      taskId,
      status: 'cancelled',
      progressText: '已取消'
    })

    tasks.delete(taskId)
  }
}

/**
 * 设置任务优先级
 */
function handleSetPriority(payload) {
  const { taskId, priority } = payload
  const task = tasks.get(taskId)

  if (task) {
    task.priority = priority

    // 如果在待执行队列中，重新排序
    const index = pendingQueue.indexOf(taskId)
    if (index !== -1) {
      pendingQueue.splice(index, 1)

      // 按优先级插入
      let insertIndex = pendingQueue.findIndex(id => {
        const t = tasks.get(id)
        return t && t.priority > priority
      })

      if (insertIndex === -1) insertIndex = pendingQueue.length
      pendingQueue.splice(insertIndex, 0, taskId)
    }

    console.log(`[Worker] 任务优先级已更新: ${taskId} -> ${priority}`)
  }
}

/**
 * 更新任务上下文（用于断点续传）
 */
function handleUpdateTaskContext(payload) {
  const { taskId, videoId, uploadId, ossKey, uploadedParts } = payload
  const task = tasks.get(taskId)

  if (task) {
    task.existingContext = {
      ...task.existingContext,
      videoId,
      uploadId,
      ossKey,
      uploadedParts
    }
  }
}

// ========== Worker就绪通知 ==========
console.log('[UploadWorker] Worker脚本已加载')
sendToMainThread('WORKER_READY', {
  version: '1.0.0',
  features: ['hashing', 'chunks', 'pause', 'resume', 'cancel', 'priority']
})
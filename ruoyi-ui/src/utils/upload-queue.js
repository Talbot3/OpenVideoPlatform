/**
 * UploadQueue - 单个上传队列（优先级队列）
 *
 * 特性：
 * - 优先级队列（高优先级任务优先执行）
 * - 限制并发数
 * - 任务状态管理
 * - 支持暂停/继续/取消
 */

/**
 * 任务状态枚举
 */
export const TaskStatus = {
  PENDING: 'pending',       // 等待中
  RUNNING: 'running',       // 执行中
  PAUSED: 'paused',         // 已暂停
  COMPLETED: 'completed',   // 已完成
  ERROR: 'error',           // 失败
  CANCELLED: 'cancelled'    // 已取消
}

/**
 * 优先级枚举
 */
export const Priority = {
  HIGHEST: 0,   // 最高优先级（用户手动优先）
  HIGH: 1,      // 高优先级（新添加）
  NORMAL: 2,    // 普通优先级（断点续传）
  LOW: 3        // 低优先级（失败重试）
}

/**
 * 任务类
 */
export class UploadTask {
  constructor(options) {
    this.id = options.id || this.generateId()
    this.file = options.file
    this.metadata = options.metadata || {}
    this.priority = options.priority ?? Priority.NORMAL
    this.status = TaskStatus.PENDING
    this.progress = 0
    this.uploadSpeed = ''
    this.timeRemaining = ''
    this.error = null
    this.result = null

    // 上传相关数据
    this.videoId = options.videoId || null
    this.uploadId = options.uploadId || null
    this.ossKey = options.ossKey || null
    this.fileMd5 = options.fileMd5 || null
    this.uploadedParts = options.uploadedParts || []

    // 控制标志
    this.abortController = null
    this.isPaused = false
    this.isCancelled = false

    // 回调函数
    this.onProgress = options.onProgress || null
    this.onComplete = options.onComplete || null
    this.onError = options.onError || null
    this.onStart = options.onStart || null
  }

  generateId() {
    return `task_${Date.now()}_${Math.random().toString(36).substr(2, 9)}`
  }

  /**
   * 暂停任务
   */
  pause() {
    if (this.status === TaskStatus.RUNNING) {
      this.isPaused = true
      this.status = TaskStatus.PAUSED
    }
  }

  /**
   * 继续任务
   */
  resume() {
    if (this.status === TaskStatus.PAUSED) {
      this.isPaused = false
      this.status = TaskStatus.RUNNING
    }
  }

  /**
   * 取消任务
   */
  cancel() {
    this.isCancelled = true
    if (this.abortController) {
      this.abortController.abort()
    }
    this.status = TaskStatus.CANCELLED
  }

  /**
   * 设置优先级
   */
  setPriority(priority) {
    this.priority = priority
  }

  /**
   * 更新进度
   */
  updateProgress(progress, speed = '', remaining = '') {
    this.progress = progress
    this.uploadSpeed = speed
    this.timeRemaining = remaining
    if (this.onProgress) {
      this.onProgress(this)
    }
  }

  /**
   * 序列化（用于传递给Worker）
   */
  toJSON() {
    return {
      id: this.id,
      metadata: this.metadata,
      priority: this.priority,
      status: this.status,
      progress: this.progress,
      uploadSpeed: this.uploadSpeed,
      timeRemaining: this.timeRemaining,
      error: this.error,
      videoId: this.videoId,
      uploadId: this.uploadId,
      ossKey: this.ossKey,
      fileMd5: this.fileMd5,
      uploadedParts: this.uploadedParts,
      fileSize: this.file ? this.file.size : 0,
      fileName: this.file ? this.file.name : '',
      fileType: this.file ? this.file.type : ''
    }
  }
}

/**
 * 优先级队列类
 */
export class UploadQueue {
  constructor(id, options = {}) {
    this.id = id
    this.maxConcurrent = options.maxConcurrent || 3
    this.activeCount = 0
    this.pendingTasks = []  // 待执行任务（按优先级排序）
    this.activeTasks = new Map()  // 正在执行的任务
    this.allTasks = new Map()  // 所有任务（用于查找）

    // 统计信息
    this.completedCount = 0
    this.errorCount = 0

    // 任务执行器
    this.executor = options.executor || null

    // 事件回调
    this.onTaskStart = options.onTaskStart || null
    this.onTaskProgress = options.onTaskProgress || null
    this.onTaskComplete = options.onTaskComplete || null
    this.onTaskError = options.onTaskError || null
  }

  /**
   * 添加任务（按优先级插入）
   */
  addTask(task) {
    // 检查是否已存在
    if (this.allTasks.has(task.id)) {
      console.warn(`[Queue ${this.id}] 任务 ${task.id} 已存在`)
      return false
    }

    this.allTasks.set(task.id, task)

    // 如果有空闲槽位，直接开始执行
    if (this.activeCount < this.maxConcurrent && task.status === TaskStatus.PENDING) {
      this.startTask(task)
      return true
    }

    // 否则加入待执行队列（按优先级排序）
    const insertIndex = this.findInsertIndex(task.priority)
    this.pendingTasks.splice(insertIndex, 0, task)

    console.log(`[Queue ${this.id}] 任务 ${task.id} 加入队列，位置: ${insertIndex}，优先级: ${task.priority}`)

    return true
  }

  /**
   * 找到合适的插入位置（保持优先级顺序）
   */
  findInsertIndex(priority) {
    // 使用二分查找
    let left = 0
    let right = this.pendingTasks.length

    while (left < right) {
      const mid = Math.floor((left + right) / 2)
      if (this.pendingTasks[mid].priority <= priority) {
        left = mid + 1
      } else {
        right = mid
      }
    }

    return left
  }

  /**
   * 开始执行任务
   */
  async startTask(task) {
    this.activeTasks.set(task.id, task)
    this.activeCount++
    task.status = TaskStatus.RUNNING

    console.log(`[Queue ${this.id}] 开始执行任务: ${task.id}`)

    if (this.onTaskStart) {
      this.onTaskStart(task)
    }

    try {
      if (this.executor) {
        const result = await this.executor(task)
        task.result = result
        task.status = TaskStatus.COMPLETED
        task.progress = 100
        this.completedCount++

        if (this.onTaskComplete) {
          this.onTaskComplete(task, result)
        }
      }
    } catch (error) {
      task.status = TaskStatus.ERROR
      task.error = error.message
      this.errorCount++

      if (this.onTaskError) {
        this.onTaskError(task, error)
      }
    } finally {
      this.activeTasks.delete(task.id)
      this.activeCount--
      this.tryStartNext()
    }
  }

  /**
   * 尝试开始下一个任务
   */
  tryStartNext() {
    if (this.activeCount >= this.maxConcurrent) return
    if (this.pendingTasks.length === 0) return

    const task = this.pendingTasks.shift()
    if (task && task.status === TaskStatus.PENDING) {
      this.startTask(task)
    }
  }

  /**
   * 暂停任务
   */
  pauseTask(taskId) {
    const task = this.allTasks.get(taskId)
    if (task) {
      task.pause()
      console.log(`[Queue ${this.id}] 任务已暂停: ${taskId}`)
    }
  }

  /**
   * 继续任务
   */
  resumeTask(taskId) {
    const task = this.allTasks.get(taskId)
    if (task && task.status === TaskStatus.PAUSED) {
      task.resume()
      console.log(`[Queue ${this.id}] 任务已继续: ${taskId}`)
    }
  }

  /**
   * 取消任务
   */
  cancelTask(taskId) {
    const task = this.allTasks.get(taskId)
    if (task) {
      task.cancel()

      // 从待执行队列移除
      const index = this.pendingTasks.findIndex(t => t.id === taskId)
      if (index !== -1) {
        this.pendingTasks.splice(index, 1)
      }

      // 从活动任务移除
      if (this.activeTasks.has(taskId)) {
        this.activeTasks.delete(taskId)
        this.activeCount--
        this.tryStartNext()
      }

      console.log(`[Queue ${this.id}] 任务已取消: ${taskId}`)
    }
  }

  /**
   * 设置任务优先级
   */
  setTaskPriority(taskId, priority) {
    const task = this.allTasks.get(taskId)
    if (task) {
      const oldPriority = task.priority
      task.setPriority(priority)

      // 如果在待执行队列中，需要重新排序
      const index = this.pendingTasks.findIndex(t => t.id === taskId)
      if (index !== -1) {
        this.pendingTasks.splice(index, 1)
        const newIndex = this.findInsertIndex(priority)
        this.pendingTasks.splice(newIndex, 0, task)
        console.log(`[Queue ${this.id}] 任务优先级更新: ${taskId}, ${oldPriority} -> ${priority}`)
      }
    }
  }

  /**
   * 获取任务
   */
  getTask(taskId) {
    return this.allTasks.get(taskId) || null
  }

  /**
   * 获取队列状态
   */
  getStatus() {
    return {
      id: this.id,
      maxConcurrent: this.maxConcurrent,
      activeCount: this.activeCount,
      pendingCount: this.pendingTasks.length,
      completedCount: this.completedCount,
      errorCount: this.errorCount
    }
  }

  /**
   * 清空队列
   */
  clear() {
    // 取消所有任务
    for (const task of this.allTasks.values()) {
      task.cancel()
    }

    this.pendingTasks = []
    this.activeTasks.clear()
    this.allTasks.clear()
    this.activeCount = 0

    console.log(`[Queue ${this.id}] 队列已清空`)
  }

  /**
   * 销毁队列
   */
  destroy() {
    this.clear()
    this.executor = null
  }
}

export default UploadQueue
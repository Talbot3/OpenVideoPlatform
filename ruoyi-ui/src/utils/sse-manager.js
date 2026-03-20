/**
 * SSE 订阅生命周期管理器
 * 支持：状态机、自动重连、完成自动取消、内存泄漏防护
 *
 * 生命周期状态：
 * INITIAL -> CONNECTING -> CONNECTED -> RECEIVING -> DISCONNECTED
 *
 * 使用方法：
 * import sseManager from '@/utils/sse-manager'
 *
 * // 订阅特定视频
 * sseManager.subscribe(videoId, {
 *   onThumbnail: (data) => { ... },
 *   onProgress: (data) => { ... },
 *   onComplete: () => { ... }
 * })
 *
 * // 取消订阅
 * sseManager.unsubscribe(videoId)
 */

/**
 * 单个订阅实例
 */
class SSESubscription {
  constructor(videoId, callbacks, options) {
    this.videoId = videoId
    this.callbacks = {
      onThumbnail: callbacks.onThumbnail || (() => {}),
      onProgress: callbacks.onProgress || (() => {}),
      onError: callbacks.onError || (() => {}),
      onComplete: callbacks.onComplete || (() => {}),
      onStateChange: callbacks.onStateChange || (() => {})
    }
    this.options = options

    this.source = null
    this.state = 'INITIAL' // INITIAL, CONNECTING, CONNECTED, RECEIVING, DISCONNECTED
    this.reconnectAttempts = 0
    this.reconnectTimer = null
    this.heartbeatTimer = null
    this.createdAt = Date.now()
    this.lastMessageAt = null
    this.messageCount = 0
    this.autoUnsubscribeTimer = null
  }

  /**
   * 建立连接
   */
  connect() {
    if (this.state === 'CONNECTED' || this.state === 'CONNECTING') {
      console.warn(`[SSE] 连接已存在：videoId=${this.videoId}`)
      return
    }

    this._setState('CONNECTING')
    this._createConnection()
  }

  /**
   * 创建 EventSource 连接
   */
  _createConnection() {
    const url = `${this.options.baseURL}/video/stream/thumbnail?videoId=${this.videoId}&clientId=${this._getClientId()}`

    console.log(`[SSE] 创建连接：${url}`)
    this.source = new EventSource(url, { withCredentials: true })

    // 连接成功
    this.source.onopen = () => {
      console.log(`[SSE] 连接成功：videoId=${this.videoId}`)
      this._setState('CONNECTED')
      this.reconnectAttempts = 0
      this._startHeartbeat()
    }

    // 连接确认事件
    this.source.addEventListener('connected', (event) => {
      console.log(`[SSE] 服务器确认连接：videoId=${this.videoId}`)
      try {
        const data = JSON.parse(event.data)
        console.log(`[SSE] 客户端ID: ${data.clientId}`)
      } catch (e) {
        // 忽略解析错误
      }
    })

    // 接收缩略图事件
    this.source.addEventListener('thumbnail', (event) => {
      this.lastMessageAt = Date.now()
      this.messageCount++

      try {
        const data = JSON.parse(event.data)
        console.log(`[SSE] 收到缩略图：videoId=${this.videoId}`, data)

        this._setState('RECEIVING')
        this.callbacks.onThumbnail(data)

        // 自动取消订阅（缩略图已就绪）
        if (data.type === 'THUMBNAIL_READY') {
          this._scheduleAutoUnsubscribe(3000) // 3秒后取消
        }
      } catch (e) {
        console.error(`[SSE] 解析缩略图数据失败：videoId=${this.videoId}`, e)
      }
    })

    // 接收进度事件
    this.source.addEventListener('progress', (event) => {
      this.lastMessageAt = Date.now()
      this.messageCount++

      try {
        const data = JSON.parse(event.data)
        this._setState('RECEIVING')
        this.callbacks.onProgress(data)

        // 进度 100% 也触发自动取消（确保 UI 更新完成）
        if (data.progress >= 100) {
          this._scheduleAutoUnsubscribe(5000) // 5秒后取消
        }
      } catch (e) {
        console.error(`[SSE] 解析进度数据失败：videoId=${this.videoId}`, e)
      }
    })

    // 接收错误事件
    this.source.addEventListener('error', (event) => {
      this.lastMessageAt = Date.now()
      try {
        const data = JSON.parse(event.data)
        this.callbacks.onError(data)
      } catch (e) {
        // 忽略解析错误
      }
    })

    // 心跳
    this.source.addEventListener('heartbeat', (event) => {
      this._resetHeartbeat()
    })

    // 连接错误
    this.source.onerror = (error) => {
      console.error(`[SSE] 连接错误：videoId=${this.videoId}`, error)
      this._stopHeartbeat()
      this._handleError(error)
    }
  }

  /**
   * 错误处理与重连
   */
  _handleError(error) {
    if (this.state === 'DISCONNECTED') {
      return // 已手动断开，不重连
    }

    this.callbacks.onError({ videoId: this.videoId, error: error.message || 'Connection error' })

    // 重连逻辑
    if (this.reconnectAttempts < this.options.maxReconnectAttempts) {
      this.reconnectAttempts++
      const delay = this.options.reconnectDelay * Math.pow(1.5, this.reconnectAttempts - 1) // 指数退避

      console.log(`[SSE] ${Math.round(delay)}ms 后重连 (${this.reconnectAttempts}/${this.options.maxReconnectAttempts})`)
      this._setState('CONNECTING')

      this.reconnectTimer = setTimeout(() => {
        this._createConnection()
      }, delay)
    } else {
      console.error(`[SSE] 重连失败，已达最大次数：videoId=${this.videoId}`)
      this._setState('DISCONNECTED')
      this.callbacks.onError({
        videoId: this.videoId,
        error: 'Max reconnect attempts reached',
        maxReconnectReached: true
      })
    }
  }

  /**
   * 计划自动取消订阅
   */
  _scheduleAutoUnsubscribe(delay = 3000) {
    // 取消之前的自动取消计划
    if (this.autoUnsubscribeTimer) {
      clearTimeout(this.autoUnsubscribeTimer)
    }

    console.log(`[SSE] ${delay}ms 后自动取消订阅：videoId=${this.videoId}`)

    this.autoUnsubscribeTimer = setTimeout(() => {
      console.log(`[SSE] 执行自动取消订阅：videoId=${this.videoId}`)
      this.callbacks.onComplete({ videoId: this.videoId })
      if (this.options.onAutoUnsubscribe) {
        this.options.onAutoUnsubscribe(this.videoId)
      }
    }, delay)
  }

  /**
   * 断开连接
   */
  disconnect() {
    console.log(`[SSE] 手动断开：videoId=${this.videoId}`)
    this._setState('DISCONNECTED')
    this._cleanup()
  }

  /**
   * 清理资源
   */
  _cleanup() {
    if (this.source) {
      this.source.close()
      this.source = null
    }
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer)
      this.reconnectTimer = null
    }
    if (this.autoUnsubscribeTimer) {
      clearTimeout(this.autoUnsubscribeTimer)
      this.autoUnsubscribeTimer = null
    }
    this._stopHeartbeat()
  }

  /**
   * 启动心跳检测
   */
  _startHeartbeat() {
    this._stopHeartbeat()
    this.heartbeatTimer = setTimeout(() => {
      console.warn(`[SSE] 心跳超时：videoId=${this.videoId}`)
      this._handleError(new Error('Heartbeat timeout'))
    }, this.options.heartbeatTimeout)
  }

  /**
   * 重置心跳
   */
  _resetHeartbeat() {
    this._startHeartbeat()
  }

  /**
   * 停止心跳
   */
  _stopHeartbeat() {
    if (this.heartbeatTimer) {
      clearTimeout(this.heartbeatTimer)
      this.heartbeatTimer = null
    }
  }

  /**
   * 更新状态
   */
  _setState(newState) {
    const oldState = this.state
    if (oldState === newState) return

    this.state = newState
    console.log(`[SSE] 状态变更：${oldState} -> ${newState} (videoId=${this.videoId})`)
    this.callbacks.onStateChange({ videoId: this.videoId, oldState, newState })
  }

  /**
   * 获取客户端 ID
   */
  _getClientId() {
    let id = localStorage.getItem('sse_client_id')
    if (!id) {
      id = 'client_' + Math.random().toString(36).substring(2, 11)
      localStorage.setItem('sse_client_id', id)
    }
    return id
  }

  /**
   * 获取订阅信息
   */
  getInfo() {
    return {
      videoId: this.videoId,
      state: this.state,
      reconnectAttempts: this.reconnectAttempts,
      createdAt: this.createdAt,
      lastMessageAt: this.lastMessageAt,
      messageCount: this.messageCount
    }
  }
}

/**
 * SSE 订阅管理器
 */
class SSESubscriptionManager {
  constructor() {
    this.subscriptions = new Map() // videoId -> SSESubscription
    this.baseURL = process.env.VUE_APP_BASE_API || ''
    this.reconnectDelay = 3000 // 重连延迟 3 秒
    this.maxReconnectAttempts = 5 // 最大重连次数
    this.heartbeatTimeout = 45000 // 心跳超时 45 秒（服务端30秒心跳）
  }

  /**
   * 订阅视频更新
   * @param {string} videoId - 视频 ID
   * @param {object} callbacks - 回调函数
   * @returns {SSESubscription} 订阅对象
   */
  subscribe(videoId, callbacks = {}) {
    const id = String(videoId)

    // 检查是否已存在订阅
    if (this.subscriptions.has(id)) {
      console.warn(`[SSE Manager] 重复订阅：videoId=${id}，返回现有订阅`)
      return this.subscriptions.get(id)
    }

    const subscription = new SSESubscription(id, callbacks, {
      baseURL: this.baseURL,
      reconnectDelay: this.reconnectDelay,
      maxReconnectAttempts: this.maxReconnectAttempts,
      heartbeatTimeout: this.heartbeatTimeout,
      onAutoUnsubscribe: (videoId) => this._removeSubscription(videoId)
    })

    this.subscriptions.set(id, subscription)
    subscription.connect()

    console.log(`[SSE Manager] 订阅创建：videoId=${id}, 当前订阅数=${this.subscriptions.size}`)
    return subscription
  }

  /**
   * 取消订阅
   * @param {string} videoId - 视频 ID
   */
  unsubscribe(videoId) {
    const id = String(videoId)
    const subscription = this.subscriptions.get(id)
    if (subscription) {
      subscription.disconnect()
      this._removeSubscription(id)
    }
  }

  /**
   * 取消所有订阅
   */
  unsubscribeAll() {
    console.log(`[SSE Manager] 取消所有订阅，共 ${this.subscriptions.size} 个`)

    this.subscriptions.forEach((subscription, videoId) => {
      subscription.disconnect()
    })
    this.subscriptions.clear()
  }

  /**
   * 移除订阅记录
   */
  _removeSubscription(videoId) {
    const id = String(videoId)
    const existed = this.subscriptions.delete(id)
    if (existed) {
      console.log(`[SSE Manager] 订阅移除：videoId=${id}, 剩余订阅数=${this.subscriptions.size}`)
    }
  }

  /**
   * 检查是否已订阅
   */
  isSubscribed(videoId) {
    return this.subscriptions.has(String(videoId))
  }

  /**
   * 获取活跃订阅数
   */
  getActiveCount() {
    return this.subscriptions.size
  }

  /**
   * 获取所有订阅状态
   */
  getSubscriptionStatus() {
    const status = {}
    this.subscriptions.forEach((subscription, videoId) => {
      status[videoId] = subscription.getInfo()
    })
    return status
  }

  /**
   * 获取订阅详情
   */
  getSubscription(videoId) {
    return this.subscriptions.get(String(videoId))
  }

  /**
   * 设置配置
   */
  setConfig(options = {}) {
    if (options.reconnectDelay) this.reconnectDelay = options.reconnectDelay
    if (options.maxReconnectAttempts) this.maxReconnectAttempts = options.maxReconnectAttempts
    if (options.heartbeatTimeout) this.heartbeatTimeout = options.heartbeatTimeout
    if (options.baseURL) this.baseURL = options.baseURL
  }
}

// 导出单例
export default new SSESubscriptionManager()

// 同时导出类供测试使用
export { SSESubscriptionManager, SSESubscription }
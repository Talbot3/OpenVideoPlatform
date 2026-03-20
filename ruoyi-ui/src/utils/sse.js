/**
 * SSE 连接管理器
 * 用于实时接收缩略图生成通知
 *
 * 使用方法:
 * import sseManager from '@/utils/sse'
 *
 * // 连接并订阅事件
 * sseManager
 *   .on('thumbnail', (data) => { console.log('缩略图就绪', data) })
 *   .on('progress', (data) => { console.log('进度更新', data) })
 *   .connect() // 或 .connect(videoId) 订阅特定视频
 *
 * // 断开连接
 * sseManager.disconnect()
 */

class SSEManager {
  constructor() {
    this.source = null
    this.reconnectTimer = null
    this.listeners = new Map()
    this.baseURL = process.env.VUE_APP_BASE_API || ''
    this.reconnectAttempts = 0
    this.maxReconnectAttempts = 5
    this.connected = false
    this.videoId = null
  }

  /**
   * 连接 SSE 服务
   * @param {string} videoId - 可选，订阅特定视频
   * @returns {SSEManager} this - 支持链式调用
   */
  connect(videoId = null) {
    // 如果已有连接，先断开
    if (this.source) {
      this.disconnect()
    }

    this.videoId = videoId
    const url = videoId
      ? `${this.baseURL}/video/stream/thumbnail?videoId=${videoId}`
      : `${this.baseURL}/video/stream/thumbnail`

    console.log('[SSE] 正在连接:', url)

    try {
      this.source = new EventSource(url, {
        withCredentials: true
      })

      // 连接成功
      this.source.onopen = () => {
        console.log('[SSE] 连接已建立')
        this.connected = true
        this.reconnectAttempts = 0
        this.reconnectTimer = null
      }

      // 连接确认
      this.source.addEventListener('connected', (event) => {
        console.log('[SSE] 服务器确认连接:', event.data)
        try {
          const data = JSON.parse(event.data)
          console.log('[SSE] 客户端ID:', data.clientId)
        } catch (e) {
          // 忽略解析错误
        }
      })

      // 接收缩略图事件
      this.source.addEventListener('thumbnail', (event) => {
        console.log('[SSE] 收到缩略图通知')
        try {
          const data = JSON.parse(event.data)
          this.emit('thumbnail', data)
        } catch (e) {
          console.error('[SSE] 解析缩略图数据失败:', e)
        }
      })

      // 接收进度事件
      this.source.addEventListener('progress', (event) => {
        try {
          const data = JSON.parse(event.data)
          this.emit('progress', data)
        } catch (e) {
          console.error('[SSE] 解析进度数据失败:', e)
        }
      })

      // 接收错误事件
      this.source.addEventListener('error', (event) => {
        console.log('[SSE] 收到错误事件')
        try {
          const data = JSON.parse(event.data)
          this.emit('error', data)
        } catch (e) {
          // 忽略解析错误
        }
      })

      // 心跳
      this.source.addEventListener('heartbeat', (event) => {
        console.log('[SSE] 心跳')
        this.emit('heartbeat', { time: event.data })
      })

      // 连接错误
      this.source.onerror = (err) => {
        console.error('[SSE] 连接错误:', err)
        this.connected = false

        // 关闭当前连接
        if (this.source) {
          this.source.close()
          this.source = null
        }

        // 断线重连 (指数退避)
        if (!this.reconnectTimer && this.reconnectAttempts < this.maxReconnectAttempts) {
          const delay = Math.min(1000 * Math.pow(2, this.reconnectAttempts), 30000)
          this.reconnectAttempts++

          console.log(`[SSE] ${delay / 1000}秒后尝试重连 (${this.reconnectAttempts}/${this.maxReconnectAttempts})`)

          this.reconnectTimer = setTimeout(() => {
            this.reconnectTimer = null
            this.connect(this.videoId)
          }, delay)
        } else if (this.reconnectAttempts >= this.maxReconnectAttempts) {
          console.error('[SSE] 重连次数已达上限')
          this.emit('maxReconnectReached', { attempts: this.reconnectAttempts })
        }
      }

    } catch (error) {
      console.error('[SSE] 创建连接失败:', error)
      this.emit('error', { message: '创建连接失败: ' + error.message })
    }

    return this
  }

  /**
   * 订阅事件
   * @param {string} event - 事件名称 (thumbnail, progress, error, heartbeat)
   * @param {Function} callback - 回调函数
   * @returns {SSEManager} this - 支持链式调用
   */
  on(event, callback) {
    if (!this.listeners.has(event)) {
      this.listeners.set(event, [])
    }
    this.listeners.get(event).push(callback)
    return this
  }

  /**
   * 取消订阅事件
   * @param {string} event - 事件名称
   * @param {Function} callback - 可选，不传则移除该事件所有监听器
   * @returns {SSEManager} this
   */
  off(event, callback = null) {
    if (!this.listeners.has(event)) {
      return this
    }

    if (callback) {
      const callbacks = this.listeners.get(event)
      const index = callbacks.indexOf(callback)
      if (index > -1) {
        callbacks.splice(index, 1)
      }
    } else {
      this.listeners.delete(event)
    }

    return this
  }

  /**
   * 触发事件
   * @param {string} event - 事件名称
   * @param {*} data - 事件数据
   */
  emit(event, data) {
    const callbacks = this.listeners.get(event) || []
    callbacks.forEach(cb => {
      try {
        cb(data)
      } catch (e) {
        console.error(`[SSE] 事件回调执行错误 (${event}):`, e)
      }
    })
  }

  /**
   * 断开连接
   */
  disconnect() {
    console.log('[SSE] 断开连接')

    if (this.source) {
      this.source.close()
      this.source = null
    }

    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer)
      this.reconnectTimer = null
    }

    this.connected = false
    this.reconnectAttempts = 0
  }

  /**
   * 检查是否已连接
   * @returns {boolean}
   */
  isConnected() {
    return this.connected && this.source !== null
  }

  /**
   * 重新连接
   */
  reconnect() {
    this.disconnect()
    this.connect(this.videoId)
  }

  /**
   * 获取客户端 ID (从 localStorage)
   * @returns {string}
   */
  getClientId() {
    let id = localStorage.getItem('sse_client_id')
    if (!id) {
      id = 'client_' + Math.random().toString(36).substring(2, 11)
      localStorage.setItem('sse_client_id', id)
    }
    return id
  }
}

// 导出单例
export default new SSEManager()
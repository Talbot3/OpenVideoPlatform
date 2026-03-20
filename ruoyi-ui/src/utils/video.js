import SparkMD5 from 'spark-md5'

/**
 * 计算文件的MD5值（用于秒传和断点续传）
 * @param {File} file - 文件对象
 * @param {Function} onProgress - 进度回调 (0-100)
 * @returns {Promise<string>} MD5值
 */
export function calculateFileMd5(file, onProgress) {
  return new Promise((resolve, reject) => {
    const chunkSize = 2 * 1024 * 1024 // 2MB分片计算MD5
    const chunks = Math.ceil(file.size / chunkSize)
    const spark = new SparkMD5.ArrayBuffer()
    const fileReader = new FileReader()
    let currentChunk = 0

    fileReader.onload = function(e) {
      spark.append(e.target.result)
      currentChunk++

      if (onProgress) {
        onProgress(Math.round((currentChunk / chunks) * 100))
      }

      if (currentChunk < chunks) {
        loadNext()
      } else {
        const md5 = spark.end()
        resolve(md5)
      }
    }

    fileReader.onerror = function(e) {
      reject(e)
    }

    function loadNext() {
      const start = currentChunk * chunkSize
      const end = Math.min(start + chunkSize, file.size)
      fileReader.readAsArrayBuffer(file.slice(start, end))
    }

    loadNext()
  })
}

/**
 * 带重试的fetch请求
 * @param {string} url - 请求URL
 * @param {Object} options - fetch选项
 * @param {number} maxRetries - 最大重试次数
 * @param {number} baseDelay - 基础延迟(ms)
 * @returns {Promise<Response>}
 */
export async function fetchWithRetry(url, options = {}, maxRetries = 3, baseDelay = 1000) {
  let lastError

  for (let i = 0; i <= maxRetries; i++) {
    try {
      const response = await fetch(url, options)
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}: ${response.statusText}`)
      }
      return response
    } catch (error) {
      lastError = error
      if (i < maxRetries) {
        // 指数退避 + 随机抖动
        const delay = baseDelay * Math.pow(2, i) + Math.random() * 1000
        console.log(`请求失败，${i + 1}秒后重试...`, error.message)
        await new Promise(resolve => setTimeout(resolve, delay))
      }
    }
  }

  throw new Error(`请求失败，已重试${maxRetries}次: ${lastError.message}`)
}

/**
 * 格式化文件大小
 * @param {number} bytes - 字节数
 * @returns {string} 格式化后的字符串
 */
export function formatFileSize(bytes) {
  if (!bytes || bytes === 0) return '0 B'
  const k = 1024
  const sizes = ['B', 'KB', 'MB', 'GB', 'TB']
  const i = Math.floor(Math.log(bytes) / Math.log(k))
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i]
}

/**
 * 转义 HTML 特殊字符，防止 XSS
 * @param {string} text - 原始文本
 * @returns {string} 转义后的文本
 */
export function escapeHtml(text) {
  if (!text) return ''
  const map = {
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#039;'
  }
  return text.replace(/[&<>"']/g, m => map[m])
}

/**
 * 防抖函数
 * @param {Function} fn - 要执行的函数
 * @param {number} delay - 延迟时间(ms)
 * @returns {Function} 防抖后的函数
 */
export function debounce(fn, delay = 300) {
  let timer = null
  return function (...args) {
    if (timer) clearTimeout(timer)
    timer = setTimeout(() => {
      fn.apply(this, args)
    }, delay)
  }
}

/**
 * 计算存储使用率百分比
 * @param {number} used - 已使用字节
 * @param {number} quota - 总配额字节
 * @returns {number} 百分比(0-100)
 */
export function calcUsagePercent(used, quota) {
  if (!quota || quota === 0) return 0
  const percent = (used / quota) * 100
  return Math.min(Math.round(percent), 100)
}

/**
 * 根据使用率获取进度条颜色
 * @param {number} percent - 百分比
 * @returns {string} 颜色值
 */
export function getProgressColor(percent) {
  if (percent > 90) return '#f56c6c'
  if (percent > 70) return '#e6a23c'
  return '#67c23a'
}

/**
 * 串行上传任务队列（简单可靠，无并发）
 * @param {Array} tasks - 任务数组
 * @param {Function} taskFn - 执行任务函数
 * @param {Function} onProgress - 进度回调 (completed, total)
 * @returns {Promise<Array>} 执行结果
 */
export async function serialUpload(tasks, taskFn, onProgress) {
  const results = []
  for (let i = 0; i < tasks.length; i++) {
    const result = await taskFn(tasks[i])
    results.push(result)
    if (onProgress) {
      onProgress(i + 1, tasks.length)
    }
  }
  return results
}

/**
 * 并行上传任务队列（简化版，使用Promise.all）
 * @param {Array} tasks - 任务数组
 * @param {Function} taskFn - 执行任务函数
 * @param {number} concurrency - 并发数
 * @param {Function} onProgress - 进度回调 (completed, total)
 * @returns {Promise<Array>} 执行结果
 */
export async function parallelUpload(tasks, taskFn, concurrency = 3, onProgress) {
  if (!tasks || tasks.length === 0) {
    return []
  }

  const results = new Array(tasks.length)
  let completed = 0

  // 将任务分批处理
  for (let i = 0; i < tasks.length; i += concurrency) {
    const batch = tasks.slice(i, i + concurrency)
    const batchResults = await Promise.all(
      batch.map((task, idx) => taskFn(task, i + idx))
    )

    // 保存结果
    for (let j = 0; j < batchResults.length; j++) {
      results[i + j] = batchResults[j]
    }

    // 更新进度
    completed += batchResults.length
    if (onProgress) {
      onProgress(completed, tasks.length)
    }
  }

  return results
}

/**
 * 从localStorage获取上传进度
 * @param {string} videoId - 视频ID
 * @returns {Object|null} 上传进度
 */
export function getUploadProgress(videoId) {
  try {
    const data = localStorage.getItem(`upload_${videoId}`)
    return data ? JSON.parse(data) : null
  } catch {
    return null
  }
}

/**
 * 保存上传进度到localStorage
 * @param {string} videoId - 视频ID
 * @param {Object} progress - 进度数据
 */
export function saveUploadProgress(videoId, progress) {
  try {
    localStorage.setItem(`upload_${videoId}`, JSON.stringify(progress))
  } catch (e) {
    console.warn('保存上传进度失败:', e)
  }
}

/**
 * 清除上传进度
 * @param {string} videoId - 视频ID
 */
export function clearUploadProgress(videoId) {
  try {
    localStorage.removeItem(`upload_${videoId}`)
  } catch (e) {
    console.warn('清除上传进度失败:', e)
  }
}

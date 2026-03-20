import request from '@/utils/request'

// 查询视频列表
export function listVideo(query) {
  return request({
    url: '/video/video/list',
    method: 'get',
    params: query
  })
}

// 查询我的视频
export function listMyVideo() {
  return request({
    url: '/video/video/mine',
    method: 'get'
  })
}

// 查询视频详细
export function getVideo(id) {
  return request({
    url: '/video/video/' + id,
    method: 'get'
  })
}

// 检查文件（秒传 + 断点续传）
export function checkFile(data) {
  return request({
    url: '/video/video/upload/check',
    method: 'post',
    data: data
  })
}

// 初始化上传
export function initUpload(data) {
  return request({
    url: '/video/video/upload/init',
    method: 'post',
    data: data
  })
}

// 获取已上传分片列表（断点续传）
export function getUploadedParts(videoId) {
  return request({
    url: '/video/video/upload/' + videoId + '/parts',
    method: 'get'
  })
}

// 服务器中转上传分片（不暴露OSS地址）
export function uploadPart(videoId, uploadId, partNumber, data) {
  return request({
    url: '/video/video/upload/' + videoId + '/part?uploadId=' + encodeURIComponent(uploadId) + '&partNumber=' + partNumber,
    method: 'put',
    data: data,
    headers: {
      'Content-Type': 'application/octet-stream'
    },
    // 禁用请求转换，直接发送二进制数据
    transformRequest: [(data) => data],
    // 增加超时时间
    timeout: 120000
  })
}

// 完成上传
export function completeUpload(videoId, data) {
  return request({
    url: '/video/video/upload/' + videoId + '/complete',
    method: 'post',
    data: data
  })
}

// 取消上传
export function abortUpload(videoId, uploadId) {
  return request({
    url: '/video/video/upload/' + videoId + '/abort',
    method: 'delete',
    params: { uploadId }
  })
}

// 修改视频
export function updateVideo(data) {
  return request({
    url: '/video/video/' + data.id,
    method: 'put',
    data: data
  })
}

// 删除视频
export function delVideo(id) {
  return request({
    url: '/video/video/' + id,
    method: 'delete'
  })
}

// 获取播放地址
export function getPlayUrl(id) {
  return request({
    url: '/video/video/' + id + '/play',
    method: 'get'
  })
}

// 获取缩略图地址
export function getThumbnailUrl(id) {
  return request({
    url: '/video/video/' + id + '/thumbnail',
    method: 'get'
  })
}
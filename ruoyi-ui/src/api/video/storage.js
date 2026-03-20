import request from '@/utils/request'

// 查询存储配额
export function getStorageQuota() {
  return request({
    url: '/video/storage/quota',
    method: 'get'
  })
}
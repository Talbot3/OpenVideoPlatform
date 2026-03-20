import router from './router'
import store from './store'
import { Message } from 'element-ui'
import NProgress from 'nprogress'
import 'nprogress/nprogress.css'
import { getToken } from '@/utils/auth'
import { isPathMatch } from '@/utils/validate'
import { isRelogin } from '@/utils/request'

// SSE 订阅管理器（按需导入，避免循环依赖）
let sseManager = null
const getSseManager = () => {
  if (!sseManager) {
    try {
      sseManager = require('@/utils/sse-manager').default
    } catch (e) {
      console.warn('[Permission] 无法加载 SSE 管理器')
    }
  }
  return sseManager
}

NProgress.configure({ showSpinner: false })

const whiteList = ['/login', '/register']

const isWhiteList = (path) => {
  return whiteList.some(pattern => isPathMatch(pattern, path))
}

/**
 * 检查是否需要清理 SSE 订阅
 * 当离开视频相关页面时清理
 */
const shouldCleanupSSE = (from, to) => {
  const videoPaths = ['/video/video', '/video/storage']
  const isLeavingVideoPage = videoPaths.some(p => from.path.includes(p))
  const isEnteringVideoPage = videoPaths.some(p => to.path.includes(p))

  return isLeavingVideoPage && !isEnteringVideoPage
}

router.beforeEach((to, from, next) => {
  NProgress.start()

  // 清理 SSE 订阅（离开视频页面时）
  if (shouldCleanupSSE(from, to)) {
    const manager = getSseManager()
    if (manager) {
      console.log('[Permission] 离开视频页面，清理 SSE 订阅')
      manager.unsubscribeAll()
    }
  }

  if (getToken()) {
    to.meta.title && store.dispatch('settings/setTitle', to.meta.title)
    /* has token*/
    if (to.path === '/login') {
      next({ path: '/' })
      NProgress.done()
    } else if (isWhiteList(to.path)) {
      next()
    } else {
      if (store.getters.roles.length === 0) {
        isRelogin.show = true
        // 判断当前用户是否已拉取完user_info信息
        store.dispatch('GetInfo').then(() => {
          isRelogin.show = false
          store.dispatch('GenerateRoutes').then(accessRoutes => {
            // 根据roles权限生成可访问的路由表
            router.addRoutes(accessRoutes) // 动态添加可访问路由表
            next({ ...to, replace: true }) // hack方法 确保addRoutes已完成
          })
        }).catch(err => {
            store.dispatch('LogOut').then(() => {
              Message.error(err)
              next({ path: '/' })
            })
          })
      } else {
        next()
      }
    }
  } else {
    // 没有token
    if (isWhiteList(to.path)) {
      // 在免登录白名单，直接进入
      next()
    } else {
      // 登出时清理 SSE 订阅
      const manager = getSseManager()
      if (manager) {
        console.log('[Permission] 用户未登录，清理 SSE 订阅')
        manager.unsubscribeAll()
      }

      next(`/login?redirect=${encodeURIComponent(to.fullPath)}`) // 否则全部重定向到登录页
      NProgress.done()
    }
  }
})

router.afterEach(() => {
  NProgress.done()
})

'use strict'
const path = require('path')

function resolve(dir) {
  return path.join(__dirname, dir)
}

const CompressionPlugin = require('compression-webpack-plugin')
const CopyWebpackPlugin = require('copy-webpack-plugin')

const name = process.env.VUE_APP_TITLE || '若依管理系统' // 网页标题

const baseUrl = 'http://127.0.0.1:8080' // 后端接口

const port = process.env.port || process.env.npm_config_port || 80 // 端口

// vue.config.js 配置说明
//官方vue.config.js 参考文档 https://cli.vuejs.org/zh/config/#css-loaderoptions
// 这里只列一部分，具体配置参考文档
module.exports = {
  // 部署生产环境和开发环境下的URL。
  // 默认情况下，Vue CLI 会假设你的应用是被部署在一个域名的根路径上
  // 例如 https://www.ruoyi.vip/。如果应用被部署在一个子路径上，你就需要用这个选项指定这个子路径。例如，如果你的应用被部署在 https://www.ruoyi.vip/admin/，则设置 baseUrl 为 /admin/。
  publicPath: process.env.NODE_ENV === "production" ? "/" : "/",
  // 在npm run build 或 yarn build 时 ，生成文件的目录名称（要和baseUrl的生产环境路径一致）（默认dist）
  outputDir: 'dist',
  // 用于放置生成的静态资源 (js、css、img、fonts) 的；（项目打包之后，静态资源会放在这个文件夹下）
  assetsDir: 'static',
  // 如果你不需要生产环境的 source map，可以将其设置为 false 以加速生产环境构建。
  productionSourceMap: false,
  transpileDependencies: ['quill', '@uppy'],
  // webpack-dev-server 相关配置
  devServer: {
    host: '127.0.0.1',
    port: port,
    open: true,
    proxy: {
      // detail: https://cli.vuejs.org/config/#devserver-proxy
      // /dev-api/* 会被代理到后端，并去掉 /dev-api 前缀
      // 例如: /dev-api/tus -> /tus
      [process.env.VUE_APP_BASE_API]: {
        target: baseUrl,
        changeOrigin: true,
        pathRewrite: {
          ['^' + process.env.VUE_APP_BASE_API]: ''
        },
        logLevel: 'debug'
      },
      // Tus 上传代理：处理 tus-js-client 直接使用 /tus/* 的情况
      '^/tus': {
        target: baseUrl,
        changeOrigin: true,
        logLevel: 'debug'
      },
      // springdoc proxy
      '^/v3/api-docs/(.*)': {
        target: baseUrl,
        changeOrigin: true
      }
    },
    disableHostCheck: true,
    sockHost: 'localhost',
    sockPort: port
  },
  css: {
    loaderOptions: {
      sass: {
        sassOptions: { outputStyle: "expanded" }
      }
    }
  },
  configureWebpack: {
    name: name,
    resolve: {
      alias: {
        '@': resolve('src'),
        // 修复 core-js 模块路径问题：es.* 重定向到垫片文件
        'core-js/modules/es.iterator.constructor.js': resolve('src/shims/core-js-modules/es.iterator.constructor.js'),
        'core-js/modules/es.iterator.every.js': resolve('src/shims/core-js-modules/es.iterator.every.js'),
        'core-js/modules/es.iterator.filter.js': resolve('src/shims/core-js-modules/es.iterator.filter.js'),
        'core-js/modules/es.iterator.find.js': resolve('src/shims/core-js-modules/es.iterator.find.js'),
        'core-js/modules/es.iterator.flat-map.js': resolve('src/shims/core-js-modules/es.iterator.flat-map.js'),
        'core-js/modules/es.iterator.for-each.js': resolve('src/shims/core-js-modules/es.iterator.for-each.js'),
        'core-js/modules/es.iterator.map.js': resolve('src/shims/core-js-modules/es.iterator.map.js'),
        'core-js/modules/es.iterator.reduce.js': resolve('src/shims/core-js-modules/es.iterator.reduce.js'),
        'core-js/modules/es.iterator.some.js': resolve('src/shims/core-js-modules/es.iterator.some.js'),
        'core-js/modules/es.iterator.from.js': resolve('src/shims/core-js-modules/es.iterator.from.js'),
        'core-js/modules/es.iterator.drop.js': resolve('src/shims/core-js-modules/es.iterator.drop.js'),
        'core-js/modules/es.iterator.take.js': resolve('src/shims/core-js-modules/es.iterator.take.js'),
        'core-js/modules/es.iterator.to-array.js': resolve('src/shims/core-js-modules/es.iterator.to-array.js'),
        'core-js/modules/es.iterator.dispose.js': resolve('src/shims/core-js-modules/es.iterator.dispose.js'),
        'core-js/modules/es.iterator.concat.js': resolve('src/shims/core-js-modules/es.iterator.concat.js'),
        'core-js/modules/es.map.get-or-insert.js': resolve('src/shims/core-js-modules/es.map.get-or-insert.js'),
        'core-js/modules/es.map.get-or-insert-computed.js': resolve('src/shims/core-js-modules/es.map.get-or-insert-computed.js'),
        'core-js/modules/es.weak-map.get-or-insert.js': resolve('src/shims/core-js-modules/es.weak-map.get-or-insert.js'),
        'core-js/modules/es.weak-map.get-or-insert-computed.js': resolve('src/shims/core-js-modules/es.weak-map.get-or-insert-computed.js'),
        'core-js/modules/es.uint8-array.set-from-base64.js': resolve('src/shims/core-js-modules/es.uint8-array.set-from-base64.js'),
        'core-js/modules/es.uint8-array.set-from-hex.js': resolve('src/shims/core-js-modules/es.uint8-array.set-from-hex.js'),
        'core-js/modules/es.uint8-array.to-base64.js': resolve('src/shims/core-js-modules/es.uint8-array.to-base64.js'),
        'core-js/modules/es.uint8-array.to-hex.js': resolve('src/shims/core-js-modules/es.uint8-array.to-hex.js'),
        'core-js/modules/es.json.parse.js': resolve('src/shims/core-js-modules/es.json.parse.js')
      }
    },
    plugins: [
      // http://doc.ruoyi.vip/ruoyi-vue/other/faq.html#使用gzip解压缩静态文件
      new CompressionPlugin({
        cache: false,                                  // 不启用文件缓存
        test: /\.(js|css|html|jpe?g|png|gif|svg)?$/i,  // 压缩文件格式
        filename: '[path][base].gz[query]',            // 压缩后的文件名
        algorithm: 'gzip',                             // 使用gzip压缩
        minRatio: 0.8,                                 // 压缩比例，小于 80% 的文件不会被压缩
        deleteOriginalAssets: false                    // 压缩后删除原文件
      }),
      // 复制 Worker 文件到 static 目录（生产环境）
      new CopyWebpackPlugin({
        patterns: [
          {
            from: path.resolve(__dirname, 'src/workers'),
            to: path.resolve(__dirname, 'dist/static/js'),
            noErrorOnMissing: true
          }
        ]
      })
    ],
    // 配置 Web Worker 支持
    module: {
      rules: [
        {
          test: /\.worker\.js$/,
          use: {
            loader: 'worker-loader',
            options: {
              filename: 'static/js/[name].[contenthash].js'
            }
          }
        }
      ]
    }
  },
  chainWebpack(config) {
    config.plugins.delete('preload') // TODO: need test
    config.plugins.delete('prefetch') // TODO: need test

    // set svg-sprite-loader
    config.module
      .rule('svg')
      .exclude.add(resolve('src/assets/icons'))
      .end()
    config.module
      .rule('icons')
      .test(/\.svg$/)
      .include.add(resolve('src/assets/icons'))
      .end()
      .use('svg-sprite-loader')
      .loader('svg-sprite-loader')
      .options({
        symbolId: 'icon-[name]'
      })
      .end()

    config.when(process.env.NODE_ENV !== 'development', config => {
          config
            .plugin('ScriptExtHtmlWebpackPlugin')
            .after('html')
            .use('script-ext-html-webpack-plugin', [{
            // `runtime` must same as runtimeChunk name. default is `runtime`
              inline: /runtime\..*\.js$/
            }])
            .end()

          config.optimization.splitChunks({
            chunks: 'all',
            cacheGroups: {
              libs: {
                name: 'chunk-libs',
                test: /[\\/]node_modules[\\/]/,
                priority: 10,
                chunks: 'initial' // only package third parties that are initially dependent
              },
              elementUI: {
                name: 'chunk-elementUI', // split elementUI into a single package
                test: /[\\/]node_modules[\\/]_?element-ui(.*)/, // in order to adapt to cnpm
                priority: 20 // the weight needs to be larger than libs and app or it will be packaged into libs or app
              },
              commons: {
                name: 'chunk-commons',
                test: resolve('src/components'), // can customize your rules
                minChunks: 3, //  minimum common number
                priority: 5,
                reuseExistingChunk: true
              }
            }
          })
          config.optimization.runtimeChunk('single')
    })
  }
}

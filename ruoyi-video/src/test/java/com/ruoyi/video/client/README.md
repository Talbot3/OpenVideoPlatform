# 视频上传端到端测试

## 测试文件
`/Users/wld/Downloads/Never_Gonna_Give_You_Up.mp4`

## 运行方式

### 方式1: 使用Maven运行JUnit测试
```bash
cd /Users/wld/Downloads/RuoYi-Vue
mvn test -pl ruoyi-video -Dtest=VideoUploadEndToEndTest
```

### 方式2: 使用运行脚本
```bash
cd /Users/wld/Downloads/RuoYi-Vue
./run_e2e_test.sh

# 或使用自定义文件
./run_e2e_test.sh /path/to/your/video.mp4
```

### 方式3: 直接编译运行Java类
```bash
cd /Users/wld/Downloads/RuoYi-Vue

# 1. 编译
mvn compile -pl ruoyi-video -q

# 2. 运行（需要添加Jackson依赖到classpath）
java -cp "ruoyi-video/target/classes:$(find ~/.m2/repository -name 'jackson*.jar' | tr '\n' ':')" \
  com.ruoyi.video.client.VideoUploadEndToEndClient
```

## 测试流程

1. **登录** - 获取JWT Token
2. **计算MD5** - 计算测试文件的MD5值
3. **检查文件** - 检查是否支持秒传或断点续传
4. **初始化上传** - 创建上传会话
5. **分片上传** - 并发上传5MB分片（默认3并发）
6. **完成上传** - 合并分片完成上传

## 测试输出示例

```
========================================
视频上传端到端测试
========================================
测试文件: /Users/wld/Downloads/Never_Gonna_Give_You_Up.mp4
文件大小: 3.42 MB
分片大小: 5.00 MB
========================================

[1/6] 登录获取Token...
✅ 登录成功

[2/6] 计算文件MD5...
  MD5: 70ad08f26604038071f9441e19994196

[3/6] 检查文件是否已存在...
  文件存在: false, 可续传: false

[4/6] 初始化上传...
✅ 初始化成功: videoId=123

[5/6] 开始分片上传...
  总分片数: 1
  进度: 100% (1/1) - 速度: 5.23 MB/s

[6/6] 完成上传...

========================================
✅ 上传成功！
总耗时: 0分2秒
平均速度: 1.71 MB/s
========================================
```

## 集成测试类

### VideoServiceIntegrationTest
- 测试 `abortUpload` 方法处理 null/空 uploadId
- 测试断点续传检查

### VideoUploadEndToEndTest
- SpringBoot 端到端测试
- 测试完整上传流程
- 测试秒传功能

### VideoUploadEndToEndClient
- 独立Java客户端
- 完全模拟真实上传
- 支持并发分片上传

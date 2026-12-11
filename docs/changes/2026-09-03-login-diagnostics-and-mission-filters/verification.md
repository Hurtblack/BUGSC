# 验证记录

日期：2026-09-03

## 自动化验证

执行：

```text
gradle --no-daemon :app:testOssDebugUnitTest :app:assembleOssDebug :app:assembleFullDebug
```

结果：`BUILD SUCCESSFUL`，107 个任务中 17 个执行、90 个为最新状态。

- OSS 单元测试通过，包括诊断日志脱敏、RSI Access Denied 识别、合法/非法任务筛选与前置条件解析、飞船在线标识到本地名称回退。
- OSS 调试包构建成功：`app/build/outputs/apk/oss/debug/SCMobiGlas-debug-v1.1.1.apk`。
- full 调试包构建成功：`app/build/outputs/apk/full/debug/SCMobiGlas-debug-v1.1.1.apk`。
- `git diff --check` 通过。

## 静态安全检查

- 日志初始化发生在用户同意隐私政策之后。
- 登录日志不记录邮箱、密码、验证码、Cookie、Token、CSRF 或完整响应正文。
- HTTP 日志仅记录路径、状态、内容类型、响应大小和可用于上游排查的请求跟踪标识。
- 用户公开 Handle 所在的 citizen 路径和非分页查询参数会在写入前脱敏；导出日志只保留一份结构化 HTTP 记录。
- 日志格式升级后会在首次打开时删除旧格式文件，避免同一天历史日志继续保留修改前的请求路径。
- 导出使用应用缓存区的 FileProvider 副本，不授予目录级访问；应用不自动上传日志。
- OSS/full 共用诊断实现，未改变私有数据源的分发边界。

## 仍需真机验收

- 完成 RSI 与 SCM 的成功、验证码、二次验证和失败流程后，导出文件并人工确认内容可读且无敏感值。
- 使用出现 `Access denied` 的网络环境确认提示正确、旧库存仍保留；切换网络或关闭 VPN/代理后确认可恢复。
- 将设备日期推进一天或保留跨日文件，重新打开应用后确认旧日志被清除。
- 搜索“鼹鼠（MOLE）”，分别模拟在线成功、在线标识不匹配和在线失败，确认本地详情均可回退。
- 核对任务“合法 / 非法”筛选、筛选标签展开/收起及任务详情中的前置条件展示。

未执行 iOS、桌面端或 Windows 打包验证；本次用户可见实现位于 Android `app` 模块。

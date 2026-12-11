# 图片批次 I01 / I03 / I04

## 已确认差异与复现

- WB 原 `WbCard` 仅在成功获得位图后才创建图片区域；网络或解码失败被忽略，没有占位与重试。原 iOS/Desktop 缩略图路径先完整接收正文，再直接原尺寸解码。
- 飞船原有主图/去重备用图与本地重试，但使用 `decodeToImageBitmap`，没有解码前源尺寸检查及缩略采样；目录图片也没有后台生命周期直接取消。
- 2026-11-30 对当前打包 WB 缩略图做匿名实际请求：urllib 返回 URLError；curl 在保留 TLS 验证、固定 RSI Referer、25秒上限下 exit35（Connection reset by peer），HTTP000、0字节、0跳转。该结果只说明本机到来源的连接失败，不能认定 URL、图片格式或 CDN 有问题。

## 实现

- 新增 `CatalogImageLoader`，匿名媒体下载沿用现有允许 HTTPS hosts 与独立会话。每次最多8MiB，下载20秒完整时限，不跟随重定向；不借用账号 Cookie。
- WB 使用同一个受限媒体适配，保留原固定 RSI Referer 与原 RSI 主域限制。资讯与账号传输未被替换。
- 目录图复用已存在的平台有界 PNG/JPEG/GIF/WebP 解码：预检查编码大小/源尺寸、缩略采样，检查实际输出尺寸，无原尺寸失败回退。WB/头像默认最大边384；飞船最大边1024。
- 主图与去重备用图按原始字符串顺序处理，不修改路径或签名参数；下载或解码失败均可转备用，导航取消直接透传。
- 全部目录图共用两条下载/解码管线；同步解码未返回时仍保留并发名额。
- `CatalogImage` 由调用者固定尺寸，区分缺图、加载、失败和成功；局部重试不刷新业务数据。离页或后台生命周期直接取消当前工作并释放展示位图，过期下载/解码不得发布。
- WB固定108×100dp缩略区域；飞船详情保持180dp高度。`CatalogImage(urls, description, modifier, maxEdge=384)`供个人中心与机库复用；验证码字节仍属于账户流程，不通过匿名URL重新获取。

## 验证状态

- RED：主代理统一运行新增 `CatalogImageLoaderTest`，在缺少实现时按预期编译失败。证据 `/Volumes/SCMobiGlasBuild/evidence/parity-images-red-20261130.log`。
- 新增8项领域/平台集成测试：坏主图转备用与签名保持、空图与局部重试、空/超限字节预解码拒绝、输出边界、取消透传、旧结果不发布、实际大PNG缩略采样、取消中同步解码保留并发名额。
- GREEN、iOS Native与实际Simulator交互由主代理统一执行并记录；本文件不提前声称通过。
- I02资讯图片生产来源、iOS真机、实际上游WB图成功仍未验证。无证据时未改资讯解码策略或放宽来源。

## 需要稳定需求同步的行为

WB图片的固定占位/局部重试、目录图解码与生命周期上限属于用户可见行为改善。主代理在实际验证后维护稳定产品需求；保持原OSS/full、账号、资讯与WB数据刷新规则。

## 真实 100i UIKit 图片失败与选源修复

真实运行：`parity-ui-business-reviewed.log`，`testParityRealShipImageWithIsolatedAccountStorage` 在55.957秒失败；行4787–4788的实际AX状态为“100i 飞船图片，图片加载失败”和“100i 飞船图片，重试图片”。不是成功图片的AX标签匹配问题。

只读导出对应 `ParityBusinessReviewed-20261130-124727-84601.xcresult` 的app stderr，并按此次测试时间窗读取仅含验收事件的trace，确认两次匿名图片请求均在TLS握手阶段收到 ECONNRESET，`errSSLClosedNoNotify` / 底层 -9816，最终 `NSURLErrorDomain -1200`，响应0字节，尚未进入解码：

- 实际主图：`https://media.robertsspaceindustries.com/cjnxt0sdt9m1z/store_slideshow_large.png`。
- 实际备用：`https://media.robertsspaceindustries.com/ikj3i9042ppst/store_slideshow_large.jpg`。

打包资产的同一100i记录还提供独立 `url_photo`：`https://assets.uexcorp.space/img/vehicles/1/images/fc9508537140e21f7959e16f152c915cc8d32dc2.jpg`。但 `ShipCatalogImporter` 先取 `url_photos[0]` 为主图、`url_photos[1]` 为备用，只在缺第2张gallery时使用direct，因此这张已有允许域的独立图片根本未传给加载器。之前将direct图片探测称为“ship-primary”会与App实际选源混淆。

本次主机curl再次实测（HTTPS校验开启、20秒/8MiB上限、不跟重定向）：两张RSI图片均exit35/HTTP000/0字节；UEX direct为HTTP200、22604字节、无重定向、TLS验证结果0，响应头虽为 `application/octet-stream`，实际为960×328 JPEG（`ffd8ffe0`）。此主机探测不能代表Simulator已成功加载UEX，也不能据此调整图片解码器。

脱敏证据：`/Volumes/SCMobiGlasBuild/evidence/parity-100i-image-tls-sanitized-20261130.json`。仅保留公开无签名URL、错误类别/数值、请求阶段和字节量，不复制账号状态、namespace、请求头或原始大日志。

最小实现仅改 `shared` 的 `ShipCatalogImporter.resolveBackupImageUrlFromUex`：保留原gallery主图；若direct非空且与主图原字符串不同，优先用其作备用。direct为空/`null`/与主图相同时保留原第2张gallery备用。来源URL及原有query参数不改写，客户端匿名会话、host allowlist、TLS证书校验、重定向限制、解码和局部重试不改。

TDD：新增 `ShipLocalQueryTest` 3项，覆盖UEX-only及实际merged Erkul路径的独立direct备用/来源参数原样、缺direct或重复direct时仍保gallery备用。主代理实际RED `/Volumes/SCMobiGlasBuild/evidence/parity-ship-source-red-20261130.log`：10 tests / 2 failures，恰为两个新direct可达测试；其余8项通过。随后最小生产修复已落地，GREEN与真实UIKit复验待主代理统一运行；本代理未构建、运行或操作模拟器，也未宣称真实100i已经通过。

集成注意：`PackagedDiskCatalog` 的 ships 索引会保存含图片URL的派生header，原signature仅含资源fingerprint。单改导入器不会使既有安装中的旧索引重建，需要与现mission派生版本同类的ships派生签名升级及旧索引回归；已交主代理协调该文件owner，未通过清除验收缓存绕过升级路径。

## 最终真实来源复验

主代理 `ParityDeliveryRestored / parity-ui-delivery-restored.log` 实际UIKit `testParityRealShipImageWithIsolatedAccountStorage` 通过12.699s。该用例为live网络、仅UUID隔离账户/资讯存储，不注入图片响应；主代理查看导出截图，100i详情真实UEX飞船图已显示。ships旧索引升级使用完整真实打包记录的独立迁移回归通过；最终Shared264/Client347/OSS474及Simulator Shared262/Client283通过，细节见verification.md。

该成功仅关闭此真实100i失败样例；RSI媒体TLS上游问题、WB真实媒体、资讯生产挑战和其他真实图片/设备仍各自待验，不因一张图片或curl成功作全面通过结论。

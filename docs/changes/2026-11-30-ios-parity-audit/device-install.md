# 追加请求：安装到已配对 iPhone

2026-11-30，用户明确要求尝试安装到此前用于Xcode开发的手机。安装授权已明确，无需再次批准常规构建/签名/安装；涉及账号登录与手机信任的实际操作由用户在系统界面完成，不在聊天收集密码。

## 当前实际检查

- CoreDevice与xctrace保留已配对iPhone SE记录，developer mode已启用，但调试tunnel为unavailable，xctrace列于Devices Offline。实时lockState查询返回CoreDeviceError1011，无法定位可操作设备。该状态不是手机是否能上网的判断。
- 本机有现有Apple Development身份，但未找到适用于当前应用和手机的本地开发描述文件。未导出私钥或修改/清理手机。
- 真机自动签名构建实际失败：`iphone-device-build.log`报告“No Accounts”及“No profiles for com.euedrc.scmobiglas”。需要Xcode登录原开发Apple账号取得描述文件。此失败不代表源码不能编译，也不代表已经安装。
- 主代理同时执行独立iphoneos/arm64无签名构建，日志`iphone-device-unsigned-build.log`；已实际BUILD SUCCEEDED，产物为iPhoneOS/arm64、bundle ID正确，未包含开发描述文件，尚不可安装。无签名产物不能直接当作可安装包。
- 已请求用户解锁并优先数据线连接、在出现提示时信任，以及在Xcode Settings→Accounts登录原开发账号；未请求密码、未重置配对、未卸载旧应用或清数据。

## 边界

本次为设备连接、签名及安装工作，不改变产品行为和shared/OSS/full契约，稳定requirements无需变更。仍须实际签名、安装并启动成功后才能记录真机通过；模拟器产物不得用于真机，也不以无签名编译替代真机验收。

## 打开Xcode登录的实际阻碍

用户已解锁手机并保持同Wi-Fi，明确愿意登录原开发账号，并请求代理打开Xcode。主代理经Computer Use分别按实际.app路径、bundle标识、标准Applications入口尝试；系统LaunchServices均不能启动当前Xcode，明确报`kLSIncompatibleApplicationVersionErr`(-10664)。本机macOS27.0，当前唯一发现的Xcode为26.6；CLI可以完成编译，不代表GUI受支持或账号页可以打开。

Apple官方[系统要求矩阵](https://developer.apple.com/xcode/system-requirements/)将Xcode26.6支持系统列为macOS26.2–26.x；当前macOS27需使用兼容的Xcode版本（27系列支持26.6及以上）。未修改Xcode包、系统版本、安全策略或绕过兼容检查；当前需先提供可运行的Xcode以登录并生成描述文件，再恢复无线或USB连接完成安装。

真机无签名编译日志`iphone-device-unsigned-build.log`和`iphone-device-build-result.json`保留；没有把编译成功写为签名/安装/真机启动通过。生产代码未改，未提交或发布。

## 2026-12-01 真机安装

Xcode 27.2（27B52）已正常打开。连接并信任 Mac 后，CoreDevice 报告真实 iPhone SE 已连接，xcdevice 报告设备可用。使用当前工作区及 SCMobiGlas Debug scheme，以该设备为目标完成自动签名构建。已核验 arm64 可执行文件、整个应用的代码签名、开发描述文件中的应用标识与设备。此次描述文件有效至 2026-12-08。

设备安装命令成功。随后从手机查询到 SCMobiGlas 1.1.2（构建 1），标识为 `com.euedrc.scmobiglas`。首次启动被 SpringBoard 拒绝，错误为 FBSOpenApplicationErrorDomain 3（Security）。已请用户在手机上检查开发者 App 的信任状态。此处仅确认安装成功。

构建、安装、已装应用查询及首次启动结果保存在本机 `~/Library/Caches/SCMobiGlasParity/20261201/evidence/`。此轮仅验证部署，产品行为及稳定需求无变更。

## 2026-12-02 真机启动复验

用户在手机上允许开发者 App 后，使用 CoreDevice 启动 iPhone SE 上已安装的 SCMobiGlas 1.1.2（构建 1）。启动成功，随后从真机进程列表查到相同的可执行路径和 PID 16989。启动回执与进程记录位于本机 `~/Library/Caches/SCMobiGlasParity/20261202/evidence/`。本步验证安装与启动，未在真机逐项验收图片及业务页面。

## 2026-12-02 Wi-Fi 部署与测试

设备详情记录为 `paired / localNetwork / connected / tcp`。在该连接上使用 CoreDevice 覆盖安装修复版并启动成功，本机证据为 `~/Library/Caches/SCMobiGlasParity/20261202/evidence/wifi-device.json`、`wifi-install.json`、`wifi-launch.json`。

机上已有三个使用同一免费开发团队签名的应用。Xcode 为 XCUITest 安装单独的 Runner 时收到 iOS 的名额限制。真机改用 app-hosted XCTest：用产品的 Swift 宿主、真机 Kotlin framework 及相同 Compose 资源，在同标识的开发包内运行测试。测试读取当前 UIWindow 的 UIKit 辅助功能元素、激活实际控件并截取设备渲染帧。测试账号与资讯缓存使用 UUID 隔离，验收包仅用于运行期间。独立 XCUITest 的执行设备另行标注为模拟器。

首批无线真机验收涉及每日 WB 缩略图、四个主入口和切换动效。后续遍历价格快照中的四项，取得 Liberator、Galaxy、Marauder、Hyūn 四张图像的成功状态，记录在 `wifi-wb-list-attachments`。完整复验结果见同目录的 iphone-se-review.md。

完成测试后，已通过同一 Wi-Fi 连接覆盖安装当前工作区生成的日常开发包，并启动 SCMobiGlas 1.1.2（构建 1）。最后一次查询中，设备仍为 localNetwork/connected，启动回执和实际运行进程均指向此次安装目录。日常包的内容已检查，不含 HostedChecks.xctest。三份部署回执位于本机证据目录的 `final-wireless-product-*.json`。

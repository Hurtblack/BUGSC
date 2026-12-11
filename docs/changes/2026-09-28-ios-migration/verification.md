# 阶段 0–2 实施与验证记录

起始日期：2026-09-28。2026-11-16 已恢复执行，阶段 2 两条 iOS XCUITest 已通过，开始阶段 3 的 Issue Council 小闭环；最新结果见文末。下方保留历史失败与暂停记录，其他平台验收缺口仍未全部关闭。

## 已实施内容

- 固定公开代码/资源起始 SHA-256：`baseline-public-sha256.json`；功能和分发对照见 `baseline.md`。
- 提供 Xcode project、共享 scheme、SwiftUI 宿主、图标、framework 构建脚本、可选本地签名配置和 XCUITest。显式 AppInfo.plist 包含版本号和 `CADisableMinimumFrameDurationOnPhone`，避免仅用未生效的自定义 INFOPLIST_KEY。
- 新增 `sharedUi`，Android ComposeView 与 iOS/Desktop 共用 BUG 搜索、硬件/类型筛选、排序、列表/详情和收藏控件；沿用共享查询规则及 Android 颜色、12dp 小屏边距。
- 收藏保存由共享会话模型调用平台存储；Android 复用原 Repository/JSON 数组，不迁移或清空用户投稿。iOS 使用 NSUserDefaults，Desktop 使用用户 Preferences。
- Android 原页面保留投稿、分享码、Issue Council 和整页回退入口。共享页支持保存筛选/滚动状态、详情返回、选择结果时收起键盘；Android 接入系统返回键，详情有左边缘返回手势。
- 定义设置、收藏、凭据、资源、索引、外链、剪贴板、分享、诊断平台契约；已接普通设置/收藏及 iOS Keychain，补充 Android/iOS 外链、剪贴板和分享适配器。目录索引与完整诊断流程仍在后续阶段，不把接口存在当作功能完成。
- Keychain 使用更新而非先删后写，检查读取/写入/删除结果，区分不存在与失败；UI 显示会话存储失败。公开跨平台客户端不展示可用的 SCM 私有登录入口。

## 实际环境及过程中结果

| 项目 | 实际结果 |
|---|---|
| Xcode 版本 | `xcodebuild -version`：Xcode 26.6，17F113 |
| Simulator runtime | iOS 26.5 已安装；iPhone 17 Pro UUID `EC6F8D78-A92F-4DBF-84CE-819533F59200` 已 boot，并取得 SpringBoard 截图。此项仅证明模拟器启动，不证明应用运行 |
| 工程文件 | XcodeGen 已生成 project/scheme；`plutil -lint` 工程文件通过（不能替代 Xcode 编译） |
| 原工具链首次 framework 构建 | 失败：Kotlin/Native 重复解压时内置盘 `No space left on device` |
| 1.8.2 插件首次解析 | 失败：Gradle 下载插件时内置盘无空间；不能算源码编译失败或通过 |
| 外部原 APFS 镜像缓存尝试 | 初始化过慢，人工终止；10 次 4KB fsync 约 5.056s |
| FP80 exFAT 直写尝试 | 失败：AppleDouble `._Program.class` 被 Gradle ASM 当作 class，抛出 IllegalArgumentException |
| 独立 APFS sparsebundle | 已在用户授权 FP80 空间创建 12GB 按需分配镜像；10 次相同 fsync 约 0.001s。最终构建使用 `/Volumes/SCMobiGlasBuild` |
| Native 编译临时目录 | 原内置盘 native cache 和 Java 临时解压分别触发 ENOSPC；将本轮编译器及其缓存迁至独立卷，并在隔离 Gradle 用户目录设置 `org.gradle.jvmargs` 的 `java.io.tmpdir` 后，Simulator framework 链接通过。未删除用户全局缓存内容 |
| Android 运行/截图 | 未完成。模拟器曾启动，用户关闭并要求不再运行；后续未再次启动 |
| 真机签名安装、Windows 包 | 未执行；模拟器本地 ad-hoc 签名安装已执行 |

## 最终验证

| 验证 | 结果 |
|---|---|
| `:shared:desktopTest` | 通过，34 tests / 0 failures / 0 errors / 0 skipped（本轮生成 XML） |
| `:sharedUi:compileDebugKotlinAndroid` | 通过；不等同于 Android 应用运行验收 |
| `:app:assembleOssDebug` | 通过，生成本轮 OSS debug APK；未在 Android 设备运行 |
| `:app:testOssDebugUnitTest` | 通过，456 tests / 0 failures / 0 errors / 0 skipped |
| `:composeApp:desktopTest` | 通过，1 test / 0 failures / 0 errors / 0 skipped；同时完成 Desktop UI 编译，未做 Windows 打包或运行 |
| `:composeApp:compileKotlinIosSimulatorArm64` | 通过 |
| `:composeApp:linkDebugFrameworkIosSimulatorArm64` | 通过，1m 30s；生成 arm64 Simulator 静态 framework |
| `:composeApp:linkDebugFrameworkIosArm64` | 通过，8m 59s；仅为设备架构编译链接，未签名、未在真机安装或运行 |
| Xcode Simulator app build | 通过，`xcodebuild ... build` 返回 `BUILD SUCCEEDED`；宿主与 Compose 资源已产出，尚不代表运行通过 |
| iOS 首次安装/启动 | 在 FP80 专用 iPhone 17 Pro / iOS 26.5 模拟器安装并启动成功，截图显示四栏和工具入口；首次有 Keychain 错误弹窗；后续签名及 CFDictionary 修正已通过启动检查，交互验收见下文 |
| iOS 签名与安全存储初始化 | 本地 ad-hoc 签名安装成功；实际 XCTest 启动无 Keychain 错误弹窗 |
| BUG 收藏重启用例 | 通过，`BugPilotTextView.xcresult` 中 `testSearchDetailsAndFavoriteSurviveRestart` 用时 40.075s；覆盖搜索、详情、键盘收起、收藏、终止/重启后读取 |
| BUG 空搜索/硬件筛选/返回恢复用例 | 失败：最终断言误读 TextView.value；控件树证明 NVIDIA 位于 label，且过滤结果为 2 条。已修正测试，但未完成重跑，不能标通过 |
| 最后一轮 `BugPilotAcceptance.xcresult` | FP80 从系统中消失，Xcode 退出码 138；用户随后要求停止。该轮未完成，不能标通过 |

验证证据根目录：`/Volumes/SCMobiGlasBuild/evidence`。Android/JVM 为 `ios-migration-verification-fixed.log` 与各模块测试 XML；最终两个 iOS 架构成功日志为 `ios-native-cfdictionary.log`（2m 44s）；宿主首次成功构建为 `ios-migration-xcode-build.log`。未在本节明确记录通过的项目均不得当作通过。

## 遗留与下一阶段入口

- Android 主要页面各状态的运行基线、共享页真实交互及旧数据升级回归仍缺设备验收；用户本次明确限制不再启动 Android 模拟器。
- 链接器报告 Skiko 的 ICU 数据对象按 iOS Simulator 17.2 构建，高于宿主 15.0；旧版系统兼容性未验证，不得据此承诺支持 iOS 15。
- iOS 最低 15.0 是本轮工程配置，最终机型/iPad 验收、签名团队与分发支持承诺留发布阶段确认。
- 阶段 3 从 BUG 投稿、分享码导入导出、Issue Council 操作收尾开始，再依次补齐 WB、计时、蓝图、任务和矿物的完整功能深度；当前样板不能称为完整 iOS 迁移。
- iOS 目录索引、完整诊断导出/设置页、账户与私有 full 注入、后台提醒和系统级状态恢复按后续阶段推进，不以占位导航或接口计为已验收。

## 要求审计与审查

已更新 `docs/requirements/product-behavior.md` 的共享 BUG 行为与收藏持久化契约，并新增 ADR 0005 记录独立 UI 模块、平台适配和 Android 渐进接入。未改变 Android Room 架构、原收藏键、投稿或分享码格式，也未修改 `.private`。没有提交、发布、真实账户登录、交易或发消息。

按 `docs/agents/pre-merge-review.md` 检查范围、分发、平台边界、失败提示和数据保留；构建与设备门槛未完成前不标记 merge-ready。

工作区保留校验：将当前文件与开工时 SHA-256 清单逐项比较，原有文件只出现本轮明确修改的路径（最初 15 个，运行截图复核后增加 iOS ContentView.swift）；其余既有文件（包括原 Android 改动与数据资源）哈希保持不变。未触碰原暂存区。旧构建产物已逐文件核对 SHA-256 后迁至专用构建卷，原路径以本机符号链接保留。

## 模拟器实测发现与环境调整

- 首次 unsigned 模拟器启动截图：`/Volumes/SCMobiGlasBuild/evidence/ios-home.png`。`securityd` 确认 `-34018`，缺少 application-identifier/keychain-access-groups entitlement。App 正确显示了读取失败提示；配置与 CFDictionary 修正后的无错误启动已由实际 XCTest 断言验证。
- 手动给可执行文件签 restricted entitlements 被宿主 AMFI 拒绝，不能代替 Xcode 的模拟器 entitlement 打包/链接流程。已补充仅 simulator 生效的 entitlements 文件，重新运行 Xcode 本地签名构建。无需开发者账号，真机签名不混用此配置。
- 运行截图发现安全区出现白边，SwiftUI 宿主已改为深色背景/配色，实际 BUG 页面截图确认白边已消除。
- 专用设备集：`/Volumes/SCMobiGlasBuild/Simulators`；设备 `C6A5F87B-90A2-466E-8A8D-7840ED73B755`。由 `simctl --set` 新建；原设备与数据未移动。Xcode 已通过 `-DVTSimulatorSetLocation` 在本机专用设备实际执行 XCTest。
- 内置盘再次出现 ENOSPC 后，将原 Kotlin 2.2.20 编译器缓存的 25,260 个文件复制并逐项校验至 `/Volumes/SCMobiGlasBuild/preserved-native-2.2.20`，原 `~/.konan` 路径保留符号链接，恢复约 1GB 可用空间。没有删除既有编译器内容；使用其原路径时也需挂载 FP80。

- 首轮实际 XCUITest：2 个用例均失败，一个为 Xcode/LLDB 冷启动超时，另一个被安全存储弹窗阻挡，未找到搜索框；不能算 BUG 验收通过。日志 `ios-migration-uitest-final.log` 已保留。测试 Scheme 改为不附加调试器；Run 仍保留调试器。
- 运行日志进一步确认 `-50: add_return: value 1 is not CFBoolean`。仅把 `kCFBooleanTrue` 经 Objective-C/Kotlin 桥接再放入 Map 仍会退化成 NSNumber。现改为在 CFDictionaryCreateMutableCopy 之后，用 CFDictionarySetValue 直接插入 CF 布尔常量。两个架构已重新构建通过（2m 44s，`ios-native-cfdictionary.log`），后续交互结果见最终验证表。
- 又将 454 个公开 Kotlin Maven 依赖缓存文件校验迁至 `preserved-kotlin-maven-cache`，原 Gradle 缓存路径保留符号链接，恢复系统盘至约 1.3GB。既有缓存内容完整保留；使用这些 Kotlin/Android 缓存也需挂载 FP80。

- `BugPilotNativeQuery.xcresult` 实际执行 2 个测试，启动安全存储检查通过，均在搜索框定位失败。导出的控件树和截图确认 BUG 页面正常显示，搜索框为 TextView，而测试错误查找 TextField。已修正为实际控件类型；后续结果见最终验证表，不将此失败轮次标为通过。

- `BugPilotTextView.xcresult` 实际执行 2 个测试：收藏重启用例通过；搜索/筛选用例在最后读取恢复文字时失败。控件树显示搜索 TextView 的 `label` 为 NVIDIA、结果为 2 条，状态已恢复；测试误读空 `value`，现改读 `label`；重跑因 FP80 离线中断。该轮保留为 1 passed / 1 failed，不记整套通过。重启收藏截图位于 `evidence/textview-results/17044BAB-5A23-4854-A569-9E833EC88318.png`，已目视检查完整步骤、注意事项及取消收藏状态。

## 本机复现本轮 XCUITest

以下使用专用设备集，不启动 Android；其他机器使用 README 中的普通设备命令。结果目录必须使用未存在的新名称。

```sh
GRADLE_USER_HOME=/Volumes/SCMobiGlasBuild/gradle-home \
GRADLE_RO_DEP_CACHE=/Users/hurtblack/.gradle/caches \
TMPDIR=/Volumes/SCMobiGlasBuild/tmp \
/Applications/Xcode.app/Contents/Developer/usr/bin/xcodebuild \
  -DVTSimulatorSetLocation=/Volumes/SCMobiGlasBuild/Simulators \
  -project iosApp/SCMobiGlas.xcodeproj -scheme SCMobiGlas \
  -configuration Debug -sdk iphonesimulator \
  -destination "platform=iOS Simulator,id=C6A5F87B-90A2-466E-8A8D-7840ED73B755" \
  -derivedDataPath /Volumes/SCMobiGlasBuild/Xcode \
  -resultBundlePath "/Volumes/SCMobiGlasBuild/BugPilotAcceptance-$(date +%Y%m%d-%H%M%S)-$$.xcresult" \
  -jobs 2 -parallel-testing-enabled NO -collect-test-diagnostics never \
  CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- ARCHS=arm64 \
  KOTLIN_NATIVE_HOME=/Volumes/SCMobiGlasBuild/kotlin-native-2.2.20 \
  SCMOBIGLAS_PROJECT_CACHE=/Volumes/SCMobiGlasBuild/project-cache test
```

`-collect-test-diagnostics never` 仅关闭失败后耗时的整机诊断采集，XCTest 断言、结果 bundle 和显式截图/控件树附件仍保留。

## 暂停点与恢复顺序

最后观察：`/Volumes` 仅有 Macintosh HD，`diskutil list external physical` 没有外置物理盘；本轮 Xcode 进程退出码 138。没有清理或删除 FP80 上的证据；磁盘再次连接前，无法再次核对其文件状态。用户明确选择“本次先停在当前结果”，随后未再次启动构建或模拟器。

1. 重新连接 FP80，挂载原 Xcode 卷和 `Build.sparsebundle`（见 iosApp/README.md），确认原路径及构建缓存符号链接可访问。已有模拟器设备和数据保留，不启动 Android 模拟器。
2. 用新的结果包名称重跑 XCUITest。最新测试源码已将搜索框改为 TextView、恢复文本断言改为 label，追加查询/工具 Tab 切换恢复检查，并修正失败附件条件；其中 label/Tab/附件条件修改尚未重新编译执行。不要把先前收藏用例通过扩大为最新整套通过。
3. 导出新的结果和截图，确认搜索、GPU 筛选、详情/键盘、返回与 Tab 状态、收藏重启全部通过，再补阶段 2 验收记录。
4. Android 实机交互、已有用户数据升级、full 构建、iPad/大字体/VoiceOver、旧 iOS 与真机仍缺验证；本轮不标记 merge-ready。之后阶段 3 从 BUG 投稿、分享码与 Issue Council 收尾进入。

最终需求审计：已更新稳定 BUG 行为契约及 ADR 0005；OSS/full 边界、Android 旧数据格式与既有 Room 方案保持。按 pre-merge-review 检查共享/平台隔离、失败提示和旧入口保留；剩余验收项如上。最后成功的 `git diff --check` 在测试定位修改前；之后仅修改测试与交付文档，FP80 离线导致原 Xcode 内 Git 不可用，未伪称重新运行该检查。没有提交或修改暂存区。


## 2026-11-15 恢复前复核

用户要求先重新审查，有问题先处理，无问题再进入下一步，并建议新对话承接；简单核对由 GPT-6.1 Sol 子 agent 执行。

- 本次只读检查确认 FP80 未挂载；Xcode、app/shared/sharedUi/composeApp 构建目录仍指向当前不可访问的外盘路径，未启动构建或任何模拟器。
- 子 agent 核对验证记录、README 与 XCTest 源码，确认历史 1 passed / 1 failed 与最新未重跑状态一致。修正复现命令的结果包名称，自动加入时间和进程号，避免重复使用旧包路径。
- 主代理静态抽查共享 BUG 会话、UI 和 Android 接入；本次未确认新的业务缺陷，但不构成完整差异审查或运行验收通过。外盘证据和 Git 工具当前不可访问，不能宣称最新代码已全面复审通过。
- 下一步先恢复构建环境、完成完整差异审查和未完成的 XCUITest；失败先修复并复测，通过后再进入阶段 3 的 BUG 投稿、分享码及 Issue Council。Android 模拟器仍不启动，其他未验证平台维持原标记。
- 本次仅更新验证文档，未改变产品对外行为，无需新增稳定需求或 ADR；未修改业务源码或暂存区。

## 2026-11-15 新对话静态复审

- 主代理检查共享 BUG 会话与查询、共享列表/详情/返回状态、Android Fragment 和旧导航入口、收藏 JSON 兼容、iOS 设置与 Keychain、公开 SCM 禁用入口，以及共享 UI 的模块依赖。Sol 子代理只读核对 iOS 工程、构建脚本和 XCUITest。已检查范围内未确认新的产品逻辑缺陷；这不构成完整迁移或运行验收通过。
- 发现并修正验收覆盖缺口：硬件用例原先在导航前恢复 GPU 默认“不限”，无法检出非默认筛选丢失。现在保留 NVIDIA GPU，并在详情返回、返回工具重入及切换 Tab 重入后分别断言 `GPU: NVIDIA`。本次测试修改未编译、未执行。
- 实际静态检查：`git diff --check`、`sh -n iosApp/scripts/build-framework.sh` 通过；`plutil -lint` 对 Xcode project、AppInfo.plist 和 Simulator.entitlements 均返回 OK。Git 差异检查不包含未跟踪文件，不能将其当作全部新增源码的编译检查。
- `/Volumes` 仍只有 Macintosh HD 和 Recovery；Xcode 和四个模块 build 符号链接仍不可访问。没有启动 Gradle、Xcode 或任何模拟器，没有替换、删除或重建缓存链接。需要用户重新连接 FP80 后，按上述命令重跑最新 XCUITest、导出结果与截图；当前仍保留历史 1 passed / 1 failed，不进入阶段 3。
- 本轮仅修改验收测试与本记录，产品对外行为保持不变，无需修改稳定需求或 ADR。未读取 `.private`、未提交、未修改暂存区；Android 真机/旧数据升级、full、iPad/VoiceOver/旧 iOS 及 iOS 真机缺口仍保留。

## 2026-11-15 FP80 重连后的运行尝试

- FP80 已重新挂载，原 `Build.sparsebundle` 成功恢复为 `/Volumes/SCMobiGlasBuild`，Xcode 卷也已恢复；`xcodebuild -version` 返回 Xcode 26.6 / 17F113。构建卷约剩 4.1 GiB，系统盘约剩 250 GiB。原设备、构建缓存和符号链接均保留。
- 按上文命令实际重跑 XCUITest，结果包路径为 `/Volumes/SCMobiGlasBuild/BugPilotAcceptance-20261115-190859-93838.xcresult`，日志为 `evidence/ios-reconnected-uitest-20261115.log`。Xcode 退出码 70：目标设备不可用，**未执行测试**，不能计为断言失败或通过。
- `simctl --set ... list devices` 确认原设备 C6A5F87B-90A2-466E-8A8D-7840ED73B755 仍在且为 Shutdown，但标记 `runtime profile not found`；`simctl list runtimes` 和 `simctl runtime list` 均为空。当前缺少 iOS 26.5 runtime，与历史安装状态不同。
- 已尝试 `xcodebuild -downloadPlatform iOS -buildVersion 26.5 -architectureVariant arm64` 恢复对应 23F73 runtime。首次因 Apple 目录 TLS/网络错误失败；重试取得目录后，资源下载以 MobileAsset Code 40 / bad request 失败。下载日志为 `evidence/ios-runtime-download-20261115.log`。具体 Apple CDN 资源的独立 HTTPS 请求也以 curl 35 失败。没有禁用 TLS 校验或更改系统代理。
- 后续需恢复 Apple runtime 下载连通性，或从 Xcode Settings > Components 安装 iOS 26.5；确认原设备 runtime 恢复后再用新结果包重跑两条用例并导出截图。未启动 Android 模拟器，未推进阶段 3，历史 1 passed / 1 failed 仍不是最新源码验收结论。本轮仅更新验证记录，产品行为无变化。

### 2026-11-15 19:37 再次下载

按用户要求再次执行相同的 iOS 26.5 arm64 runtime 下载命令，退出码 70：获取 Apple runtime 目录失败，底层 MobileAsset 网络错误 Code 47。日志保存于 `/Volumes/SCMobiGlasBuild/evidence/ios-runtime-retry-20261115-193706.log`。通过现有代理独立访问 `https://gdmf.apple.com/v2/assets`，CONNECT 成功后 TLS 握手失败（curl 35），下载连通性尚未恢复。

再次检查 runtime 列表仍为空；原专用设备仍为 Shutdown / runtime profile not found。未在已知不可用的设备上重复启动 XCUITest，未启动 Android 模拟器，未进入阶段 3。需要先恢复 Apple 下载连接或安装对应 runtime 后继续。仅追加实证记录，对外行为无变化。

## 2026-11-16 恢复成功与阶段 3 首个小闭环

### 环境恢复的实际结果

- 2026-11-15 检查发现 Clash 全局模式绕过 Apple 直连规则；临时切换规则模式后目录 TLS 恢复、资源 HTTP 200，`xcodebuild -downloadPlatform iOS -buildVersion 26.5 -architectureVariant arm64` 成功安装 23F73（退出码 0）。日志 `evidence/ios-runtime-rule-20261115-200839.log`。
- Xcode SDK 默认匹配 23F81a，而已安装 runtime 为 23F73；执行 `simctl runtime match set iphoneos26.5 23F73 --sdkBuild 23F81a` 后，`-showdestinations` 正确列出原专用 iPhone。初始化组件 `-runFirstLaunch` 也成功，`-checkForNewerComponents` 无新更新。匹配设置可用 `simctl runtime match set iphoneos26.5 --default --sdkBuild 23F81a` 恢复默认。
- Maven TLS 曾阻塞构建。保留缓存中的 454 个缺失文件（869208626 bytes）已复制至独立 Gradle 缓存并逐文件 SHA-256 校验；没有替换原缓存或链接，但仅恢复文件仍不足以完成离线元数据解析。2026-11-16 当前代理已恢复可用，Maven HTTP 200；构建使用 `GRADLE_OPTS='-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7897 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7897'` 成功。期间临时 Maven 直连规则无效；恢复日观察已回到全局模式，未再更改用户当前代理配置。
- 原专用设备和数据保留，未启动 Android 模拟器。之前环境失败和构建失败的结果包保留，不计为用例通过。

### 阶段 2 最新验收

- `BugPilotResume-20261116-102742-12654.xcresult`：Xcode 退出码 0，**2 tests / 0 failures**，74.125 秒；空搜索/硬件/导航恢复 29.391 秒，收藏/重启 44.734 秒。
- 日志 `evidence/ios-resume-uitest-20261116.log`；附件导出到 `evidence/ios-resume-20261116-attachments`。已目视核对 NVIDIA 搜索与 GPU 筛选、2 条结果，以及重启后的仅收藏/取消收藏状态、完整解决步骤和注意事项。
- 此结果替代此前最新源码未执行状态；历史 1 passed / 1 failed 保持为历史。Android 设备/升级、full、iPad/VoiceOver/旧 iOS/iOS 真机仍未验收，不能据此称完整迁移或 merge-ready。

### 阶段 3 Issue Council

先接入 iOS/Desktop BUG 详情的模板复制与官方网页打开，Android 旧入口保留；模板原样迁到 shared（搬迁 SHA-256 一致），既有 formatter 测试转为 commonTest。点击不自动发布、不注入 App 登录态，失败有重试提示；用户需在官网核对复现步骤并完成最终提交。本地投稿和分享码仍待后续批次。

共享 35、Desktop 1、Android OSS 455 项测试全部通过（0 failures/errors/skipped），日志 `evidence/ios-ic-regression-20261116.log`。Android 少一项、shared 多一项来自 formatter 测试搬迁。

- 首轮 IC 测试：2 passed / 1 failed（`BugPilotIC-20261116-103310-13682.xcresult`）。复制成功，但旧同步 `UIApplication.openURL` 返回失败，页面如实显示“无法打开 Issue Council，请重试”，Safari 前台断言失败。
- 修复 IC 平台适配，使用现代 `openURL(options:completionHandler:)`，共享 UI 等待真实完成结果、处理中禁用重复点击、保留取消传播和异常提示。Desktop 测试与 Android sharedUi 编译再次通过（`evidence/ios-ic-async-regression-20261116.log`）。其他既有页面仍使用旧同步外链 API，其当前系统兼容问题留后续外链迁移处理，不扩大本次通过范围。
- 次轮 IC 用例通过，搜索用例失败；失败控件树显示删除键串丢失后输入为 `zNVIDIA`。测试改为分离清空和输入，断言空文本后再输入关键词，不放宽筛选结果断言。
- 最终 `BugPilotICFinal-20261116-103902-18706.xcresult`：**3 tests / 0 failures**，88.445 秒，Xcode 退出码 0。搜索/硬件/导航恢复 27.922 秒；IC 复制提示、Safari 前台、返回未提交提示 17.971 秒；收藏重启 42.553 秒。日志 `evidence/ios-ic-final-uitest-20261116.log`。
- 五张附件导出到 `evidence/ios-ic-final-20261116-attachments`；已目视核对从 Safari 返回后的 IC 控件和说明。此用例未逐字读取剪贴板、未断言 Safari 地址栏或官网内容加载，不代表网页登录/真实提交验证。固定官方 URL 与完整模板搬迁一致性有源码证据及共享 formatter 测试支持。
- Sol 子代理完成搬迁及只读复审，最终未发现该小闭环的明确阻塞缺陷。稳定需求已更新复制、外链、人工提交和失败提示契约；沿用 ADR 0005 平台适配，无需新 ADR。未读取 `.private`、未提交、未修改暂存区、未登录或发布报告，未启动 Android 模拟器。`git diff --check` 通过；未跟踪文件另做格式检查。阶段 3 本地投稿、分享码和其余业务迁移尚未完成。

## 2026-11-16 BUG 本地投稿与分享码闭环

### 实施与复审范围

- shared 新增兼容 Android 旧字段子集的投稿 JSON 与分享 codec、表单校验、导入预览/冲突/覆盖/取消语义。分享继续使用 `BUG|` + 标准 Base64 + UTF-8 JSON；新增与覆盖结果根据写入前是否存在判断，修复旧新增返回 false 的缺陷。
- 新投稿/分享校验必填、类型、容量及大小；历史存储读取保留旧数据，不套用新投稿校验。旧标签正则经核实已正确拆分空白，没有按先前猜测错误修改。
- 保存完成后发布计算好的新状态，避免成功落盘后的再次读取失败误报保存失败。ID 生成处理同毫秒碰撞，内置条目保持独立；过期预览拒绝覆盖。收藏与投稿分别保存。
- sharedUi 实现本地表单、显式粘贴导入、预览与覆盖确认、详情分享码展示/复制。增加收起键盘入口与横向可滚动硬件选项；失败保留表单。Android 共享页同时接入，旧页面也调用同一共享语义，并捕获新增的导出/持久化失败。
- Android 保留 bug_storage 的 bug_user_submissions / bug_favorites；采用报告结果的写入并在失败时恢复旧值。iOS 普通设置同步保存并在失败时恢复，账户 Keychain 不受影响。偏好存储的恢复仍受底层存储故障限制，不宣称故障磁盘上的绝对持久性。Desktop 投稿采用本机用户目录下的原子文件替换，避免 Preferences 单值长度限制，并保留旧偏好键读取回退。
- 存储与分享仍只包含 Android 旧字段子集，createdAt/author 等完整模型附加字段未改成新持久化格式。重启测试按此兼容契约检查，不要求旧格式未保存的字段重启后存在。
- 按 maintain-project-requirements 与 pre-merge-project-review 技能完成需求和边界复审；Sol 子代理实现领域/Android 并辅助只读 UI 审查。规则查询脚本报告 docs/agents/rules 目录缺失；没有把错误当成无规则，也没有新建规则体系，继续遵循根 AGENTS 与 docs/agents 文档。

### 发现的问题及失败证据

- 第一轮 shared 单测 40 项中 1 项失败：测试错误要求旧字段子集外的 createdAt 重启保留；修正断言，同时保留写入失败前后状态与存储完全一致的检查。日志 `evidence/ios-bug-local-regression-20261116.log`。
- 第二轮 shared/Desktop 通过，Android 因跨模块 nullable 属性不能 smart cast 编译失败；修正后又补齐旧详情导出/收藏的失败捕获。日志 `evidence/ios-bug-local-regression-fixed-20261116.log`。
- 首轮 iOS `BugLocal-20261116-105705-24608.xcresult` 为 2 passed / 2 failed：搜索与 IC 通过；投稿测试因键盘添加原生 TextView 导致索引漂移，将步骤打入摘要，应用正确阻止空步骤保存；收藏测试的大幅滑动越过目标步骤标题。控件树、截图和失败结果均保留，附件 `evidence/ios-bug-local-first-all-attachments`。
- 第二轮只跑新流程，`BugLocalFields-20261116-105939-24959.xcresult` 仍失败：键盘遮挡下大幅滑动越过字段。改为标签定位、每个字段输入后核对文本并使用收起键盘入口、内容区域小幅滚动；未放宽数据和覆盖断言。

### JVM/Android 最终回归

`evidence/ios-bug-local-actions-regression-20261116.log`（最终源码；此前迭代日志保留）：`:shared:desktopTest`、`:composeApp:desktopTest`、`:app:testOssDebugUnitTest`、`:app:assembleOssDebug` 通过，Gradle exit 0。测试 XML 汇总：shared 44 / Desktop 1 / Android OSS 456，全部 0 failures/errors/skipped。Android 新测试使用真实 org.json 与 Java 标准 Base64 验证旧格式→共享→旧格式的中文、引号、换行与反斜杠内容，另覆盖旧数组存储。共享回归覆盖默认值、非法字段/类型/版本/大小/负容量、新增/覆盖/内置冲突/同毫秒 ID、预览取消、过期预览、写失败和重启。Android 未启动模拟器，APK 构建不代替设备或旧数据升级验证。

后续定向验收排查：`BugLocalKeyboard-20261116-110105-25148.xcresult` 已完成投稿、导出、复制、取消覆盖、替换摘要和独立旧码新增，但重启后的搜索键盘遮挡列表，标题定位失败；通过专用模拟器的应用普通偏好文件确认两条测试记录保留，并用 simctl pbpaste 实读分享码，UTF-8 解码后的中文摘要、引号及两条步骤与输入一致。未读取账户存储。

`BugLocalVisible-20261116-110501-25639.xcresult`、`BugLocalTap-20261116-110703-25912.xcresult` 和 `BugLocalCallback` 定向测试进一步发现，滚动后的旧位置收藏按钮点击没有进入共享保存回调；坐标中心点击和延长按压仍失败，不能将此问题标成存储测试通过。复审未发现会话闭包或持久化路径错误；共享测试另明确断言覆盖后收藏及重启收藏保留。UI 将收藏与导出归到详情顶部的操作行，便于立即操作，继续使用真实点击后的状态与重启断言验证。后续结果以最终段落为准。

### iOS 闭环通过与整套回归

- `BugLocalActions-20261116-111157-27321.xcresult`：新增闭环 1 test / 0 failures，98.732 秒，Xcode exit 0。真实覆盖：必填失败保留表单、中文/引号/多行投稿、收藏、导出 envelope 逐字段解码、显式复制、覆盖预览取消且旧摘要不变、确认覆盖且摘要更新、错误码不产生确认按钮、独立编码的旧格式码新增、终止/重启后两条记录及已覆盖内容/收藏保留。
- 五张截图导出到 `evidence/ios-bug-local-actions-attachments`；已目视核对顶部收藏/导出操作、收藏成功状态及重启后完整步骤。
- `BugLocalFinal-20261116-111427-27647.xcresult`：3 passed / 1 failed。搜索 30.480 秒、新闭环 92.270 秒、原收藏重启 26.529 秒通过；IC 用例假定目标内置条目始终在首屏，但新投稿置顶后已不在首屏。测试改为先搜索定位目标，不删除已有投稿或放宽 IC 行为断言。最新整套结果见下。

- `BugLocalAcceptance-20261116-111757-27966.xcresult`：3 passed / 1 failed。搜索 27.670 秒、IC 18.878 秒、新闭环 89.698 秒通过；旧收藏用例在重启后只查看首屏，新投稿的收藏已将目标内置条目排到下方。控件树显示“仅收藏”已选中且有 4 条记录。测试补充在“仅收藏”条件下搜索 NVIDIA，仍严格断言目标存在与“取消收藏”状态；不清理其他收藏数据。

### 本批需求审计与验证边界

稳定需求已更新 `docs/requirements/product-behavior.md`：本地保存、不上传、输入和大小校验、旧字段与分享格式兼容、预览/取消/显式覆盖、内置冲突、新增与更新时间、独立持久化和失败反馈。沿用 ADR 0005 的共享 UI/平台适配决策，无需新 ADR。

对实际改动按 `docs/agents/pre-merge-review.md` 复审：未引入私有服务、凭据或新在线提交；领域规则保持在 shared，平台存储留在适配器；Android 旧键和数组字段保持。已修复复审发现的新增误判、旧页异常未捕获、容量校验和窄屏硬件选项可达性，并核对保存成功后不依赖再次读取。`git diff --check` 与 15 个本批源码/测试文件的独立尾随空白检查通过。暂存区仍仅有开工前那两项 mapper 删除，未提交或修改暂存区。

未启动 Android 模拟器，未读取 `.private`，未清理或重建缓存链接，未登录真实账户、发布 IC 或发送分享内容。Android 设备交互/旧数据升级、full 构建、iPad/VoiceOver/旧 iOS/iOS 真机、Desktop GUI 与 Windows 打包仍未验收；平台真实磁盘故障注入未运行，失败保持由共享假存储回归与适配器源码审查支持。本批不标记完整迁移或 merge-ready，也未开始 WB/计时及其他阶段 3 模块。

### 最终验收结果（2026-11-16 11:24）

`/Volumes/SCMobiGlasBuild/BugLocalVerified-20261116-112134-28294.xcresult`：**4 tests / 0 failures / 0 skipped，Xcode exit 0**。xcresulttool summary 确认 iPhone 17 Pro / iOS 26.5 (23F73) / arm64 / 专用设备集，结果 Passed。

| 用例 | 实际结果 |
|---|---|
| 空搜索、非默认 GPU、详情/工具/Tab 返回恢复 | passed，28.608 秒 |
| IC 模板复制提示、Safari 前台、返回未提交提示 | passed，18.799 秒 |
| 本地投稿、分享导出、取消/覆盖/新增导入、重启内容与收藏保留 | passed，90.492 秒 |
| 原收藏流程与重启后“仅收藏”查询 | passed，29.406 秒 |

日志：`evidence/ios-bug-local-verified-uitest-20261116.log`。10 张截图导出到 `evidence/ios-bug-local-verified-attachments`，已目视核对最终分享码弹窗、复制成功状态，以及重启后仅收藏筛选和详情顶部“取消收藏”按钮。真实模拟器剪贴板另由 simctl pbpaste 读取，严格 Base64/UTF-8/JSON 解码，核对本轮标题、中文引号摘要、多行步骤及无换行编码；并从本应用普通 BUG 偏好中核对覆盖后的摘要、独立导入条目及收藏，全部断言通过，记录为 `evidence/ios-bug-local-clipboard-verified-20261116.txt`。这不代表 IC 网页内容加载或真实账户提交验收。

最终已检查范围内没有剩余明确阻塞缺陷；上一节平台缺口保持。本批 BUG 本地投稿与分享码闭环完成，后续阶段 3 内容留下一独立批次。

## 2026-11-27 阶段 3–5 执行起点

- 已获准连续实施，执行清单见 phase-3-5-execution.md；当前仍在恢复基线，不把 11 月 16 日的测试替代本轮。
- FP80 / FP80-Xcode 已挂载，按 iosApp/README.md 的原路径恢复 Build.sparsebundle 为 SCMobiGlasBuild。构建卷剩余约 2.2 GiB、物理外盘约 4.3 GiB；未删除缓存或重建链接。Xcode 26.6 / 17F113，原专用 iOS26.5 设备存在。首次工具执行发生外盘冷启动等待，构建日志持续保存。
- 现有公开工作文件 SHA-256 清单：evidence/phase345-start-sha256-20261127.json（714 文件，不含 .private/构建产物）。当前分支 codex/windows-desktop；保留原工作目录和未提交工作。
- 本轮 JVM 基线 `:shared:desktopTest :composeApp:desktopTest :app:testOssDebugUnitTest` 返回 BUILD SUCCESSFUL / exit 0（1m13s），日志 evidence/phase345-jvm-baseline-20261127.log。iOS BUG 四项回归运行中，尚不标通过。
- 阶段5公开注入盘点记录 evidence/phase345-dependency-audit-20261127.txt；Android 有 full source set/反射桥，composeApp 尚无对应 full 注入。用户已确认账号/私有包具备，未请求任何账号秘密。

### 2026-11-27 WB 实施及复审进展

- WB 已实现 shared 价格/别名/快照/版本选择/原子保存状态、独立匿名 RSI 五步协议；Android 保留原缓存路径、同步 API 和首次后台刷新，iOS/Desktop 使用同一打包资产并显式实时刷新。平台请求不复用登录态 Cookie。跨平台页面仍在 composeApp，Android 保留 Fragment，领域规则与协议共用，未宣称这一页的物理 UI 已迁入 sharedUi。
- 新页面有搜索、两位小数价格、来源/生成时间、空/失败/重试、升级与商品详情入口和可选缩略图；不再使用旧手写四船快照或把仓库 JSON 下载当作 RSI 实时结果。Android 缓存写入使用同目录临时文件、fsync 和检查成功的 rename，失败保留原文件。
- 新回归先红：evidence/phase31-wb-red-20261127.log；首轮绿测试发现 JUnit 不接受表达式返回 CancellationException 的测试方法，已将测试返回值改成 Unit。后续源码编译/回归通过见 phase31-wb-green2-20261127.log。
- 独立需求复审发现并修复四项：无快照时网络失败后的重试选错操作；前次 LIVE 后收到旧版本误报完成；Android AtomicFile.finishWrite 不抛 rename 失败；19.90/17.91 的整数折扣浮点误差。新增状态/数值/真实文件失败回归，需求复审重查通过。
- 独立质量复审发现并修复可选 browse 元数据为 JSON null 时误丢已获取价格、UI 测试索引越界；Desktop 显式包含新 transport 所需 java.net.http 模块。复查无剩余代码阻塞；XCTest 的动态标题定位仍需模拟器实证。
- 复审后 JVM/Android 回归 phase31-wb-reviewed-20261127.log 通过，57 shared / 2 Desktop / 458 Android OSS，共517项，0 failures/errors/skipped，OSS assemble通过；可选 browse 修复后的最终回归另存 phase31-wb-final-regression-20261127.log，结果待确认。
- 首次 native 源码编译通过，但 linkDebugFrameworkIosSimulatorArm64 停在外盘 xcodebuild -find ld，不能当作 framework 链接或 iOS 运行通过。早先 BUG 基线构建在 Swift 工具加载阶段等待超过11分钟；两次 iOS 尝试已取消，尚无本轮 UI 结果，不计失败断言或通过。相关日志 phase345-baseline-20261127.log、phase345-existing-binary-20261127.log 和采样记录保留。
- 对 Swift scan 库的只读预取为168488304 bytes/36.367s；工具加载/目录访问仍慢。曾尝试将 Xcode 复制到主盘的全新专用目录，原 Xcode 安装、系统选择和缓存链接均未修改；副本未完成、不可用，不能切换使用。
- 两条 WB XCUITest 已补入现有测试类（本地搜索/重启/外链，真实刷新终态/失败保留/成功缓存重启），尚未执行。真实 endpoint 的独立 HEAD 检查返回 HTTP200，仅证明该次访问，不代替匿名全链路或 UI 验收。
- 当前阶段3.1仍未完成 iOS 门槛，阶段3.2以及阶段4/5未开始；继续禁止 Android 模拟器，未读取 .private、未操作真实账户、未提交或改变原暂存区。

### WB 最终 JVM 与真实匿名链路

- phase31-wb-final-regression-20261127.log：58 shared / 2 Desktop / 458 Android OSS，共518项，0 failures/errors/skipped；OSS assemble通过，Gradle exit0（8s）。git diff --check通过，公开起点哈希比较只出现本批明确修改的11个既有文件，原暂存区两项mapper删除保持。
- 生产 Desktop WbPlatform + shared WbRemoteProtocol 的真实匿名请求完整成功：12条WB数据，每条都有WB价格、商品链接和缩略图，15.54s，exit0。日志 phase31-wb-live-probe-20261127.log，公开目录 phase31-wb-live-probe-20261127.json。探针只写明确的证据文件，不写用户客户端缓存、不输出Cookie、不登录或购买。此结果不代替 iOS transport/UI 验收。
- 原native链接尝试和极慢的Xcode复制均已停止（对应shell exit143），副本不完整、不可使用。正常卸载FP80-Xcode镜像成功（未强制）；重新普通挂载返回“无可装载的文件系统”，随后的只读挂载成功恢复原路径。未运行修复文件系统或改写镜像。只读挂载下 xcodebuild -version 和 -find ld 正常返回，继续用原路径和新的结果包重跑最新源码。当前Xcode镜像为只读挂载，SCMobiGlasBuild仍为原读写构建卷；系统xcode-select未改变。

### WB 首轮完整 iOS 验收通过

`Phase31WbAcceptance-20261127-021835-78060.xcresult`：6 tests / 0 failures，239.582s，Xcode exit0。四项BUG回归29.941/20.005/90.144/29.431s通过；WB本地搜索/重启/真实Safari前台25.108s通过；WB实时刷新/终态/缓存重启44.953s通过。后者实际走成功分支，普通应用目录的 `Application Support/SCMobiGlas/wb/daily_wb.json` 有本轮版本1795717351、生成时间2026-11-26T18:22:31Z、12条数据；已目视核对“刷新完成/来源RSI实时”和重启后“来源本地缓存”截图。

日志 phase31-wb-ios-acceptance-20261127.log，14张附件位于 phase31-wb-ios-attachments-20261127。浏览器前台通过不代表网页登录/购买验收。主盘的不完整Xcode副本已改名 `Xcode.app.incomplete`，不可选为工具链；未删除原始镜像。

收尾补充通用验收矩阵：WB搜索状态原用remember且页面不在SaveableStateProvider下，离开页面会重置；已沿用BUG的现有状态容器为WB独立保存搜索。只改WB分支和query状态，并扩展WB用例验证返回工具重入及Query/Tools切换。对应Desktop回归及两条WB iOS定向重跑记录为phase31-wb-restoration-*，结果待确认，不用上述首轮通过覆盖新改动。

### 阶段 3.1 完成（02:29）

- 搜索恢复补充源码的 Desktop 测试通过（phase31-wb-restoration-regression-20261127.log）。定向 iOS 首轮1 passed/1 failed：真实刷新/缓存重启49.148s通过；搜索状态恢复断言通过，但重启后多条船列表里重复的“船只升级”firstMatch在滚动后绑定变化，Safari前台断言失败。附件/控件树保留在phase31-wb-restoration-failure，合成点击记录指向y412.67，失败快照中当前可见按钮在y529.7；测试不能依赖重复控件的动态firstMatch。
- 改为重启后也先搜索锁定同一条船，再点击唯一按钮；未放宽浏览器前台断言。最终 `Phase31WbFinal-20261127-022835-80297.xcresult`：1 test/0failures，32.364s，Xcode exit0。覆盖返回工具/重入、查询Tab/工具重入保留搜索、进程重启本地读取和真实Safari前台。最终附件phase31-wb-final-attachments-20261127。
- 最终产品源码已通过518项JVM/Android回归、OSS构建、独立需求/质量复审、完整6项iOS初轮和状态补充后的定向UI验证；iOS真实12条数据保存/重启缓存读已核对。旧失败结果不记为通过，阶段3.1完成，可进入3.2。
- 稳定需求更新WB价格/来源/缓存/重试/取消及搜索返回恢复；沿用ADR0005平台适配边界，无新架构决策。未验证Android设备/旧数据实机升级、full、Windows打包/iPad/VoiceOver/旧iOS/真机，继续保留验收缺口。

## 2026-11-27 阶段 3.2 计时器

- 共享确认锚点/规则版本、CAL v1/v2 编解码、原子发布会话与绝对时间恢复。Android 保留原 hangar_timer 三个键和 primitive 类型、旧的任意五种已知灯色组合及系统闹钟入口；新输入继续严格校验，历史记录不加 TTL。iOS/Desktop 使用普通偏好存储，损坏记录区分于缺失，只有明确保存/导入才能覆盖恢复记录。
- 三端使用专用匿名、可取消的同步请求，网络/解析限时30秒，解析移出UI线程；保存不放在网络超时范围内，防止已落盘却误报超时。手动/导入通过 revision 使先前请求失效，Android 请求绑定 view lifecycle，暂停后迟到响应不重启后台计时器。同步脚本限制1MiB；公开脚本默认TLS验证实测HTTP200/12464字节。iOS在原生响应收齐后检查长度，尚未限制下载阶段的原生缓冲。
- 先红日志 phase32-timer-red-20261127.log。第一轮绿因两个runBlocking表达式测试返回非Unit而被JUnit拒绝（InvalidTestClassError），未算产品行为失败；修正后green2/green3通过。独立需求复审修正了损坏恢复、独立UTC Z解析、历史混色、生命周期和超时边界；独立质量复审另修复原生偏好类型、Desktop后端读取失败、未来锚点闹钟时间、主线程解析和暂停后ticker重启，最终定向复核通过。
- 最终回归 phase32-timer-final-regression-20261127.log：73 shared / 6 Desktop / 465 Android OSS，共544项，0 failures/errors/skipped；OSS assemble通过，Gradle exit0/9s。Desktop真实localhost慢响应验证取消、超时后再次请求和超限body。
- 首轮 iOS native编译通过，`Phase32Timer-20261127-024353-83744.xcresult` 1test/1failure。manual保存和v2导出的规则、5红灯断言通过，失败在测试清空长文本：点击把光标置于中间，反复退格只删前半段。新增明确的清空校准码动作、四行输入框并改测试使用此动作；未放宽保存/导入断言。附件phase32-timer-first-attachments-20261127，已目视核对手动保存/导出截图。
- 独立真实存储证据：只从模拟器应用plist提取hangar_timer_anchor，manual导出confirmedAt1795718669与实际保存值一致；测试结束后应用已无进程，simctl launch重新启动，键内容字节相同。证据phase32-timer-first-stored-anchor-20261127.json、phase32-timer-process-storage-20261127.json。未读取或输出其他偏好/安全存储。UI重启用例仅证明加载后校准可用；入页自动同步可能更新锚点，不能以同步成功替代持久化证据。
- 修正后Xcode定向交互测试进行中，结果以随后记录为准；阶段3.2尚不标完成。稳定需求新增计时/存储/历史兼容/分享/同步竞争与平台提醒边界；沿用ADR0005，无新ADR。未启动Android模拟器、未读取.private、未提交或更改既有暂存区。

### 阶段 3.2 完成（02:50）

修正后的 `Phase32TimerFinal-20261127-024900-85480.xcresult`：1test/0failures，49.845s，Xcode exit0。覆盖真实手动保存、独立解码v2规则/5红灯、错误码不改原确认时间、独立编码Android v1绿灯导入、Home后台3秒后按绝对时间减少倒计时、进程重启后可导出有效校准。最终附件phase32-timer-final-attachments-20261127，日志phase32-timer-final-ios-20261127.log。原锚点跨进程不丢的独立plist证据与UI重启可用性分开记录；没有声称入页同步后锚点永远不更新。

544项回归和OSS构建、独立需求/质量复审、iOS运行门槛均已通过，git diff --check通过。阶段3.2完成，进入3.3蓝图。iOS系统通知/闹钟仍不在此批；Android设备交互、旧数据实机升级及其他既有平台缺口保持未验证。

截图复核发现上一结果的前台截图抓到了Home动画，虽倒计时断言通过，图像本身不能证明前台页面。测试增加runningForeground等待及动画稳定后截图，`Phase32TimerForeground-20261127-025128-86110.xcresult`再次1test/0failures、50.395s、exit0；未改产品源码。最终截图phase32-timer-foreground-attachments-20261127，最新UI日志phase32-timer-foreground-ios-20261127.log。

## 2026-11-27 阶段 3.3 蓝图起点

Android当前详情实际使用ScCraftBlueprint.aggregateDeltas及界面派生计算；旧shared BlueprintCalculator/toBlueprint不代表现用完整规则。对照1589条打包蓝图、真实item base stats和GUID任务关系固定武器DPS/Power Pips/护甲/材料反查样例；真实资产没有多材料allOptions，合成测试单独覆盖选项保留品质。

新增ScCraftSharedContractTest与PackagedBlueprintContractTest先红：phase33-blueprint-red-20261127.log，exit1，未实现ScCraftCatalog/Presenter等API的预期编译错误。测试冻结后才开始生产实现；阶段3.3仍进行中。计时器收尾公开起点哈希检查只有20个明确范围内既有文件变化，没有丢失旧文件；checkpoint phase32-public-checkpoint-20261127.json。

蓝图初轮实现后，focused格式回归先真实红（phase33-blueprint-format-red-20261127.log，1test/1failure、3s），确认12.25被ties-to-even格式化为12.2；随后实现与Android一致的十进制HALF_UP。首轮广测phase33-blueprint-green-20261127.log在真实Beryl+Vehiclegear过滤失败，修复类别首段trim及query trim。green2共享及Desktop通过，但Android编译未解析到三个原有顶层扩展，源码仍在；暂不能判定缓存根因，后续非incremental完整编译核验，不删除缓存。

需求复审要求清理关联任务标题/简介占位符、并列展示罪值/共享检查/地点与opaque标签、对缺本地详情的奖励显式说明。新增测试先红（phase33-blueprint-review-red-20261127.log，缺common helper/Prerequisites API）；迁移纯helper/前置模型后green3发现真实嵌套地点对象被当JsonPrimitive，完整资源测试3项失败（phase33-blueprint-green3-20261127.log，6s）。同时修复旧optJSONObject/optJSONArray允许null和非对象元素的兼容，以及Long ID精度问题，待下一轮真实验证；未把失败或尚未执行的iOS测试算作通过。

blueprint-green4（关闭incremental以完整重编译）通过13s，原Android扩展解析错误消失，未删除缓存或更改原扩展；随后默认incremental的phase33-blueprint-reviewed-regression-20261127.log再次通过16s：82 shared / 10 Desktop / 465 Android，共557项，0failures/errors/skipped，OSS assemble通过。质量复审修正类型full/legacy与中文回退、locations+destinations合并和缺失字段暂无信息；对应quality-red先确认missingtypeLabel，再修复，需求/质量复核均通过。

新iOS结果存到主盘 /Users/hurtblack/Library/Caches/SCMobiGlasMigration/20261127/evidence，保留原构建缓存/符号链接以减少外盘占用。Phase33Blueprint-20261127-031232-90769首轮2tests/1failure：品质三档DPS/返回draft29.259s通过；material长列表点击后未进入detail。Phase33BlueprintReviewed-20261127-031815-91871再次品质28.761s通过，wholecard可见边界修正后material仍失败。Coordinates/Focus/Card探针依次尝试稳定坐标、明确失焦、原生Card(onClick)，均未关闭该UI门槛，不能宣称修复。

事件附件确认tap(201,468.67)在可见Bolide卡片内；临时仅公开ID/坐标/状态诊断显示，点击时LIST仍scrolling=true且无PRESS/CLICK/SELECT，bounds缓慢移动后才scrolling=false。证据phase33-blueprint-probe-events-20261127.log；没有捕获stdout、账号或其他偏好。测试拖动改用已核实的XCUICoordinate慢速拖动+终点hold后松手，继续同一长列表与真实任务导航路径；待实测确认。临时probe在阶段交付前移除，阶段3.3仍进行中。

### 阶段 3.3 完成（03:47）

- 临时独立日志原生编译首次因Foundation writeToFile扩展缺import失败（settled日志，未执行UI），补导入后settled2证实停稳拖动已正常进入详情、品质1000电力23及GUID任务/771000奖励均通过；后续失败在测试16次拖动不足到达完整长详情下的奖励按钮。增加遍历容量，保持同一数据和完整导航断言。
- 无诊断Final结果进一步走完蓝图→任务→同蓝图→任务→原蓝图，但发现按route字符串保存滚动会被同名深层条目覆盖，164.091s失败；品质用例44.180s通过。改为stack depth+route隔离滚动，品质材料仍按蓝图共享，并新增回到原任务按钮可点击的真实位置断言。需求/质量复查通过；Desktop回归phase33-blueprint-entry-regression-20261127.log通过4s。
- 最终 **Phase33BlueprintEntry-20261127-034424-96110.xcresult**：2tests/0failures，139.318s，Xcode exit0。材料/分类、真实GUID任务/奖励反跳、重复蓝图原滚动、返回查询与Tab恢复96.352s；三档品质真实DPS/列表返回draft42.965s。5张截图位于主盘evidence/phase33-blueprint-entry-attachments，已目视核对任务类型/771000奖励/全部地点/前置条件与来源；日志phase33-blueprint-entry-ios-20261127.log。
- 临时3个probe文件/调用/testenv全部删除，源码检查通过；模拟器自建probe偏好键已通过NSUserDefaults删除，单独探针文件提取证据后精确删除。未捕获其他日志或账户数据。类别/Card清焦点探针已撤，仅显式收键盘保留blur；列表采用Card原生点击入口，但不将其声称为惯性问题根因。所有拖动helper在松手前hold，以免测试合成fling吞掉下一tap。
- 557项JVM/Android回归及OSS构建后，额外实际编译并执行iOS共享领域测试：linkDebugTestIosSimulatorArm64 exit0/6s；专用设备集simctl spawn test.kexe --ktest_logger=SIMPLE exit0，**82 passed/0 failed**（phase33-shared-native-link-20261127.log、phase33-shared-native-tests-20261127.log）。这是领域用例在iOS运行，不是界面/真机替代证据。
- git diff --check通过；与计时器checkpoint比较只新增9个明确本批范围内既有文件改动，无旧文件缺失，新增公开源另做审查。稳定需求记录本地曲线/品质/基准/关联与状态恢复，沿用ADR0005，无新ADR。真实多材料数据不存在，合成验证与真实资产验证分开；Android实机旧数据、Desktop GUI、Windows打包、iPad/VoiceOver/旧iOS/真机仍未验证。阶段3.3完成，可进入3.4。


## 2026-11-27 阶段 3.4 任务

- 对照 Android 完整 RewardMission、Room 摘要/按需详情与两份公开资源，迁移纯模型、前置解析、搜索/筛选/排序和展示规则到 shared；完整数据1533条与仅旧资源存在的2条合并为1535条。GUID反向导航关系独立于实际奖励，保留实际重复奖励，导航按原顺序去重，不把关联蓝图伪造成掉落。
- 完整详情逐项展示前置、接取、声望、全部地点/目的地、奖励池和具体蓝图；没有可读名称的内部标签如实说明，候选标签数与最低满足数同时展示。真实限时301条含小数分钟，模型改为Double；整数金额保留Long精度。HolidayOrg显示回退名也可搜索。
- 首次缺少共享领域API的RED：phase34-mission-red-20261127.log。完整全量编译green通过25s；spec red运行6项失败2项，分别覆盖候选标签数和展示派系搜索；修正后green2默认增量18s通过。重复导航关系回归RED运行1项失败，修正共同去重与Android独立关系构建。
- green3 Android增量编译报既有internal类/扩展不可访问，后续同源码以-Pkotlin.incremental=false完整编译恢复，仅新索引guard缺失测试API失败（phase34-mission-index-red-20261127.log，10s）。不因增量元数据问题改动公开性或业务契约。
- 需求复审在上述规格修正后通过；质量复审发现旧索引stamp+重建事务失败时详情/反向关系可能读旧行。新回归先红，待实现统一版本校验与JSON回退；Android空列表/加载异常重试也在本批补齐。阶段3.4仍进行中，不将编译或未完成UI用例标为验收通过。

### 任务最终领域与 Android 构建

- phase34-mission-final-green-20261127.log：shared desktopTest 89、composeApp desktopTest13、Android OSS unit470，合计572项，0失败/错误/跳过；OSS APK构建及AndroidTest Kotlin编译通过，21s，exit0。显式使用-Pkotlin.incremental=false；未执行Android设备测试。
- 同次链接shared iOS simulator测试二进制，在专用iPhone17Pro设备集通过simctl spawn实际运行：phase34-mission-native-tests-20261127.log，89 Passed/0 Failed，exit0。测试运行不代表尚在执行的界面验收已完成。

- 质量二次复查确认旧索引P2关闭，另发现Android在线任务搜索仍绑定Fragment作用域，视图销毁后结果可能触发已改为viewLifecycleOwner的渲染。将其纳入同批修正；不以本地加载取消已覆盖来掩盖在线入口。
- 已同步稳定需求中的完整任务查询、字段精度、全部奖励/地点、独立反向关系和索引回退契约；仅内部迁移不新增ADR，延续共享领域与平台适配边界。

- 生命周期修正后Android unit/OSS assemble/AndroidTest compile再次通过（phase34-mission-lifecycle-green-20261127.log，16s，exit0）；质量最终复查PASS。原蓝图GUID导航112.420s、品质计算39.077s两项iOS回归已通过，三项新任务UI仍在执行。
- 对照3.3 checkpoint，既有13文件变化均在任务模块、跨平台入口/测试及本批文档范围，没有缺失文件；新增领域和适配文件另经两轮复核。git diff --check通过，未提交或修改原有暂存状态。

- Phase34Missions-20261127-042334-2447.xcresult：5项UI中4项通过（蓝图112.420/39.077s、141地点63.993s、35奖励及反跳129.440s），筛选用例26.084s失败于派系菜单刚关闭后立即读取空态。失败AX截图已显示正确非法/Stanton/赏金猎人公会、0/1535及“没有匹配的任务”；测试改为等待菜单消失和最终可见空态，不修改筛选实现或减少断言，单独重跑该用例。

### 阶段 3.4 完成（04:32）

- 最终筛选验收：Phase34MissionFilters-20261127-043046-5182.xcresult，1test/0failures，49.133s，Xcode exit0。合法性/星系/派系组合、默认折叠和摘要、完整赏金/接单成本，以及返回查询/切Tab后的筛选恢复均通过。前轮其余四项通过结果继续有效；没有改生产逻辑来迎合测试。
- 首轮9张截图已导出到主盘evidence/phase34-mission-attachments，目视核对末项Cluster NBD-102/Pyro、末项Hofstede-S2及掉落概率、返回后的原位置。筛选最终截图另导出phase34-mission-filter-attachments。
- 需求文档审计：product-behavior.md同步了三平台完整任务契约及版本校验回退；没有私有/分发边界变更，无新增长期架构决定。两阶段复核最终PASS；Android仅编译/单测，未运行模拟器或设备。

## 2026-11-27 阶段 3.5 矿物起点

Android真实规则已只读对照：39 GUID合并38列表项，null稀有度12项；同composition重复GUID只取first part，同名GUID产地合并后按英文地点去重取综合概率最高行，再按展示星系/概率排序。Iron真实28地点，旧shared因不同part产生56行；不能把重复组合称作56产地。新批次使用真实Iron/Carinite/Beradom和合成大列表/空值输入，不引入不存在的星系或采矿方式筛选，不扩展装备入口。

- 矿物 RED：phase35-mining-red-20261127.log，2s exit1，缺MiningCatalog/MiningPresenter共享API导致测试编译失败。实现前确认失败，新API覆盖完整模型、别名合并、first-part概率、71地点合成输入与真实资源；root单独补写两项iOS验收。

### 阶段 3.6 网络失败验收准备（只读）

当前Xcode26.6 simctl help无networkoverride，status_bar只改图标，io无网络操作；未改变主机或模拟器网络。Apple支持URLSessionConfiguration.protocolClasses及URLProtocolClient失败回调，可在DEBUG Swift宿主注册进程内HTTP/HTTPS失败协议，通过真实NSURLSession completion注入NSURLErrorDomain/-1009，再验证六个本地模块和WB/计时刷新保留数据。此方案尚未实施，不能声称真实断网；后续记录须明确“应用级网络失败注入”与“系统实际联网未切断”。依据：https://developer.apple.com/documentation/foundation/urlsessionconfiguration/protocolclasses 、https://developer.apple.com/documentation/foundation/urlprotocolclient/urlprotocol%28_%3Adidfailwitherror%3A%29 。

- 首次GREEN（phase35-mining-green-20261127.log）5s失败：common代码toSortedSet仅JVM可用，iOS native编译找不到；改为distinct.sorted。第二次（green2）13s失败：Android既有nullable稀有度传入新non-null filter参数，待映射FPS。
- 规格复核发现并修正未翻译地点type应隐藏；另要求补原Android组合名展示、严格必需JSON结构和旧raw searchElements首尾空格兼容。将缺结构/缺必需name/parts/elementGuid的合法JSON与“有三个空容器”的合法空目录分开，新增测试先运行RED再修。尚未进入质量复查或iOS UI执行。

- strict schema/rawsearch runtime RED：phase35-mining-spec-red-20261127.log，7tests/2failures，2s；修正后green3通过25s：shared96+Desktop15+Android470=581项，0失败/错误/跳过，OSS构建通过。iOS Native实跑96 Passed/0 Failed，exit0（phase35-mining-native-tests-20261127.log）。第二轮规格复查PASS；iOS两个矿物UI正在执行。
- 质量复查发现P1：Android cold load期间在线搜索回空后，新applyFilter可能访问未初始化repo；P2：必需string解析接受数值/布尔/空白，可能造假条目或静默丢关联。同批补就绪/生命周期/错误重试，必需string扩展反例先红再修。质量仍未通过，不标完成。

- 必需string runtime RED：phase35-mining-string-red-20261127.log，1项失败3s，确认原实现接受非string/空白；改为isString及nonblank但返回原始有效字符串。Android新增就绪检查覆盖按钮/IME、加载/渲染/online视图生命周期取消、加载失败重试及空态，修coldload未初始化仓库访问。
- 第一轮iOS矿物UI2项通过，76.849s：FPS/Beradom地面签名及18地点18.626s；Iron筛选空态/普通、28地点两端/13.8%/返回与Tab恢复/详情位置58.223s。日志phase35-mining-ios-20261127.log；质量修正后仍需最终构建和重跑。末地点进一步新增14.8%整行可达断言，保留所有原断言。

- strict-string修正后的完整回归（phase35-mining-final-green-20261127.log）23s通过：shared97+Desktop15+Android470=582项，0失败/错误/跳过，OSS构建成功。iOS Native通过97项/0失败（phase35-mining-final-native-tests-20261127.log，exit0）。最后IME统计就绪检查调整另做Android回归。
- 最终需求复核PASS，质量二次复核确认P1/P2均关闭，未发现新增阻塞。稳定需求product-behavior.md同步完整矿物查询/概率/字段/状态/原API兼容；没有私有/分发边界变更，无新ADR。

### 阶段 3.5 完成（04:46）

- 最终Phase35MineralsFinal-20261127-044416-10394.xcresult：2 tests/0 failures，78.080s，Xcode exit0；Beradom/FPS/ground4000/18地点18.663s，Iron28地点两端+13.8/14.8%完整概率行+重开详情位置+列表/查询/Tab状态59.417s。
- 4张最终截图在主盘evidence/phase35-mining-final-attachments，已目视核对组合Iron(Ore)、首Glaciem Ring/Nyx/13.8%、末Akiro Cluster/Pyro/14.8%及3-7%含量，没有把旧重复56行称为地点数。IME就绪埋点修正后的Android unit/OSS构建17s通过（phase35-mining-ime-green-20261127.log）。
- 对照3.4 checkpoint，11个既有文件变更均为矿物领域/跨平台入口/测试/文档，无缺失文件；新增领域/测试另经两阶段复核。git diff --check通过。需求文档审计已同步稳定契约，无新ADR，不提交、不启动Android模拟器，Android运行与Windows/iOS真机仍未验证。

## 2026-11-27 阶段 3.6 本地模块组合验收

新增仅DEBUG Swift宿主的URLProtocol测试设施，使用SCMOBIGLAS_TEST_NETWORK_MODE=offline及UUID runId，在两个匿名ephemeral session配置protocolClasses；真实Foundation completion仅记录source(timer/wb)、domain/code和startup/protocol-failure事件到应用Caches/SCMobiGlas/network-acceptance.jsonl。正常宿主hook为空；公开领域规则不变，不改主机/模拟器网络。此为应用级网络故障注入，不是系统断网证明。root组合UI覆盖BUG收藏、WB失败及重试保留、计时失败及分享码、蓝图1000真实DPS、完整任务、矿物末地点及重启后的WB/收藏/锚点。首构建正在确认Swift/Kotlin桥接；未将新增设施当验证成功。

- 首构建phase36-local-failure-ios-20261127.log在K/N 3s失败，NSError.domain可空与hook非空不匹配；orEmpty修正保留真实域不伪造。generated ObjC header确认nullable配置/观察函数返回void，Swift闭包无需KotlinUnit。WB缩略图固定source=wb-thumbnail，刷新与重试source=wb，防止图片失败混入刷新计数；规格复核PASS。
- 生产侧质量静态PASS，组合测试需先保存确认校准，否则首次安装时默认锚点不可导出。测试已增加明确UI保存、离开重进失败保持、重启保持的同一confirmedAt断言，并补WB来源标签重启一致。旧版本用例正在执行用于首次设施联通；最终仍重跑已修测试。
- Release条件隔离已实际编译Swift宿主：swiftc -c -O -whole-module-optimization -parse-as-library，不定义DEBUG，使用现Debug framework头完成类型检查；exit0，SCMobiGlasReleaseCheck.o无NetworkAcceptance/OfflineURLProtocol/envkeys/tracepath字符串。对象在主盘ReleaseSwiftCheck，日志phase36-release-swift-compile-20261127.log；这不是全量Release framework或打包验证。
- 后续iOS执行脚本在主盘run-ios-acceptance.sh，封装本记录既有完整环境/专用设备/唯一xcresult参数，不改变构建路径。phase36-local-storage-before只取已知timer key和WB缓存hash；最终测试显式保存校准会有预期本地变更，不把新anchor误称同步覆盖。

- 首次设施联通用例Phase36LocalFailure2-20261127-045223-12993.xcresult通过1项167.076s，Xcode exit0。同runId 1E81C1BF-D6DF-433D-8AA2-57655C63ECEA实际trace：startup2，protocol-failure14，completion14；其中wb2、timer2、wb-thumbnail10，全部实际NSURLErrorDomain/-1009。已按runId保存独立trace证据，不把图片计入刷新次数。该用例仍依赖既有校准，修订版静态质量复核PASS后正在重跑独立UI保存校准流程。

### 阶段 3.6 完成（05:05）

- 最终Phase36LocalFailureFinal-20261127-045606-14271.xcresult：1项/0失败，204.161s，Xcode exit0。用例自行保存确认校准后依次走完六模块、返回和进程重启；7张截图在主盘phase36-local-final-attachments，已目视核对WB错误/本地缓存来源及校准导出。
- runId 9BEFD9CB-90C8-443E-BE06-F03C707BF6CD：2次startup、15次protocol-failure/15次completion；wb2、timer3、wb-thumbnail10，wb/timer所有实际Foundation错误均为NSURLErrorDomain/-1009。已知timer key在明确UI保存后、首次startup期间单独捕获；进程重启后原字符串完全相同；WB缓存SHA256在失败及重启前后相同。证据phase36-final-network-and-storage-20261127.json和post-save-before-restart，未读取/输出其他偏好或凭据。
- 关闭注入的默认模式Phase36DefaultNetwork-20261127-050014-14844.xcresult：2项/0失败256.431s，计时兼容/后台/重启229.377s，WB真实刷新/重启27.053s，Xcode exit0；正常运行期间故障trace hash完全不变。截图在phase36-default-network-attachments，日志phase36-default-network-ios-20261127.log。较长计时用例包含原通用scroll helper在底部按钮处重复遍历，不改变生产规则或弱化断言。
- 需求文档审计：本批仅测试设施与默认空的iOS宿主hook，普通产品行为保持，不新增稳定需求或ADR。需求/质量静态复核最终PASS。准确边界：应用级Foundation网络故障注入已验收，系统级实际断网未验证；Swift无DEBUG宿主对象隔离实际通过，全量Release framework/link/打包、iOS真机、Android运行和Windows打包未验证。

- 默认WB实测截图显示“刷新完成”、12条“来源：RSI实时”、更新时间2026-11-26T21:04:20Z；返回重启后缓存恢复断言通过。系统网络未改变；故障trace在默认两项回归期间没有新增。3.6对照3.5 checkpoint仅6个既有文件与1个新hook文件在批准范围内，没有缺失文件。

## 2026-11-27 阶段 4.1 持久目录起点

沿ADR0004保留Android Room与原在线缓存；按批准计划给iOS/Desktop独立SQLite适配，用户数据和凭据不进入可重建索引。仓库实际固定Kotlin2.2.20、Compose1.8.2，1.7.3为serialization版本，不按历史文字误升级。候选androidx.sqlite sqlite-bundled2.6.2需实际JVM/native链接验证；先核对完整模型与资源，记录长期边界，再执行TDD与双重审查。

- 版本复核：Google官方SQLite release页当前stable2.7.1；实际下载两份公开.module，2.7.1含JVM/iOS ARM64/simulatorARM64但不含iosX64，2.6.2覆盖项目全部四目标。为保留现有target固定2.6.2，不声称其为最新版；2.7.1 iosArm64 metadata的stdlib最低2.1.20不是阻碍。原始公开metadata在主盘evidence。ADR0006记录独立索引、数据隔离、摘要/详情、指纹及事务边界，补充而不取代Android ADR0004。

- 第一批底座RED缺CatalogDiskIndex/CatalogIndexRow，phase41-index-red-20261127.log 3s。实现后core-green 26s通过：2项真实磁盘/JVM driver重开及坏文件/取消/邻近数据用例，iOS simulator ARM Kotlin编译通过；尚未Native链接/运行，不把底座当4.1已完成。第二批真实资源索引测试先红，随后接入真实域与UI。

- 第二批RED缺PackagedDiskCatalog，1s；补实际域/摘要/按键详情及页面后green先因encodeToString扩展缺import编译失败4s，补import后green2通过7s：底座2项+真实资源1项，1589蓝图/1535任务/5unknown legality及禁止cold loader的Bolide双向关系通过，Native编译通过，仍未Native实跑。
- 第三批RED缺ship/components按需API，phase41-full-index-red-20261127.log 2s。ship/components独立公共JSON计数先于新importer：204 Erkul+92 UEX-only=296船；过滤UEX得到661通用组件+17蓝图采矿激光+27固定模块=705（不同于mining_equipment的18激光器）。新增真实SQL trigger回滚/双repo并发/基础属性域独立更新与Native driver重开测试，待实现并实际运行。

- 第三批full-green先因测试期望Map<Int>与真实nullable尺寸Map<Int?>泛型失败9s；仅显式测试类型，不改实值。green2通过1m7s：shared97+Desktop23+Android470=590项，0失败/错误/跳过，OSS APK成功；Desktop真实296船/705组件、F8C槽位顺序、SQLtrigger删除后插入失败回滚、双repo并发和baseStats-only域更新通过。新Native测试二进制已实际simctl spawn运行SQLite reopen 1项通过，0.42s，日志phase41-native-index-core-20261127.log。
- 规格复核发现源结构不完整不能发布空表新签名、可选源不应因急切读取失去降级、任务可点击判断只应查key、null奖励不应等同0、派生manifest缺失仍需当前JSON回退；稳定需求将在真实交付时同步跨端。实现者主动补所选序列化坏行与JVM driver LinkageError回退，并保留取消/致命错误。第四批恢复/排序测试先运行runtime RED，不以已有590项通过掩盖已知缺口。

- 第四批7项runtime失败后修复：缺/坏manifest直接源回退、必需数据结构、selected坏行/JNI与fatal区分、optional不盖章+CE、键查询、null奖励。recovery-green通过33s：shared98+Desktop29+Android470=597项；Native98shared+1index实际通过。
- 二次规格仍发现非string/伪stamp和辅助显式错型；第五批11tests/2fail 7s确认后加规范签名校验和aux validation（缺省/null兼容），四域rules3。最终catalog-green31s通过：98+31+470=599，含AndroidTest Kotlin编译和Native两链接，Native98+1实跑通过。规格三审PASS。
- 质量发现Wiki实体/枪位列表及power记录内层错型可能被盖章。第六批真实资源2项RED均失败6s；严格跨端模式标记降级不可发布、保留其余有效项、Android宽松模式不变，ship/components rules4、B/M3。质量二审PASS。最新完整回归及iOS5项UI将在此基础上运行，不提前标完成。

- 最新完整回归phase41-final-reviewed-green-20261127.log 32s通过：shared98+Desktop33+Android470=601项，0失败/错误/跳过；OSS构建、AndroidTest Kotlin编译、shared/composeApp两Native测试链接通过。实跑Native shared98+index1均通过。两阶段最终静态复核PASS，五项原BP/任务UI正在实际iOS宿主上执行。
- 稳定requirements的Local catalog readiness同步desktop/iOS独立SQLite、摘要/详情、构建指纹、域事务/坏行/metadata回退、optional不盖章/取消和数据隔离，保留AndroidRoom边界；当前4.1仍等待UI门槛，未标完成。

### 阶段 4.1 完成（06:06）

- Phase41IndexedCatalogs-20261127-055844-24160.xcresult：5 tests/0 failures，386.613s，Xcode exit0。材料/真实GUID/原位置/Tab恢复111.151s，品质DPS39.271s，141地点62.161s，35奖励及反跳130.189s，任务筛选恢复43.840s。截图在主盘phase41-indexed-catalog-attachments，已目视核对1000品质DPS252.84及任务筛选来源/计数，没有在产品流暴露SQLite实现。
- 直接只读实际iOS缓存库：1589蓝图、1535任务、296船、705组件，另2869条有序槽位；B/M规则3、ship/components规则4。前2项与后3项冷启动UI之间，已知普通设置key的hash、WB缓存及同缓存父目录的网络trace完全相同。证据phase41-native-index-between-ui/after-ui；这是该窗口的实际保护证据，首次导入的邻近文件保护另由真实fixture和源码审查覆盖，未声称读取/比对过凭据。
- 最终601项JVM/Android回归、Native98共享+1真实SQLite、五项iOS宿主UI均通过；requirements跨端目录契约已同步，ADR0006记录长期边界，两阶段最终复核PASS。Android仅单测/编译/OSS构建，iOS真机、Windows打包和全Release打包未运行。仍按计划继续4.2，不将后续船舶页面/配装入口提前标为可用。

## 2026-11-27 阶段 4.2 飞船本地查询起点

只读对照确认Android全局Query评分/容错与飞船页Resolver是两套入口。本批迁移飞船页现有别名、大小写与精确优先匹配，不顺带引入全局NFKC/fuzzy或新增厂家/尺寸筛选。iOS/Desktop明确本地source，不假称线上请求。现ShipCard.size是UEX三维字符串，不能当Erkul尺寸等级；从明确源补nullable manufacturer/sizeClass/numeric dimensions，保留旧size字段/Androidcache兼容。UEX文档未证明mass单位，本批不硬写kg或添加mass展示。装备/默认配装/预设等留4.3/4.4，full在线留5.3。

- 4.2首批RED phase42-ship-query-red-20261127.log 4s，shared缺Resolver/projection/metadata；实源校正厂家全称为Roberts Space Industries/Anvil Aerospace，不能照调查缩写写golden。核心迁shared并新增metadata后，第二批phase42-ship-core-operations-red-20261127.log 26s仅新operations tests缺API；Android单测/OSS、Desktop真实metadata及Native main编译无误。shared规则测试因同test source编译被operations阻挡，尚未运行。
- AndroidShipEntity无JSON payload，必要的metadata需Room4→5 nullable列显式ALTER迁移，保online cache；既有v1–3的未记录fallback策略不扩改。root将执行实际SQL fixture并编译仪器迁移检查，不宣称Android设备升级已跑。

- 首次完整检查phase42-ship-complete-green-20261127.log 27s：Desktop33、Android470/OSS/AndroidTest编译和composeApp Native link通过；shared两项新增runBlocking表达式测试返回异常对象而非Unit，导致JUnit初始化和Native链接失败。修正测试显式Unit后phase42-ship-corrected-green-20261127.log 5s通过，shared106项零失败，总计609项。真实simctl执行shared Native106项通过，日志phase42-shared-native-20261127.log。
- 从当前Kapt生成schema去除新增五列构造v4等价SQLite，实际执行源码集中定义的五条ALTER；旧ship和online_ship_records内容保留、新列均NULL，phase42-room4-to5-sqlite-20261127.json。仅SQL实测及AndroidTest编译，不将其宣称Android设备升级验证。
- 独立规格复审发现Erkul合并分支显式JSON null链接、Wiki展开枪位来源缺标、非法crew CSV展示三项遗漏，以及搜索反复构造正则的性能风险。新增回归phase42-spec-gaps-red-20261127.log 2s真实2断言失败/7项，随后授权修复并仅提升ship索引规则版本；原Android全局搜索和在线优先不变。
- 规格修复后phase42-spec-fixed-green-20261127.log 40s，shared109+Desktop33+Android470=612项零失败/零跳过；OSS、AndroidTest编译及两Native链接通过。真实Native执行109共享+1SQLite全部通过，phase42-reviewed-*-native-20261127.log。规格第二次复审PASS。
- 首轮Phase42Ships-20261127-062813-29369.xcresult：2tests/0failures，189.570s，Xcode exit0（详情/位置恢复/真实Safari前台120.485s，F8C末尾枪位/Railen别名/Stingray缺失69.085s）。已查看Polaris厂家/三轴/crewCSV/$975、F8C末枪位及Stingray无零值截图。此结果在最后规格修复前，最终版本将另验Wiki来源及注入网络失败。
- 质量复审进一步要求iOS图片在接收时限制8MiB、阻止Foundation自动重定向到非许可地址；原完成回调的事后检查不构成传输限制。正在补实际边界回归与delegate实现，尚未标记4.2完成。
- 质量复审还复核JBR21请求超时仅覆盖响应头，Desktop需对包含响应体的future施加真正取消的deadline。新增4项接收策略与3项Desktop pending-future回归，phase42-image-bounds-red4s、phase42-image-deadline-red1s真实缺API失败，生产实现在RED后获准。
- 构建盘剩余空间不足1GiB时，将两份不活跃备份baseline-outputs与preserved-native-2.2.20完整移到主盘20261127/preserved并在原路径保留symlink，无删除备份或改动源码/模拟器数据，恢复约1.4GiB空间。
- 质量修复phase42-image-hardened-green-20261127.log 15s通过：Desktop40项（新增4接收策略+3future取消），Native实际执行5项（SQLite1+接收策略4）全部通过。其余shared109与Android470在前一完整冻结版本已通过，后续仅composeApp平台图片层新增，当前总619项。iOS实际delegate编译成功；独立质量复审PASS，未模拟真实恶意CDN大包，不将策略测试冒称网络穿透实测。
- Phase42ReviewedShips-20261127-063833-32584.xcresult中：网络失败/Wiki来源/完整F8C/Railen/Stingray通过55.536s；位置/字段等断言通过但Safari前台失败。失败截图与AX显示官网按钮仅剩4pt边缘（y186、滚动区实际y210起），测试旧top=屏高17%把被固定返回行遮住的控件判可点。已按固定返回按钮maxY+8修正两个滚动helper，并保留控件全框边界断言；未修改产品导航，定向重跑该失败用例。
- 网络失败runId024934F2-6A7F-4FC7-B28B-73900878FD1A实际1startup/4protocol-failure/4ship-image completion-failure，均NSURLErrorDomain/-1009；独立证据phase42-ship-network-failure-20261127.json。实际iOS索引rules BP3/M3/components4/ships6，counts1589/1535/705/296，不代表系统断网。
- 最终定向Phase42ShipOfficialFinal-20261127-064351-33637.xcresult：1test/0failures，109.694s，Xcode exit0。Polaris本地字段、41槽末尾、原位置/查询/Tab恢复、仅一次官网点击及Safari真实前台全部通过。与上一轮55.536s网络失败/Wiki/三船样例共同覆盖最终产品版本，两轮均无产品源变更。测试helper复核另修正半裁切时滚动方向用minY与可见边界一致，未减少断言，随后UI批次继续使用该helper。
- 4.2 requirements audit：已更新product-behavior的Local ship search and details，覆盖来源、搜索歧义/别名、有效字段与缺失、完整槽位来源、独立图片与真实官网结果、导航恢复；distribution边界不变，不新增私有实现或虚假在线能力。规格/质量独立复审均PASS，v4→5 SQL实际保留缓存；Android设备升级/iOS真机/Windows打包仍未验证。4.2完成，继续4.3。

## 2026-11-27 阶段 4.3 配装规则与页面

- 新增17项共享规则/电力契约测试后，phase43-loadout-red-20261127.log 1s因尚无迁入的三个共享API失败。已对照原排序修正测试golden：size与英文lowercase同键时保留源顺序，不能因picker中文排序选择另一组件。随后授权实现；4.2纯移文件及原有工作均保留。
- 初轮phase43-loadout-green-20261127.log 29s完整通过，共享126+Desktop41+Android470=637项；真实冷索引fixture验证F8C兼容/Polaris41槽/三矿船/Railen与真实功耗值。规格复审补Android拆除/功耗不足/历史异常项提示，并发现同父未知历史键被前缀裁剪；新增回归phase43-history-pruning-red-20261127.log 3s，13项中1真实失败，修后phase43-spec-fixed-green-20261127.log 33s完整通过639项。
- 模板跨类型完全平局已对照迁移前Android算法澄清：保留slot.types映射拼接优先级和各类型源顺序，不改全局目录顺序；共享纯Display/Power文件与原件逐字节一致，新的parity测试通过。
- 第二轮规格复审发现历史异型采矿头拆除后仍残留模组负载，以及Android混合类型换件未刷新旧子槽。新增phase43-historical-head-red-20261127.log 1s，14项中仅新历史负载用例失败；随后基于实际旧/新组件无条件差集裁剪，安装后统一刷新，进入最终回归。
- phase43-reviewed-green-20261127.log 27s完整通过：shared129+Desktop41+Android470=640项，OSS与两Native链接通过；真实simctl共享129+客户端5全部通过，phase43-*-native-20261127.log。随后Android普通装卸选槽回归改为仅effectiveSlots结构变化才刷新，phase43-android-selection-green-20261127.log 6s再单测/OSS通过；共享/Native未改。规格最终PASS，独立质量审查与两项新iOS UI正在进行。
- 首轮Phase43Loadouts-20261127-070617-39502.xcresult：采矿头/第三模组安装/换Arbor减少子槽/Railen空配装通过95.992s；F8C用例212.054s失败，回看视频与AX确认水平滚动后的武器分类点击未激活，仍电源分类，不能归因于组件尺寸数据。新增激活标题断言使第二轮同类失败提前至36.600s；已去掉强制四次边缘拖动，添加横向滚动稳定等待，保留单次点击和实际分类/兼容断言。
- 质量审查修无槽Android模板覆盖、锁子件间接删除、横屏picker高度、跨断点会话持有者提升。锁子件新增回归phase43-locked-child-red-20261127.log 2s真实15项中1失败；修后phase43-quality-fixed-green-20261127.log 26s完整641项通过，Native实际130+5通过。前三项源码复审通过；跨断点恢复继续以真实横屏UI裁决，未提前宣称通过。
- Phase43ResponsiveLoadouts-20261127-071551-41755.xcresult：更新后的采矿/模组/Railen105.133s通过；F8分类滚动后单击未激活，新增激活断言在36.600s正确失败。仅调整自动化横向滚动：不再强制四次边缘拖动，停稳后单击，查询按实际S2槽唯一标签保持同一槽，不改产品候选规则。
- Phase43ShipFitRotation-20261127-071928-42441.xcresult42.909s真实横屏RED：武器分类、S2 picker、Omnisky VI存在/IX拒绝已通过；旋转874×402后实际退到空查询296船列表，AX证实不是懒行没加载。单纯hoist holder未解决先读后存的组合生命周期；改为始终Row→主Column、SectionContent唯一稳定调用位置，仅条件Rail/底部Bar。此为真实UI红绿证据，待GREEN。Swift也改用固定返回控件确认旋转后的picker，之后才滚动判候选，避免懒行误报。
- 唯一ResponsiveShell/稳定SectionContent修复后，phase43-responsive-shell-green-20261127.log 11s Desktop41项与iOS main编译通过；共享/Android未改，不重复无关单测。质量focused复审PASS，实际横屏GREEN与蓝图导航回归待运行，不能用编译替代。
- Phase43StableFitRotation-20261127-072436-43394.xcresult重跑起点仍为上轮失败遗留横屏（日志launch1.97s），尚未到本用例主动旋转就因竖屏滚动helper失败；此轮不作功能失败或通过证据。XCTest fail-fast会绕过Swift defer，现于setUp/tearDown显式恢复portrait，失败附件先保存再重置；重新从确定的竖屏起点执行真实旋转流程。产品源码未再改。
- Phase43PortraitToLandscape-20261127-072758-44049.xcresult：1test/0failures，92.769s，Xcode exit0。确定portrait起点→激活F8C武器分类→S2 picker查Omnisky（VI可选、IX不可选）→真实874×402横屏保留picker并安装→回portrait读取功耗→完整汇总/原详情位置/Tab恢复→拆除同一S2组件使实际消耗减少1.2，全部通过。故跨断点丢稿P2已获真实GREEN，不以源码推演代替。继续对最终Shell做采矿与蓝图GUID/返回恢复回归。
- 最终Shell回归Phase43LoadoutNavigationRegression-20261127-073015-44586.xcresult：2tests/0failures，207.924s，Xcode exit0。蓝图材料/真实GUID任务/返回原位置109.948s，MOLE采矿头/第三模组/减槽与Railen空配装97.976s。连同92.769s横屏/功耗/草稿用例，最终产品3项UI全过；641项JVM/Android和真实Native130+5、规格与质量复审全过。已查看横屏picker截图（app.screenshot有旋转裁切，功能依据真实旋转/安装断言，不当完整全屏视觉图）。
- 4.3 requirements audit：已更新Local ship fitting，覆盖兼容边界、模板来源/顺序、精确电力、完整汇总、历史键/锁定依赖保护、横屏与会话恢复。没有新增私有实现；Android持久路径/codec暂保留，可靠保存和旧文本转换缺陷明确进入4.4。Android设备UI、Windows打包、iOS真机未运行。4.3完成。

## 2026-11-27 阶段4.4 配装保存与分享

- 最小phase44-presets-red-20261127.log 1s缺shared codec/session/store API后实现；首轮phase44-presets-green-20261127.log 36s完整通过：shared145+Desktop43+Android473=661项，OSS与两Native链接。真实simctl执行shared145及client6（含独立NSUserDefaults suite重开/类型/隔离）通过，phase44-first-*-native-20261127.log。
- 规格初审识别Android真实base含锁child的绕过、Android视图重建稿丢失、AOSP数值/结构optString差异、连续导航read失败基线损失、Android输入操作缺口。新增三项共享回归phase44-spec-gaps-red-20261127.log 3s，18项中numeric/连续resume/真实child三项断言失败后授权统一修。AOSP主源JSON.java/JSONObject.java已在线复核，JSONTokener/JSONStringer由实现者核实；不以MavenJSON替代实际Android语义。
- 第二轮phase44-spec-fixed-green-20261127.log 27s shared/Desktop/两Native链接通过，Android因旧componentsById与ViewModel getter重复编译失败；删旧字段后phase44-android-fixed-green-20261127.log 15s Android474项与OSS通过。真实Native148+6通过。
- 非有限JSON数边界补phase44-nonfinite-red-20261127.log 2s，20项中3真实失败（对象解析、数组optString、坏档覆盖确认）。修后phase44-nonfinite-green-20261127.log 29s完整667项(shared150/Desktop43/Android474)0fail/0skip，OSS与两Native链接通过；真实Native150+6全过。功能规格最终PASS，ADR0007目录锁及原厂defaults措辞已校准。
- 首轮iOS UI `Phase44Presets-20261127-080733-51863.xcresult` 两项实际通过224.438s：导入/跨船拒绝/未知等号换行ID保留/重启/empty保存恢复/clear取消和确认149.079s，手动保存/复制/完整进程重启后的装备与功耗恢复75.358s。8张附件导出至同级 `Phase44Presets-attachments`；已查看导入预览和重启后装备截图。
- 质量复审发现三个P2，尚未将4.4标为完成：预览store读取异常未将会话置不可写；页面协程取消可能发生在CAS落盘后、结果发布前，导致切页返回误报外部冲突；合法多行ID可令预览一次创建数万个Text。正在补真实失败回归并由跨页面owner承载写入结果，完成后重跑相关验证与复审。
- 质量问题回归：`phase44-preview-read-red-20261127.log` 2s单项在save断言真实失败；`phase44-editor-owner-red-20261127.log` 1s缺owner/结构预览API。修后最小共享12+Desktop5项通过5s，`phase44-quality-final-green-20261127.log` 36s完整673项通过，OSS与两Native链接通过。每船editor由App会话scope持有；延迟store覆盖save/import/clear成功与失败、页面scope取消、切到另一船后返回，以及外部替换/删除；多行ID保留但预览节点数有界。
- 规格复核新增活动草稿A与预览B的基线分歧：`phase44-preview-baselines-red-20261127.log` 2s两项真实失败，分别检查仍有效的失败重试preview应保留，以及存档返回A后B-preview必须失效；两项均包含有档和无档B。最小GREEN 2s，活动写权限与preview有效性独立判断，两阶段最终静态复审均PASS。
- 最新冻结源码完整 `phase44-reviewed-final-green-20261127.log` 29s通过675项（shared153/Desktop48/Android474），0失败/错误/跳过，OSS构建与两Native测试链接成功。实际simctl二进制执行shared153+client6全过，完整日志 `phase44-final-shared-native-20261127.log` 与 `phase44-final-client-native-20261127.log`。首轮Native控制台输出被工具截断，完整日志另执行一次留存，未将截断行数冒充实测数量。
- 最终iOS `Phase44ReviewedPresets-20261127-082451-56750.xcresult` 三项通过334.936s（Xcode exit0）：实际横屏安装/拆除、功耗与草稿恢复97.567s，导入/empty/clear及写后主Tab往返157.819s，手动保存/复制/切页/完整进程重启79.549s。13张附件导出至同级 `Phase44ReviewedPresets-attachments`，已查看最终预览原文和空配置重启截图；横屏功能证据为真实旋转后操作断言，未把已知截图方向裁切问题宣称为完整视觉验证。
- 4.4 requirements audit：已更新Ship presets and BUGFIT sharing，覆盖兼容/限额、独立存储、空配置/清除、读写失败保护、锁依赖、跨页写入结果、外部与预览独立基线、完整且有界预览；ADR0007记录长期存储与会话归属。对照phase43仅有预期Android codec移除（迁shared），无其他旧文件丢失；git diff --check通过，原staged用户工作未变。4.4完成。Android设备运行、iOS真机、Windows打包和真实磁盘故障未验证；存储失败证据来自领域延迟/失败store和Android提交失败fixture。

### 阶段5公开接口只读预盘点（尚未实施）

4.4 UI运行期间只读检查公开源，不读取`.private`。当前通用iOS HTTP适配仍使用shared NSURLSession，Desktop通用账户请求初始化进程全局CookieHandler，平台sessionCookies接口不按账户隔离；WB/timer/ship-image已有独立适配，不应被回退成共享账户会话。公开common/Gradle/Xcode入口未查到可配置的full私有适配注入路径。5.1需为通用请求核实取消、响应上限、完整时限、重定向与账户隔离，并明确OSS disabled/full注入；这些是待实施检查，不宣称现有适配已安全闭环。用户已说明有测试账号和授权iOS私有包，包的本地路径/已有配置名问题仍待回复；无密码、Cookie或密钥进入本记录。

## 2026-11-27 阶段4.5 维克洛兑换起点

- 对照Android实际Fragment的逐字段AND过滤与Repository材料反查，保留两份公开快照57,284 bytes。独立数据盘点 `phase45-wikelo-input-20261127.json`：86兑换/90材料源记录/306材料需求、12项快照标记不可用，声望阈值10/340/999；LIVE V1版本与PTU数据来源均保留，不作为线上最新核验。
- 已明确CN精确合并、EN精确、旧CN suffix回退的顺序；占位`-`不作身份，#146/#152配方分别关联，不从文字猜普通mission GUID。小资源后台解析+会话内索引，不扩展四域SQLite。双向详情、完整元数据及Android生命周期错误重试属于本批。
- 首轮测试先行 `phase45-wikelo-red-20261127.log` 3s，因缺共享WikeloCatalog/Models等API编译失败后放行实现。根代理已补两项Swift验收脚本，尚未运行；本批仍在实施。
- 首轮最小GREEN 7s；完整 `phase45-wikelo-green-20261127.log` 40s通过685项（shared160/Desktop51/Android474），0失败/错误/跳过，OSS与两Native链接通过。实际Native shared157+client6全过，`phase45-first-*-native-20261127.log`；Desktop实测Compose资源86/90/75（兑换/材料源行/材料身份）与取消释放/失败重试缓存。
- 规格初审唯一P2为Compose详情重复显示跨分类相同来源。根代理新增真实UI `testWikeloMergedAcquisitionSources`：首轮Swift误把XCUIElement当query使用count而编译失败，纠正后 `Phase45DuplicateSourcesRed2-20261127-084245-60639.xcresult` 实跑15.199s，在2次来源与期望1次的断言失败；该轮才是产品RED。失败截图/AX树位于同级 `Phase45DuplicateSourcesRed2-all-attachments`，未改测试预期绕过。最小修复统一展示entry去重来源，并保留每条record类别/备注/配方，正在真实iOS GREEN。

- 去重修复实际iOS `Phase45DuplicateSourcesGreen-20261127-084418-60913.xcresult` 14.919s通过，截图已查看：量子矿两来源各一次，原始两个分类卡片仍保留。修后Desktop51项在 `phase45-source-merge-desktop-green-20261127.log` 12s通过。
- 最终质量审查唯一P2为Android取消旧IO晚抛普通异常会写新view错误；普通catch发布UI前补ensureActive，独立复核PASS；`phase45-android-cancel-green-20261127.log` 12s Android474与OSS通过。没有为该一行取消门卫新增镜像抽象/测试依赖，也未冒称Android视图重建实机运行。
- iOS `Phase45WikeloFlows-20261127-084612-61523.xcresult` 中双向材料/74过滤/branch+category/两个mode独立query/主Tab恢复44.750s通过；同轮详情case因根代理fill助手把Idris追加为PolarisIdris而失败30.180s，AX确认查询拼接，未改领域或放宽预期。独立replace助手确认先清空及准确新值后，`Phase45WikeloCompleteDetails-20261127-084955-62140.xcresult` 54.001s通过完整Polaris第12材料与位置、Idris未知声望/等级3、ATLS36/8scu、LIVE/PTU与全部待核实说明。已导出5张flow/详情截图并查看第12项、152配方和末尾说明。
- 4.5 requirements audit：新增Local Wikelo exchanges，约束本地来源、筛选边界、完整数量/null/0、CN/EN与legacy材料身份、去重且保留原记录、iOS/Desktop双向导航和取消。完整元数据/声望表的新增UI明确适用于iOS/Desktop，Android保留原页面并委托共享规则、补材料说明和生命周期重试。四域SQLite/资产数据未变，无新长期架构取舍，不增ADR。两阶段复审PASS，4.5完成；Windows打包、iOS真机、Android设备运行未验证。

## 2026-11-27 阶段4.6 目录与用户数据组合验收

- 本批没有生产代码变化，只新增Swift组合用例及工作区外的验收脚本 `phase46-index-evidence.py`。应用已未运行时（simctl terminate返回nothing to terminate），先抓只选定普通数据key的hash与目录统计，将专用catalog目录整体rename到保留副本，active路径确实为空再运行。before记录6收藏/15用户BUG、timeranchor及F8preset四键存在，WB快照存在；未输出原值，未读Keychain/私有目录。
- `Phase46CatalogRebuild-20261127-085632-62977.xcresult` 组合UI实跑175.559s、Xcode exit0：收藏BUG、WBcache、timer失败保锚、蓝图1000品质DPS、91k任务、F8saved20/39.8power、Wikelo152、Iron28全可读，冷重启再次读同F8功耗与timeranchor。没有save配装/校准或改favorite；3张截图已导出，查看重建后F8与Iron长详情。
- 初版绝对容器路径比较如实失败，记录保留 `phase46-comparison-initial-path-check-20261127.json`。本轮安装前后data container从CA222...变0870...；当前容器同相对backup处原库inode363779仍与before一致，新active inode445700。脚本改按这一保留原文件的沿袭证据核对逻辑容器，保留containerPathChanged=true而非掩盖失败。最终 `phase46-comparison-20261127.json` 11项全真：active原路径空、原库保留、新库生成、完整性ok、B1589/M1535/S296/C705与2869slots/全部source签名不变；四普通key和WBhash完全相同。before/after派生报告保持原样。
- `phase46-network-failure-20261127.json` runId 80D1F5F5-FAE5-4AE6-9AEC-C530FFAF8E1A：两次startup、11 protocol-failure与11 completion-failure全部NSError-1009，其中ship-image4/timer2/wb-thumbnail5。只证明应用级URLProtocol失败，不是系统级断网。
- 4.6两阶段独立证据复核均PASS；requirements audit：此批只增加组合验收，对外行为未变，不修改稳定需求。普通数据保留结论仅限上述四键与WB，凭据及online-response缓存未做hash比对；其隔离另有既有接口/fixture与操作目录范围证据。本批复用4.5已通过的685项、OSS及Native157+6，不重复未变化领域测试。4.6完成，阶段3/4全部完成；Android设备运行、iOS真机、Windows打包仍未验证。

## 2026-11-27 阶段5.1A 公共传输底座

- 先按namespace/memory jar、流式8MiB、30s/模型60s完整deadline、真实cancel、禁止自动redirect与安全分类错误确认方案，ADR0008记录长期边界。现官方RSI公开能力保持，SCM/full与业务账户代次留5.1B，不把A完成当整个5.1完成。私有包路径/已有配置名仍待用户回复。
- `phase51a-transport-red-20261127.log` 1s缺新API编译RED。实现后最小common1+Desktop5项在 `phase51a-transport-small-green-20261127.log` 6s通过；两真实loopback origin覆盖302不跟随、scope/path/host/reset、声明与chunk超限、403保留、slow总时限/外层timeout/clear与实际连接断开、安全错误分类。完整 `phase51a-transport-green-20261127.log` 23s成功，结果为shared160/Desktop57/Android474=691项，OSS构建通过。
- Native链接 `phase51a-transport-native-link-20261127.log` 11s成功，实际simctl spawn跑client9项全过（`phase51a-first-client-native-20261127.log`），含真实Foundation两项loopback scope/cookie/path/reset、302/stream cap与三种cancel/timeout/clear的socket断开。夹具缺env直接失败；canonical工具 `tools/scoped_transport_fixture.py`，运行实例state在 `phase51a-native-fixture-state-20261127.json`。Apple ephemeral内存隔离与redirect completionHandler(null)语义由实现者按官方主源核对，未使用真实服务/账号。
- 规格复审仍发现P1 Desktop JDK CookieManager的/account前缀扩大到/accounting（发送与snapshot）；P2两端准备请求后才绑定scope，会使prepare期间clear的旧请求加入新代。正在补真实路径与可控prepare交错失败回归，未标A完成，尚未开始quality review。
- 规格缺口真实RED：Desktop `phase51a-path-generation-red-20261127.log` 5s7项2fail；Native实际 `phase51a-path-generation-native-red-20261127.log` 9pass/1fail，prepare清代后target0→1。Foundation原本通过/accounting及跨源302反例。修Desktop PathScopedStore共用RFC段边界，以及两端入口owner捕获/注册复核后，Desktop7项与Native链接GREEN（本轮构建日志记录22m55s），实际Native10全过，spec回审PASS。更新后的完整公开回归命令15s成功，尚有后述质量缺口。
- Quality发现POST包装函数在capture前合并headers，及锁内resume continuation/注册已完成future回调可能令Unconfined调用者与另线程clear互等。新增真实RED：Desktop `phase51a-post-lock-red-20261127.log` 9s9项2fail；Native链接6s，实际 `phase51a-post-lock-native-red-20261127.log` 10pass/2fail，POST target0→2，Unconfined有限等待失败，测试均正常退出。正在统一修复，未以既有GREEN绕过新缺口。
- 用户最新说明暂无另一份完整Xcode；本机现只读挂载的现有Xcode已实际完成上述iOS运行，不再等待另一副本。用户明确私有包路径晚一点给，继续公共传输/公开边界实施，真实包装配保持待输入。

- Quality两P2修复后首次GREEN因commonTest辅助声明跨源集可见性/引用编译失败11s；辅助迁独立测试文件、保持原断言，关闭增量重编 `phase51a-post-lock-green2-20261127.log` 13s通过Desktop9与Native链接，实际 `phase51a-post-lock-native-green-20261127.log` client12全部通过，quality复审PASS。
- 最新完整 `phase51a-final-transport-green-20261127.log` 21s成功：shared160/Desktop60/Android474=694项，0失败/错误/跳过，OSS构建通过。共享领域没有新增Native用例，沿用157已实跑基线；client的12项均为本次实际运行，不把链接当运行。
- iOS `Phase51ScopedTransport-20261127-101237-72145.xcresult` 10.319s通过，安全网络错误/刷新重试与独立WB离线回退均可用；2张截图已导出，已看固定安全错误文案。runId 12FEB0D1-D5D0-4A96-8C1B-AE3A8BEB876D 的派生 `phase51a-network-failure-20261127.json` 有7次protocol离线失败，其中2次对应资讯首刷/重试，5次WB缩略图有对应completion-failure；generic回调不另记completion事件，不冒称7条generic完成事件。
- 5.1A requirements audit：已更新distribution-and-safety的Desktop/iOS HTTP sessions，覆盖namespace/cookie路径、清代、响应限额/完整时限/取消、redirect/TLS与安全错误，ADR0008记录长期决策；可复现loopback工具与说明已随公开源码保留。两阶段最终复审PASS，5.1A完成。B业务账户代次、public disabled/full装配及真实私有包仍未完成；不将A完成标为整个5.1完成。

## 2026-11-27 阶段5.1B1 公共账户与安全存储

- 用户已确认拥有测试账号与获准适配包，明确稍后提供包路径；本批仅公共owner/typed capabilities和安全存储，不查找私人目录或读写`.private`。真实full装配及遗留protected源码的可逆分离仍为B2，不以默认禁用冒称源码/产物已隔离。
- `phase51b-account-red-20261127.log` 为缺API编译RED；实现冻结后的第一轮最小GREEN因PowerShell原始字符串美元符号被Kotlin插值而编译失败4s，日志`phase51b-account-first-green-20261127.log`。修正后`phase51b-account-green-20261127.log`5s通过14个公共账户用例与3个Desktop凭据用例。macOS用独立UUID命名空间实测Keychain迁移、更新、清除；Linuxfail-closed用fake平台，未在Windows运行。
- `phase51b-full-and-native-build-20261127.log`39s完整通过：shared160/Desktop77/Android474=711项，0失败/错误/跳过，OSS与两Native链接通过。实际simctl执行`phase51b-client-native-green-20261127.log`26项和`phase51b-shared-native-green-20261127.log`157项全部通过，其中客户端包含14个账户用例与实际Foundationloopback。
- 规格首审未通过：安全项语义无效仍先删legacy（P1）、Preferences后备读取失败被吞为missing、必要会话字段/UTF8宽松恢复、坏DPAPIBase64误分类READ（3P2）。先补两个回归后，`phase51b-storage-spec-red-20261127.log`2s真实2测试2失败；继续补充其余分类与恢复反例，尚未标记B1完成。
- 首轮iOSUI`Phase51BAccountBoundary-20261127-103516-76385.xcresult`10.343s失败于测试错误调用不存在的“收起键盘”按钮；AX确认公开SCM禁用与RSI输入已显示。只移除测试中该错误操作，保留输入/失败/Tab/旋转断言重跑，未据此改产品。
- 规格四项修复增加严格账户恢复解码，未改遗留协议。`phase51b-corrupt-credential-red-20261127.log`2s真实4测试4失败，Native缺严格字节解码API的RED9s；`phase51b-storage-spec-green-20261127.log`16s通过23项及Native链接，实际Native29项全过。DPAPI Java/.NET的padding差异另以`YQ`先做1项RED2s，再拒绝非规范封装；最终spec复审PASS。一次增量构建common/internal引用失败2s记录在`phase51b-padding-and-full-green-20261127.log`，关闭增量后完整回归32s通过，未扩大生产API可见性。
- 质量首审发现Mac交互命令长值截断（P1）、Windows裸名查找可选中替代进程、账户页无滚动导致重试文字裁切（2P2）。`phase51b-long-session-red-20261127.log`8s真实2项失败，仅独立UUID fixture；Windows路径缺新API的RED1s。Mac改用固定`/usr/bin/osascript`、脚本和值只经stdin直接调用Security.framework，原子Update/缺项Add，读回后才清legacy。`phase51b-jxa-keychain-probe-20261127.json`记录36,012字节独立fixture的add/read/exact/delete成功，不含值；`phase51b-keychain-quality-green-20261127.log`10s通过长值/迁移等10项与Windows路径2项。WindowsDPAPI未在本机运行。
- UI中曾有17.318s/19.780s通过轮次只调用设备旋转、未等待窗口变宽；不作为真实横屏证据。补窗口宽高断言后`phase51b-storage-landscape-red-20261127.log`15.165s失败，AX仍402×874。DEBUG几何记录显示appMask26/rootMask30/scene锁false，方向配置允许横屏；检查系统控制中心没有取得方向锁控件证据，未修改系统设置。正常重启专用模拟器、保留其数据后，实际界面方向通知恢复，不能把原因猜为Compose或方向锁。
- 键盘缩窗时Button语义框仍可报48高/hittable，初版只查框的测试产生假GREEN；截图显示文字消失。加强绘制文字检查后`phase51b-storage-drawn-label-red-20261127.log`10.705s真实失败。账户页改单一LazyColumn，页面作用域保留临时草稿、无密码saveable；键盘稳定后滚动到retry文字并实际点击。仅DEBUG离线模式且合法runUUID开启读取失败fixture，在真实Keychain前失败，不触及用户项。
- 最终`Phase51BScrollableAccounts-20261127-110523-86816.xcresult`2项0失败，35.342s：键盘短视口/绘制文字/点击12.215s，公开disabled/RSI失败/两个入口/真实横屏再回竖屏23.127s。已导出3张截图并目视确认键盘上方完整错误与retry。`phase51b-final-account-geometry-20261127.json` runId FDE92ACB-AB22-4E75-ACD5-0AA993DA6BCD包含真实402×874→874×402→402×874、界面方向1→3→1；早先没有窗口变化的轮次不冒充旋转通过。临时控制中心检查用例已移除。
- 最终公开回归`phase51b-final-reviewed-green-20261127.log`19s成功：shared160/Desktop88/Android474=722项，0失败/错误/跳过，OSS与Native链接通过；实际`phase51b-final-client-native-green-20261127.log`29项0失败。Shared Native157沿用本批初轮实际执行结果，shared源随后未变。spec及quality最终复审均PASS。
- B1 requirements audit：已更新distribution-and-safety的Desktop/iOS account state，覆盖应用级独立会话、失效/写序列、存储故障与legacy迁移、安全平台存储及default unavailable；ADR0009记录长期所有权与平台取舍。B1完成，B2真实包/完整full装配、遗留protected源码可逆隔离仍待用户包路径；不能据此宣称整个5.1、真实登录、Windows运行或iOS真机验收完成。

## 2026-11-27 阶段5.2A 资讯缓存与分页

- 从公开Android列表/图序/摘要/缓存/分页实现及现有fixture核对差异。Android点击卡片实际打开系统浏览器，未提供站内完整详情或挑战成功判据；不把新增阅读器或挑战闭环算作已有等价迁移。
- 直接请求公开站首页和既有列表接口均返回Cloudflare403、HTML标题“Just a moment...”；列表响应派生记录`phase52-public-news-response-20261127.json`仅含状态、类型、长度和标题，无cookie/body。检索工具可见页面不等于本机API可用；真实挑战留C批，不冒称已通过。
- 先新增Shared协议/首页缓存/会话测试，首轮XML实际共22项（含原有2项，最初实现者口报21项已据XML纠正），`phase52a-news-feed-red-20261127.log`3s因缺FeedSession/cache API编译RED后才授权生产。空total0/pages1保留为兼容形式，total0/pages0也合法，不假定被挑战遮挡的服务只采用一种空页约定。
- A批采用后台暂存、owner核代后同步短原子替换，列表与页数完整成功及默认首页安全保存后才发布；请求失败保旧快照并重试精确query/page/reset目标。缓存读取独立，不阻塞网络；迟到读不能覆盖新快照。实现与实际验证尚在进行，未标记A完成。
- Swift DEBUG新增明确“测试夹具·”内容的URLProtocol，未知来源失败不访问网络。所有缓存UI用合法UUID的独立acceptance目录，默认缓存路径不受测试输入影响；准备验证分页/同词搜索/list与count各自失败/Tab与离线重启，不以夹具冒充真实线上成功。
- 首轮最小`phase52a-news-small-green-20261127.log`19s通过Shared新闻22项、Desktop缓存1项及Native main编译；初轮完整与两Native链接`phase52a-news-full-native-green-20261127.log`1m24s成功，后续发现未关闭前未当作A完成。
- 规格首审发现Swift缺/坏缓存UUID会落普通缓存（P1）、迟到缓存返回默认页后取不回、普通HTML误判挑战（2P2）及摘要/图片src空白与Android偏差（P3）。`phase52a-spec-gaps-red-20261127.log`12s Shared24项2真实失败、响应分类helper缺API编译失败。Swift Tools-only driver`Phase52NewsNamespaceRed-20261127-112859-95601.xcresult`7.491s自身通过，但外部配置断言实际RED：namespace=ordinary，0新闻请求、普通缓存不存在，派生`phase52a-news-namespace-red-20261127.json`保留，未让夹具污染普通数据。修后无/坏ID从已验证runUUID派生；两实际配置的外部`phase52a-news-namespace-green-20261127.json`断言均真。Kotlin修复后专项及两Native链接3m48s成功，spec复审PASS。
- 质量首审新增缓存读写无界/Native长度截断拷贝（P1）、长查询撑满固定状态区、既有离线用例定位过时（2P2）。Desktop预算测试`phase52a-desktop-cache-budget-red-20261127.log`12s真实3项2失败；Native夹具先经历Foundation扩展导入编译失败11s/3s，修测试后链接12s成功，实际`phase52a-native-cache-budget-red-20261127.log`33通过/2失败。只用8MiB+1的owned文件，不读取或创建2GiB破坏性样本。两端改为预算内实际流式读取，Native按实际buffer地址/返回值读取；超限标坏缓存，写入在创建暂存前按UTF8预算拒绝并保旧文件。
- `Phase52NewsLongQueryRed-20261127-114258-3270.xcresult`23.373s确认600字符错误文本高480px、列表从AX消失。状态与分页动作移入唯一带稳定key的列表，重复长词省略，原输入完整保留；修后专项Shared25/Desktop6在`phase52a-quality-small-green-20261127.log`11s通过。旧离线用例改为精确完整安全原因，仍实际验独立WB回退。
- `Phase52ReviewedNews-20261127-114855-4984.xcresult`5项0失败：独立缓存离线重启14.794s、缺/坏缓存ID driver9.299s、长词22.756s、分页/Tab/实际宽窄与两类失败重试49.354s、原ScopedNews/WB10.747s。6张截图已导出，目视确认长词结果可读。`phase52a-news-fixture-evidence-20261127.json`按实际请求轨迹检查同词搜索2次、默认页1/2、精确列表与计数重试；三份fixture缓存仍仅默认3条、无临时文件，普通缓存仍不存在。
- 移动状态后复核又发现尾部链接失败提示只在已滚出屏幕的header。`Phase52NewsLinkFailureRed-20261127-115224-6202.xcresult`14.265s真实RED，错误AX位于y=-90.3；改当前视口Snackbar、取消旧等待和迟到结果保护后`Phase52FinalNewsFeedback-20261127-115954-7271.xcresult`中尾项提示/位置保留13.941s及长词23.552s通过。同批分页36.481s失败于测试助手中间光标删词残留y，AX证实产品保留正确旧结果；修trailing blank定位，保留空输入断言。
- 最终定向`Phase52FinalNewsNavigation-20261127-120514-8269.xcresult`48.855s通过。加强为旋转前记录首个可见卡片、窗口变宽后在任何纠正滚动前验证该锚点仍可见；`phase52a-final-navigation-evidence-20261127.json`另查真实874×402、所有请求次数/页码、缓存仍默认3条/无临时文件/普通路径无污染。Snackbar截图已查看。非HTTP失败夹具只证明应用拒绝时的反馈，不等于UIKit系统打开失败回调；真实打开验收仍属B。
- 最终完整冻结源的`phase52a-final-shared-android-green-20261127.log`25s和`phase52a-final-desktop-native-green-20261127.log`22s通过：Shared183/Desktop94/Android474=751项，0失败/错误/跳过，OSS构建通过；实际Shared Native180及客户端Native35全部通过，分别在`phase52a-final-*-native-green-20261127.log`，含两平台预算、Native文件错误分类、账户/transport真实loopback回归。两阶段最终复审PASS。
- A requirements audit：已新增product-behavior的Desktop/iOS news feed，记录提交/重试/取消/缓存预算与兼容/位置/安全错误和实际外链结果；分发与账户隔离沿既有ADR0008/0009，没有新的长期架构选择。A完成。图片/来源正文/详情、真实系统打开和挑战闭环仍为B/C，不把合成成功或接口存在当整个5.2完成；iOS真机、Windows运行和full私有包仍未验。

## 2026-11-27：5.2B1 来源内容模型与安全投影

- 范围仅为共享来源字段、缓存兼容和安全块投影，不将其视作图片或阅读器 UI 完成。ADR0010记录保留原始来源、Compose安全块和固定Ksoup 0.6.0的长期选择；HTML tokenizer实体解码关闭，完整Unicode实体经应用包装解码一次，不将结果再当HTML解析。
- tests-only首次RED：`phase52b1-source-content-red-20261127.log`，3s，缺少来源/投影API的预期编译失败。首次GREEN最小资讯测试24s；`phase52b1-shared-android-native-green-20261127.log`81s，共享194/Android OSS474及OSS构建、Native链接通过；实际共享Native191项通过（`phase52b1-initial-shared-native-green-20261127.log`）。
- 独立规格复审发现数字实体长前导零漏解码、datalist被控件隐式关闭后泄漏隐藏文本。tests-only `phase52b1-review-source-content-red-20261127.log`，2s，39项中两项实际失败；修复后`phase52b1-reviewed-source-content-small-green-20261127.log`3s全过。第二轮发现普通祖先结束后仍隐藏后续正文；`phase52b1-source-scope-red-20261127.log`2s，14项中一项实际失败；按控件创建时的祖先实例限定来源范围，`phase52b1-source-scope-small-green-20261127.log`3s，41项资讯测试全过。控件内后开的同名元素不能提前解除外层隐藏；规格最终复核PASS。
- 桌面取消探针使用实际Default worker入口信号，在8Mi字符的单文本token仍活动时从调用端取消，断言CancellationException且没有发布文档。数次运行记录cancel-to-join约2.6–10.8ms，未设置延迟阈值，也不据此承诺Native或所有主机的取消时限。同步tokenizer在事件边界检查取消，输入总量仍受8Mi UTF-16限制。
- 独立质量复审发现standalone output和noframes也可能误作正文。补充output/noframes/noembed子树、摘要回退和相邻正文测试，`phase52b1-quality-source-red-20261127.log`2s，42项中一项实际失败。质量复审同时指出定时采样的取消用例受调度影响；原始测量源保存在外部evidence/phase52b1-timed-cancellation-observation.kt，必跑套件改用真实Default worker入口握手后取消，不依赖sleep或耗时断言。该用例证明调度边界取消，不宣称token中途可立即中断。
- 最终定向GREEN42项3s（`phase52b1-quality-source-small-green-20261127.log`）；规格、质量独立最终复核均PASS。完整命令`:shared:desktopTest :composeApp:desktopTest :app:testOssDebugUnitTest :app:assembleOssDebug :shared:linkDebugTestIosSimulatorArm64 :composeApp:linkDebugTestIosSimulatorArm64`，`phase52b1-quality-final-regression-native-green-20261127.log`33s成功，共享200/Desktop94/Android OSS474，共768，零失败/错误/跳过。实际simctl执行共享196、client35共231项全过；client复用仍在运行的62357/62358本地socket夹具，日志`phase52b1-final-{shared,client}-native-green-20261127.log`，汇总`phase52b1-regression-evidence-20261127.json`。
- iOS实际`testNewsDefaultCacheSurvivesOfflineRestart`通过15.164s：`Phase52B1SourceCache-20261127-124436-15899.xcresult`。安装后重新取当前容器，独立读取当次UUID隔离缓存，三条记录均有原description和有序空details、原query/fragment链接精确保留、无临时文件，普通缓存仍不存在；证据`phase52b1-source-cache-ui-evidence-20261127.json`。已查看导出的CE10CA46截图，缓存标识、请求失败/重试和此前结果均可见。非空长来源与第九图/重复位置由共享及实际Native领域测试证明；本UI用例不冒称阅读器或图片交互已完成。
- B1 requirements audit：product-behavior新增原来源/缓存兼容、安全投影与取消/预算契约，ADR0010记录长期取舍；公开依赖固定版本经过JVM/Native实际构建与运行。图片网络/解码/轮播/预览、阅读导航和真实系统原文打开留B2/B3，挑战留C。未读取私有包，未改变Android页面，未提交或改动用户原暂存状态；iOS真机与Windows运行未验证。B1完成，继续B2。

## 2026-11-27：5.2B2a 图片二进制与平台解码

- 本子批次仅接内部图片管线，UI、轮播、预览与可见位图预算留B2b。NEWS独立匿名二进制请求复用现有8MiB接收、30s完整时限、无自动重定向和真实取消；来源候选校验HTTPS/host/无userinfo及控制字符，保原地址与签名参数，支持注入来源策略，不虚构生产CDN清单或公网DNS保证。
- 两个全局全链路许可覆盖下载至同步解码真正返回；编码数据8MiB、源单边16384/总像素32Mi、卡片目标384/详情目标2048均独立校验。JRE使用内存输入与ImageIO采样，WebP直接进入Skiko受限目标位图，iOS用ImageIO元数据预判与带方向缩略图、显式sRGB RGBA8预乘转换。无原图全尺寸兜底。编码、源/目标和并发上界不代表RSS保证；库内部暂存、转换副本和渲染器另外占内存。
- tests-only `phase52b2a-news-images-red-20261127.log`1s，缺少新API的预期编译失败；首次13项JVM与Native主源码编译10s通过，Native链接7s。首轮实际Native47通过/1失败：root先前只修改PNG头却沿用不匹配像素，ImageIO先判坏图而非尺寸超限。已改成完整有效的1bit灰度PNG，独立Mac ImageIO读取20000×1/8192²尺寸；有效PNG始终严格断言TooLarge，不放宽其断言。
- 规格复审发现来源策略异常可暴露signedURL、WebP可被已注册ImageIO provider改变路径、GIF只取descriptor丢逻辑画布与偏移；跨loader并发测试也补齐。`phase52b2a-images-review-red-20261127.log`3s，17项中四项实际失败。修复后定向17项及Native链接11s通过，实际Native完整client51项通过（`phase52b2a-reviewed-client-native-20261127.log`），完整Desktop111项10s通过。WebP测试会临时注册优先SPI并在finally移除。
- 来源模式、原RGBA通道/透明度、JPEG EXIF6旋转、GIF首帧、PNG/WebP采样均用合成夹具实际解码；没有取用真实资讯图片。GIF逻辑画布/偏移/帧像素保持；未绘制区域允许ImageIO的透明背景与JRE的声明调色板背景差异，不宣称所有GIF背景逐像素等价。过大GIF若ImageIO先拒元数据可报InvalidImage，JRE必须拒绝逻辑画布而不能返回1×1成功；有效过大PNG仍为TooLarge。
- 质量复审另发现GIF可选元数据复制、离采样网格的首帧未验证像素、以及测试断言失败时NonCancellable门闩未释放。新增有效/损坏离网格GIF、可选注释功能回归；`phase52b2a-quality-gif-red-20261127.log`3s，19项中一项实际失败。并发测试改为finally释放两个门闩、取消所有任务并有界等待。root临时注入必失败断言，唯一用例2.465s退出1并报告一项失败，无超时，finally恢复源哈希相同；证据`phase52b2a-cleanup-failure-injection-evidence-20261127.json`。生产补充ignoreMetadata与始终进行受限首帧读取。
- 最终`:composeApp:desktopTest :composeApp:linkDebugTestIosSimulatorArm64`，`phase52b2a-quality-images-green-20261127.log`18s成功，Desktop全量113项零失败/错误/跳过。实际simctl运行client51项全过（`phase52b2a-final-client-native-green-20261127.log`），包括16项新common图片测试与此前transport/account/cache。最终规格、质量独立复核均PASS。shared与Android生产内容未变，复用B1的共享200/Android OSS474及OSS构建，不重复构建这些未变化模块。
- B2a requirements audit：本批仅增加尚未被页面调用的内部图片管线，现有用户可见行为和账户/分发契约不变，无需新增稳定需求；沿既有ADR0008/0010，没有新的长期架构取舍。未运行图片UI用例，不宣称轮播/预览、真实资讯图片下载、iOS真机或Windows运行已通过。B2a完成，继续B2b。

## 2026-11-27：5.2B2b 可见图片、轮播和独立预览

- 卡片提供0图占位、单图无计数/无自动轮换、多图来源顺序去重前八张及手动切换；预览冻结被点序列与索引，独立于卡片，关闭/跨Tab/窄宽恢复。使用已验证的B2a加载器；32MiB进程级N32已发布引用+在途输出预留在网络许可之前申请，实际输出退款，旧同步解码未退出仍持原预留，离开可见位置取消并拒绝晚到结果。没有新增图片磁盘/LRU缓存，不把这一上界称RSS保证。
- 首次tests-only `phase52b2b-gallery-budget-red-20261127.log`1s缺少新API，初轮11项及Native编译8s通过，完整Desktop124/实际Native62通过。独立规格复审发现后台只改Compose布尔值、旧缓存重复URL占图额、非触摸翻页未同步owner；`phase52b2b-activity-pager-red-20261127.log`1s预期缺少新控制API。同步生命周期/Tab注册、去重与settle仲裁后15项/Native链接10s，实际Native66通过。再补非触摸滚动跨4秒期限的暂停，RED1s（`phase52b2b-pointerless-motion-red-20261127.log`），17项/Native链接GREEN11s，实际Native68通过。自动owner命令保持4s，手指或滚动仍活动时不自动推进，停稳同页也延后8s。
- 质量复审发现每宿主一份32MiB，以及版本化状态记录保留已退款位图。用两个真实owner交叠旧解码、跨clear的旧读快照复现：`phase52b2b-budget-lifetime-red-20261127.log`6s，8项中两项实际失败。改为生产共享预算/测试可注入、普通UI线程像素字段和可观察发布序号，Painter只持slot；19项及Native链接GREEN12s（`phase52b2b-budget-lifetime-green-20261127.log`），实际Native70全过。最终规格、质量独立复核PASS。
- 首轮`Phase52B2bGalleryFirst-20261127-132719-24415.xcresult`：局部失败重试/Tab取消30.090s、多图所点第二张/预览前后/后台43.275s通过；单图旋转24.862s失败，窗口仍portrait且未收到转屏通知。原数据保留重启专用Simulator后，`Phase52B2bGalleryRotation-20261127-133339-25749.xcresult`实际874×402，预览图正常，但关闭后来源卡不可达而失败27.036s。静态与几何核对显示旧列表顶部保留，较矮横屏排除了portrait下方被点卡片，并非据此认定LazyListState丢失。增加当前布局测量后的一次性返回策略：几何相同/来源图可达保持位置，否则按仍存在的文章identity最小定位，原卡片图片索引不随预览改变。
- `Phase52B2bGalleryReturn-20261127-134309-27181.xcresult`两项实际通过：保持News选中、滚出延迟图/停留9s/滚回50.575s；单图Tab/真实横屏/关闭后原图片可点19.546s。同run trace严格检查slow请求[1,2]、首请求取消且未完成、仅第二次完成，列表与页数各一次；`phase52b2b-return-ui-evidence-20261127.json`全部checks通过。此前名为offscreen的首轮用例实际是切Tab，不能替代这条真正滚动证据。DEBUG延迟已从5s调至8s，所有图片均为本地合成颜色/白条PNG，未知origin/path不访问网络。
- 最终`phase52b2b-final-desktop-green-20261127.log`13s，`:composeApp:desktopTest`132项零失败/错误/跳过；实际client Native70全过（`phase52b2b-budget-client-native-green-20261127.log`）。shared/Android生产未变，复用B1的共享200/Android OSS474及OSS构建。最终`Phase52B2bGalleryFinal-20261127-135209-28139.xcresult`五项全过：缓存离线重启14.232s、可见自动轮播与手动延迟21.147s、图片失败/局部重试/Tab取消28.656s、多图预览及后台返回43.710s、搜索/分页事务/跨Tab与真实横屏53.781s。加前述返回与真离屏两项，七项界面验收完成；没有把链接打开保护检查或合成内容当真实资讯成功。
- B2b requirements audit：product-behavior同步图片占位/图序、4s/8s时序、独立预览/返回、匿名URL与平台解码、进程预算/取消/局部重试契约。沿既有ADR0008/0010，无新私有实现或账户能力。已查看green第二图白条PNG及最终自动/重试/返回附件；XCTest应用截图在横屏的裁切不替代实际窗口/可点断言，宽度由geometry和AX窗口核实。未验证真实资讯图片、Windows GUI、iOS真机。B2完成，继续B3阅读页与真实原文打开。

## 2026-11-27：5.2B3a 阅读快照、异步状态与长文索引

- 范围仅为内部阅读owner与安全块的文本范围索引，尚未接页面或系统opener。打开时复制图片/来源片段两个列表中的引用，字符串共享并保持元数据和原链接的大小写、转义、重复参数、fragment。重试使用同一冻结快照；相同ID的新feed记录不替换当前文章，显式新打开才更新。投影和索引在Default，替换/取消/关闭/旧Ready的位置保存均核代，错误只保limit或本地失败状态。
- tests-only `phase52b3a-reader-state-red-20261127.log`4s缺少新API。初轮11项有一项失败16s：测试桩在第三次显式新打开也错误要求首次快照引用。只修测试桩，保留外层断言，分别验证首次失败、同引用重试、新引用/新标题/精确新链接；生产未为测试改语义。`phase52b3a-reader-state-corrected-green-20261127.log`18s、11项与Native链接通过，初轮完整Desktop143/实际Native81通过。
- 索引保原块与UTF-16连续范围，不预复制巨量子串；普通块≤2048保一片，大块约1024且每片≤2048，CRLF/代理对完整，保持空白/重复/尾文、标题层级与全部图片位置（含重复与第九张）。字符锚点按blockKey和offset二分定位，不按相似文本查找。8Mi单段、Unicode/ZWJ/旗帜、超长字素、取消与原快照回归均实际覆盖。
- 质量复审发现ICU随机边界查询在连续regional indicators上反复回扫。root用相同受控观测程序核对固定运行时：第二遍旗帜输入40k/80k/160k/320k UTF-16单元耗时1.26/4.45/16.95/64.46ms，同长ASCII0.15/0.17/0.24/0.38ms。改成只向前的first/next游标、常量lookahead和可取消ASCII快路，新增80,000旗帜连续覆盖/配对/尾文测试；12项及Native链接GREEN21s。相同程序第二遍修正后旗帜0.58/0.61/1.08/2.09ms、ASCII0.18/0.22/0.30/0.39ms。这是本机观察，不设脆弱耗时通过阈值；临时测试源finally删除，原程序/XML/输出保存在外部evidence/phase52b3a-boundary-profile-{before,after}.*。
- 最终`:composeApp:desktopTest`，`phase52b3a-final-desktop-green-20261127.log`13s，144项零失败/错误/跳过，无临时profile类；实际simctl完整client82项全过（`phase52b3a-forward-client-native-green-20261127.log`）。规格、质量最终独立复核均PASS。shared/Android生产未变，复用既有对应回归；没有运行不存在的阅读UI。
- B3a requirements audit：这是尚未被页面调用的内部状态/索引能力，现有可见行为未变，无需更新稳定需求；沿ADR0010，没有新增私有协议或长期架构取舍。打开时引用数组复制仍在UI线程，成本随片段数量增长，极端大量空片段仍可能增加这一成本，不称全部open工作离开主线程。B3a完成，继续B3b阅读界面与真实系统原文验收。

## 2026-11-27 阶段5.2B1 来源内容领域与缓存

- 只读核对确认现模型会丢description与有序detail原串，卡片图只前8去重，Android入口仍仅外部浏览器。B拆分来源模型/安全投影与缓存、图片加载与预览、详情与导航三批；领域存在不能当阅读器UI已完成。
- ADR0010记录保原source、按需投影非执行Compose内容块的长期边界。拟固定Ksoup HTML及entities0.6.0，两正式iOS目标/JVM产物与Apache2已核；上游Kotlin2.1.21，项目2.2.20实际兼容待本项目构建/运行。关闭tokenizer默认实体解码，包装层完整解码Unicode一次、局部处理非法实体，不执行脚本或外部DTD，不把pause当协程取消。
- `phase52b1-source-content-red-20261127.log`3s缺新source/model/projector API编译RED，随后才授权生产。测试锁定raw字符串与顺序、strict optional cache字段/legacy、长尾及重复/第9图、禁用子树、数字emoji/多码位与未知/越界实体、输入/深度/块数限额及已取消入口。运行中单token取消延迟仍待实际测量；当前未声称B1或整个B完成。

## 2026-11-27：5.2B3b 阅读页面、测量锚点与系统原文

- 卡片文字改为打开当前不可变文章快照，不重新获取正文；独立原文动作保原URL。阅读页展示标题、来源元数据与来源正文/来源摘要/空内容类别，保全部安全块及重复、第九张以后的图片。正文与列表预览分别记录来源，返回正文使用打开预览前的位置；图片沿用既有匿名加载、共享位图预算和同步生命周期取消。
- 首次tests-only `phase52b3b-reader-ui-red-20261127.log`3s缺新API，生产授权后`phase52b3b-small-green-20261127.log`17s，27项定向JVM与Native链接通过；实际client89项通过。UTF-16位置使用当前Ready与实际文本宽度/可见行，旧测量不覆盖新布局，用户拖动取消恢复，明确回到header清除旧锚点。
- 规格审查发现末行起点并不一定等于字符串长度，初版裁剪会在非最终分块的换行后多显示空行。真实Compose TextMeasurer tests-only RED2s缺geometry adapter；首轮GREEN尝试4项中一项失败，实测单独CR在固定后端不是硬换行，只修其错误测试假设。后续补VT/FF取得真实运行RED2s、2项1失败，再最小修正。`phase52b3b-all-breaks-green-20261127.log`6s、4项通过，严格对比LF/CRLF/VT/FF/LS/PS及连续空行的分块与整段几何，保最终尾部空行和所有原始UTF-16字符。绘制与锚点共用实际可见行上限。审查的两次早期外部JShell探测自动在根目录生成JVM报告，已确认归属并移到外部`preserved-probe-reports/`，未保留为项目源。
- 质量审查发现现代Foundation会自动转义原链接中的非法字符。新增花括号及三种坏百分号转义后，JVM通过、实际Native `phase52b3b-original-url-native-red-20261127.log`确认89项中一项真实失败。iOS再要求Foundation解析后absoluteString与原字符串逐字一致，保混合大小写、已编码路径、重复参数和fragment。`phase52b3b-reviewed-full-desktop-native-green-20261127.log`21s，完整Desktop153项零失败/错误/跳过；实际`phase52b3b-reviewed-client-native-green-20261127.log`89项全过。规格、质量最终独立复核PASS；shared/Android生产未改。
- 实际原文验证使用独立loopback服务器，只记录受控path/query、不记录headers/body。首轮Safari22.986s通过，UIKit实际true回调、服务器精确`/Case/%2FA?sig=a%2Bb%3D&x=1&x=2`与重复参数、可见fragment目标分别核对。无效fixture scheme只证明应用guard及可见重试，不冒充UIKit false。DEBUG轨迹只记录系统Boolean、生成块key/数值字符范围和测试代号，不记录正文、URL或账户数据。
- 首批正文第九图/重复第十图/Tab/实际宽屏/文末80.300s及摘要/空正文/失败重试29.213s通过。早期后续suite两次设备setter未导致窗口实际变宽，均保留FAIL，不作为应用方向配置已修；保留数据重启Simulator后继续验收。测试还修正了iOS标题AX类型为Other而非StaticText的定位。初轮长文仅覆盖source offset0，进一步加强到段中非零字符锚点；最终89.404s通过，实际source偏移617在窄屏可见617–639、横屏613–647，Tab后仍包含617，header返回后切Tab保持顶部。派生`phase52b3b-final-evidence-20261127.json`已断言这些范围及真实874×402，未只凭整个Text标签包含某句话判断位置。
- B3b requirements audit：product-behavior新增选择快照阅读、完整安全块/失败、真实可见位置、正文预览来源和独立原文结果契约，并将列表预览返回规则限于列表来源。沿ADR0008/0010，无新私有协议或账户装配；`requirements_audit_stop.py --once`通过。B3b完成；5.2C挑战与生产来源闭环继续另验，不据此宣称整个5.2或阶段5完成。

- 最终`Phase52B3bReaderFinal-20261127-150721-47720.xcresult`六项全过：缓存离线14.163s、尾项失败/返回22.832s、图片失败/重试/取消28.745s、正文第9/重复第10图/Tab/实际宽屏/关闭保原第8图/全文文末82.308s、摘要/空正文/无效原文重试28.266s、严格URL校验后的真实Safari原文/fragment/返回22.285s。强字符锚点单独在`Phase52B3bReaderOffsetFinal-20261127-151206-49031.xcresult`89.404s通过。七项唯一用例均有最终生产版本证据；横屏附件用全屏截图导出并目视核对，不修改证据图片。
- 列表返回的旧逐点1pt断言两次实测3pt差异失败，未强制滚动掩盖。最终核对相同首个可见文章、相同517pt视口和相对Y：37.667→40.667pt，仍在同一行内；用例保留≤4pt（且≤四分之一文字行高）的界限、可见性和原末项可达。记录为本机重挂载几何差异，不声称逐物理像素完全一致。六份当次独立缓存均仅默认3条、无tmp，普通缓存不存在；实际系统true与服务器两次受控参数请求匹配，未使用真实账号、生产资讯或外部Cookie。

## 2026-11-27：5.2C1 资讯专属挑战响应标记

- 按[Cloudflare正式检测契约](https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/detect-response/)核对`cf-mitigated: challenge`，仅NEWS作用域派生Boolean；不暴露完整响应头、不引入Cookie桥或认证会话。两端保精确token比较与大小写不敏感的HTTP头名称，二进制转文本保留该标志。新闻解析在HTTP状态/正文解析前报告Verification；无标记的普通403/503、维护HTML和既有HTML脚本证据行为保持。
- tests-only `phase52c1-challenge-signal-red-20261127.log`6s，两平台编译均只缺新字段/参数。生产后`phase52c1-challenge-signal-small-green-20261127.log`17s，14项定向JVM与Native链接通过；`phase52c1-full-desktop-green-20261127.log`11s，完整Desktop156零失败/错误/跳过。实际`phase52c1-client-native-green-20261127.log`92项全过，含真实Foundation loopback的相同503 HTML、有/无/无关marker、所有非NEWS作用域false、NEWS拒绝Set-Cookie及binary→text标志。
- 受控socket夹具扩展后重启为54545/54546，仍只监听loopback、不记录请求头或正文。旧62357服务正常停止并保存其计数，不把旧端口继续传给Native。新状态`phase52c1-native-fixture-state-20261127.json`，当前服务继续供后续Native回归使用。
- `Phase52C1ChallengeClassification-20261127-152654-51673.xcresult`16.653s通过，两个同体503按有无标记显示网页验证/HTTP503且均保旧列表，截图已查看。独立轨迹断言default list/info各1、marked list2（手动重试）、ordinary list1、无失败后的info请求；仅看旧错误仍存在不能证明新请求，此处由实际计数另外核对。隔离缓存仍默认3条、无tmp、普通路径不存在；`phase52c1-classification-evidence-20261127.json`记录断言。
- 规格、质量独立复核PASS。requirements audit：product-behavior记录显式标记优先于状态/解析及marked503与ordinary503差异，既有账户/匿名来源边界沿ADR0008，无新长期架构选择；审计Hook通过。C1完成，C2精确旧动作保护、C3独立WK与真实生产挑战闭环仍待验；没有宣称验证完成、iOS真机或Windows GUI已验。

## 2026-11-27：5.2C2 挑战失败实例的精确重试

- 新入口仅接受Verification且与当前失败引用相同的对象，复用既有submit的父scope检查和启动前同步清failure，保留通用retry及全部缓存/分页行为。失败字段相等不等于同一次尝试；两次失败之间虽有loading转换，慢StateFlow/Compose收集者可能跳过它，C3显式打开时仍须读取并核对当前实例。
- 四项测试先行；`phase52c2-current-failure-red-20261127.log`1s缺新入口及后继类型推断错误。生产最小实现后`phase52c2-current-failure-small-green-20261127.log`8s，定向会话测试及Shared Native链接通过；`phase52c2-full-shared-green-20261127.log`2s完整Shared204零失败/错误/跳过，实际`phase52c2-shared-native-green-20261127.log`200项全过。
- 测试覆盖同query/page值相等的新旧失败实例、旧对象零请求、当前对象双击一次、编辑输入不改变原续页、默认缓存不被追加覆盖、PAGE_INFO挑战重取原查询列表和页数、HTTP403/Timeout仍用通用重试、父scope取消后原状态与缓存保留。异步窗口使用CompletableDeferred，不依赖耗时阈值。
- 规格、质量独立复核PASS。C2 requirements audit：新增入口尚无UI调用，既有对外行为不变，无需新增稳定需求或ADR；验证页的取消/切Tab/新请求展示代失效属于后续C3。没有运行不存在的C2页面，也不以内部保护代表真实验证成功。

## 2026-11-27：5.2C3a 验证尝试与精确来源策略

- 六个新文件仅提供内部状态、生产/验收来源策略与两端URL解析，不接UI或WebKit。显式打开时重读当前失败并按显示值核对，再冻结实际实例，解决相同字段F1/F2在StateFlow/Compose中可能合并的情形。Opaque尝试身份、当前失败引用和父scope共同保护状态回执；取消、加载完成等不发请求，当前重试先消费尝试再调用C2。
- 来源策略生产仅HTTPS news.citizenwiki.cn有效443，验收仅显式指定的http127.0.0.1端口，不并入生产来源。两端用JDK URI/Foundation NSURLComponents解析，拒绝用户信息、编码host/尾点/伪后缀、错误scheme/port、控制/空白/反斜杠与port溢出。验收配置当前还没有宿主入口，不接受用户任意URL。
- tests-only `phase52c3a-verification-owner-red-20261127.log`11s缺新类型。生产后`phase52c3a-verification-owner-small-green-20261127.log`14s，11项定向与Native链接通过；`phase52c3a-full-desktop-green-20261127.log`14s完整Desktop167零失败/错误/跳过，实际`phase52c3a-client-native-green-20261127.log`103项全过，含真实两端来源策略与当前54545 transport回归。
- 规格、质量独立复核PASS。C3a requirements audit：没有运行时调用点，用户可见行为保持，无需更新稳定需求。实际网页资源寿命、Tab/新请求同步失效、父组合清理、Native导航/下载策略与桌面真实打开属于C3b，不声称已实现。源码核对确认shell现有SectionContent/NewsPage为单一调用路径，720dp本身不构成整页重挂载；后续旋转证据不冒充已发生重挂载。

## 2026-11-27：5.2C3b 独立验证页、平台资源与真实WK受控验收

- 只有Verification失败在首页/分页处显示明确入口；原失败实例与一次打开共同约束回执和手动重试。应用级owner持有每次打开的资源，取消/替换/四种显式feed动作/切Tab/宿主销毁先失效再关闭；同次重复挂载不再分配浏览器。iOS用新nonPersistentDataStore，分离Kotlin资源与强持有NSObject委托，容器只挂载已有WK；正常TLS和顶层精确来源、newwindow/download/attachment策略独立于正常子框架。桌面只通过一次系统打开及其回执，不声称已运行实际桌面浏览器。
- tests-only资源/生命周期RED `phase52c3b-verification-surface-red-20261127.log`5s缺接口与四动作wrapper。初次Native编译6s失败于混合Kotlin接口和ObjC父类，拆持有者/委托后`phase52c3b-verification-surface-interop-green-20261127.log`13s、15项与Native链接通过。实际初轮Native107项通过。
- 真WK首轮missing配置14.373s通过；配置有效用例27.151s实际FAIL，页面已可见、server已收到start/frame，但AX仅空Other。按固定Compose1.8.2源码修正本地交互包装的空accessible-leaf，显式暴露WK子树；未添加ATS例外。原测试仍要求真实WebView和HTML控件，重跑首页手动恢复17.718s、被动加载/取消/重开/同次next/切Tab24.503s通过。未据此声称跑过VoiceOver。
- 质量审查P2指出策略allow不等于新文档开始，fragment可一直Loading，且旧WKNavigation可覆盖新状态；另指出策略测试复用旧Blocked、滚动只向下。补3项导航状态测试RED4s缺tracker，真fragment `Phase52C3bFragmentRed-20261127-162149-65695.xcresult`19.786s到达目标但Loaded缺失。每个策略动作改独立新尝试，先Loaded且无Blocked，再核本次结果，滚动支持两向。
- 初tracker30s GREEN后真WK首文档仍Loading，两项31.189s/25.180s实际失败。原生回调诊断实测finish nonnull=true、Kotlin引用ref=false、ObjC对象objc=true；说明不能把跨回调的Kotlin包装引用当原生导航身份。common保默认引用匹配，iOS改WKNavigation.isEqual；22s、18项与Native链接通过。仅真实provisional start显示Loading，终态按当前导航匹配，旧/重复终态与策略取消受保护。诊断仅DEBUG/合法UUID验收宿主安装，固定阶段和3个Boolean，无URL、地址、Cookie、输入或正文。
- 最终`phase52c3b-final-public-regression-green-20261127.log`19s：Shared204/Desktop174/Android OSS474合852项零失败/错误/跳过及OSS APK构建通过；实际`phase52c3b-final-{shared,client}-native-green-20261127.log`200+110合310项全过，client使用54545真实socket夹具。规格、质量最终独立复审PASS。
- 最终六项真WK交互：`Phase52C3bNativeIdentity-20261127-163523-72774.xcresult`策略/原续页71.483s、同页fragment17.293s；`Phase52C3bVerificationFinal-20261127-164238-73953.xcresult`真横竖屏保输入24.040s、默认页手动恢复/缓存17.006s、无配置拒绝联网13.050s、被动页面/取消/重开/同次导航/切Tab24.042s。宽屏全屏截图和策略截图已查看。旋转证明现有组合下的浏览器连续性，不冒充强制重挂载的实测。
- 派生`phase52c3b-final-evidence-20261127.json`逐条断言：旋转仅start1/frame1；同次next带合成会话Cookie、新尝试start均无Cookie；取消/切Tab无额外feed POST；分页仍1/2/2且info仅1；五项策略各有新Blocked，服务端仅attachment1/redirect1，external/newwindow/download属性零目标请求，本次观察不承诺所有重定向目标绝无请求。默认重试list2/info1并更新默认缓存；六份独立缓存各3条、无tmp、普通路径不存在。
- C3b requirements audit：product-behavior记录显式尝试/释放/原请求重试、非持久浏览器/顶层策略与状态边界，ADR0011补足长期浏览器会话选择，0010链接。Hook通过，保OSS/full与账户独立。C3b实现及受控验收完成，生产Cloudflare挑战闭环、实际Desktop浏览器、Windows GUI、iOS真机、私有full装配仍未验；不据此关闭整个5.2或阶段5。

## 2026-11-27：5.4A 公开RSI机库响应与完整刷新

- 本批仅修改共享公开机库解析、Official RSI的inventoryPage及跨平台账户owner的refreshInventory，不改登录/验证码/SCM/安全存储/传输/UI，不访问真实账号或私有目录。HTTP200的真实Access Denied信号报告来源拒绝并建议检查网络、VPN、代理和私有DNS；非2xx保安全HTTP状态，未知正文不伪装空库存。解析使用已有Ksoup，忽略注释和非活动内容；明确pledge字段或操作行缺ID时整页失败，普通布局行可跳过，保不透明ID及物品字段。
- 刷新只在明确hasMore=false时发布整个替换结果；页N失败、仍有后页但无新增ID、30页上限仍未终止均保原完整内存库存与登录态，不清会话或写凭据，重试从第一页开始。可信服务的empty+hasMore=false仍可发布空库存；目前没有真实空机库/末尾空页的肯定样本，未将My Hangar空容器反例升级为成功判据。
- tests-only编译RED `phase54a-tests-only-red-20261127.log`7s；补最小接口后实际行为RED：`phase54a-behavior-red-20261127.log`4s，共享6项中4失败；`phase54a-owner-behavior-red-20261127.log`1s，owner20项中3失败。初修`phase54a-small-green-20261127.log`40s通过，共享209/owner20及Native链接；实际Native共享205/client114全过，分别记录于`phase54a-{shared,client}-native-green-20261127.log`。
- 规格复核发现操作行无ID被静默跳过和query-only Next被忽略；`phase54a-spec-regressions-red-20261127.log`3s、8项中2失败后修正。质量复核进一步发现同目录/点相对Next被忽略、错误相对路径被当终点，以及现有Android样本的可见保险文本丢失；`phase54a-quality-regressions-red-20261127.log`3s、11项中3失败后修正。相对引用按固定请求路径`/en/account/pledges`合并目录与字面dot-segments，不把百分号编码或空路径段重写成有效路径；语义核对[RFC3986 5.2](https://www.rfc-editor.org/rfc/rfc3986.html#section-5.2)，不改变实际请求地址或跟随跳转。
- 可见保险扩展另捕获Multi-Tool中的lti误命中，`phase54a-insurance-token-red-20261127.log`5s、12项中1失败；完整词匹配后`phase54a-insurance-token-green-20261127.log`8s、12项通过，期限保险和独立LTI均有回归。所有实际RED的失败名汇总于`phase54a-behavior-red-evidence-20261127.json`。最终规格、质量独立复核均PASS。
- 最终`phase54a-reviewed-final-green-20261127.log`2m通过：Shared215/Desktop178/Android OSS474合867项零失败/错误/跳过、OSS APK及两个Native测试链接通过。实际专用Simulator执行`phase54a-reviewed-{shared,client}-native-green-20261127.log`，Shared211/client114合325项全过；client继续使用54545真实Foundation夹具。派生`phase54a-final-evidence-20261127.json`保留统计和未验项目。本批没有UI改动，也没有以领域测试代替实际登录界面验收。
- 5.4A requirements audit：account-diagnostics补全跨平台完整刷新、无效正文/缺ID拒绝和保库存/登录态/安全错误契约；沿既有ADR0008/0009，无新长期架构决定。5.4A完成，后续受控登录/验证码/二步验证/恢复/库存/退出须先隔离验收凭据存储，再验证真实界面。真实账号、真实空机库格式、生产挑战、iOS真机、Windows运行与私有full装配仍未验，不关闭整个5.4或阶段5。

## 2026-11-27：5.4B1 iOS受控验收凭据隔离

- 普通nil配置仍使用原RSI/SCM Keychain服务名；验收严格校验UUID并规范为小写后派生两个独立服务。六个legacy读写删入口和IosCredentialStore均经过相同映射；非法非nil配置在Security调用前失败，不回退普通服务。DEBUG宿主只在既有合法模式和runUUID下、ContentView创建前安装，默认使用runUUID，可显式提供另一个合法UUID做重启恢复，非法值转固定无效标记，不记录原输入。
- 五项Native测试先行，`phase54b1-credential-namespace-red-20261127.log`2s为缺少新API的预期编译RED，`phase54b1-credential-namespace-green-20261127.log`16s链接通过。实际bare executable为118通过/1失败，Keychain返回`-34018`，保留于`phase54b1-client-native-green-20261127.log`（文件名不代表通过）。[Apple定义](https://developer.apple.com/documentation/security/errsecmissingentitlement)为缺少必要entitlement；未跳过、放宽或伪造这项断言。
- 手工加入iOS拼写application-identifier的ad-hoc/开发签名宿主均被本机AMFI拒绝，主机诊断记录明确restricted entitlements。空权限宿主可启动但Keychain仍失败；使用已有Apple Development身份和宿主适用的`com.apple.application-identifier`后实际119项全过。没有导出密钥、请求新profile或关闭安全策略。测试仅写两个新UUID内的固定合成值，写入和finally清理之前都核对精确隔离服务；同UUID重开、跨UUID/账户、清一个保另一个及清理均实际通过。
- 新增`tools/run_ios_native_acceptance.py`封装这个独立测试app；从签名元数据读取实际TeamIdentifier（不是证书显示名括号中的标识），安装前验证精确权限，只接受loopback fixture。规格复核发现仅要求positive pass会把不完整suite误报成功，6项工具测试实际RED4失败后改为显式119个不同的锚定Passed记录、指定Keychain用例、零Failed、完成标记和launch0共同成立；`phase54b1-native-result-gate-{red,green}-20261127.log`保留证据。实际最终helper目录`/Users/hurtblack/Library/Caches/SCMobiGlasMigration/20261127/evidence/Phase54B1SignedNativeFinal/`，result.json及native-tests.log为119/119、零失败、Keychain true、完成。不能只凭simctl console退出0判断测试通过。
- `Phase54B1CredentialIsolation-20261127-173653-86510.xcresult`三项实际通过：短视口安全存储重试13.362s、非法验收配置安全失败6.129s、公开登录失败/跨入口/Tab/真实横屏24.758s。非法配置截图已查看。`phase54b1-ui-host-evidence-20261127.json`核对两次普通验收namespace=各自runUUID、一次constant-invalid及实际874×402；Xcode的Simulated.xcent应用标识已解析并嵌入主Mach-O，其代码签名本身为空权限，不把它误写成开发身份签名。外部SimulatorAcceptance.xcconfig仅为本机验收配置，不改项目发布签名。
- 最终规格、质量独立复核均PASS，含执行说明和结果门禁。5.4B1 requirements audit：仅增加受控验收隔离与工具，普通账号行为和服务名保持，无需新增稳定需求或ADR；沿ADR0009。Shared/Android/Desktop代码未变，复用5.4A的867项JVM和OSS构建，不重复无关构建。B1完成；合成RSI登录/验证码/二步验证/恢复/库存/退出由B2继续，真实账号、生产挑战、真机及Windows运行仍未验。

## 2026-11-27：5.4B2 RSI合成服务与真实UIKit闭环

- 新DEBUG Swift URLProtocol只在offline+合法runUUID+合法B1凭据UUID+明确场景下启用；四处Xcode引用注册新文件。真实Official RSI适配器、共享协议/解析、账户owner和Keychain照常执行，但所有HTTP(S)均被截获，已知官方HTTPS路由得到明确标注的合成数据，其他请求本地失败。只记录固定阶段/计数，不记录输入、URL、头、Cookie值或请求正文。没有新增Kotlin生产行为或私有服务。
- 首个tests-only `Phase54B2FixtureRed-20261127-174752-88890.xcresult`19.806s按预期失败：有效隔离空间可读，尚未实现的夹具使登录仍离线失败、无法进入图片验证码。实现后`Phase54B2AccountFirst-20261127-175257-89754.xcresult`三项全过：取消29.251s、完整登录/库存/恢复/退出65.099s、验证码换图14.083s。合成图片/验证码不代表真实上游挑战通过。
- 规格复核补强三处：延迟回调与stop统一到可重入串行执行器，NSLock不包客户端调用；换图不再只等待既有提示，改比较真实图像元素CGImage像素、相同显示尺寸并保留前后附件；退出/取消后的冷启动同时确认未登录、邮箱和登录按钮存在、无读取失败及无存储重试入口。`Phase54B2AccountReviewed-20261127-175808-90730.xcresult`三项全过：取消28.582s、完整流程65.326s、真实换图12.490s。延迟提前取消经过实际UIKit，截止点的串行化由源码复核，不声称另跑过任意线程交错压力测试。
- `phase54b2-reviewed-cohort-evidence-20261127.json`对六次进程逐条断言：完整流程signIn[1,2]/captcha[1]/code[1]/机库[101,102,201,202,301,302]；第二页拒绝保A库存，重试从301开始后才发布C库存；同UUID冷启动只有库存[101,102]、零重新登录；退出后冷启动零请求；延迟登录只有一次开始和一次取消，重启零请求；独立换图run为captcha[1,2]且未认证。各次namespace均等于本用例指定UUID，无未知/坏形状请求。实际874×402截图已查看。
- 图像附件经原始ImageIO解码（未编辑），显示尺寸均1014×300，首张红色一条/次张绿色两条，像素SHA256不同；`phase54b2-captcha-pixels-evidence-20261127.json`保留尺寸与摘要。不是仅比较提示文本、PNG元数据或图片ID。
- 质量复核发现无效凭据空间仍可启用响应夹具。`Phase54B2InvalidIsolationRed-20261127-180138-91380.xcresult`18.648s实际失败后补UUID启用门槛；`Phase54B2IsolationFinal-20261127-180415-91766.xcresult`无效空间13.410s、有效换图13.882s均通过。`phase54b2-final-isolation-evidence-20261127.json`断言无效空间零RSI夹具响应、仅一次离线-1009，有效空间仍signin[1]/captcha[1,2]。此一条件未改序列化夹具、owner或库存逻辑；完整流程与取消复用上一受控cohort的相同实现证据。
- 最终规格、质量独立复核均PASS。5.4B2 requirements audit：只新增DEBUG验收服务、测试及项目文件注册，普通宿主与稳定账号行为保持，无需新增稳定需求或ADR。复用B1实际119项Native、工具6项和A的867项JVM/OSS构建，不重复无关模块。B2完成；5.4C真实账号/验证码/二步验证、上游空机库/会话有效性，5.2生产资讯挑战及私有full装配仍未验，不能据此关闭阶段5。

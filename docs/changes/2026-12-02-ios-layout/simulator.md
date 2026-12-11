# iOS 模拟器布局回归

独立验收只操作 iPhone SE 模拟器 `C513E83E-7A48-460F-B043-7ECDB7644A8B`，默认 375×667 pt；未使用真机。执行入口为 `zsh ~/Library/Caches/SCMobiGlasParity/20261202/layout/sim-test.zsh <label> <selector...>`。下表 selector 均为 `SCMobiGlasUITests/BugPilotTests/` 下真实测试名。SCM/RSI 使用 DEBUG 隔离 fixture 与独立 UUID；业务操作均保留预览、取消和最终确认，未访问真实账户。

证据根目录：`~/Library/Caches/SCMobiGlasParity/20261202/layout/`。每个 label 对应 `.log` 和 `.xcresult`；以下按每项最新有效执行选择，不把旧失败轮算作通过。

## Latest selector

| 范围 | selector | 最新有效证据 | 结果 |
|---|---|---|---|
| 375pt单列/8pt间距/个人头卡与登录机库/Guide主操作和返回 | `testParityCompactQueryRowsAndAccountIdentity` | `se-final-reference-verified` | 通过，20.179s |
| 三状态齐行/第三工具首屏/来源详情/刷新错误/角色修复官方安全交接 | `testParityPublicToolsOfflineStatusAndOfficialRepairHandoff` | `se-tools-settled-card` | 通过，15.403s |
| 蓝图品质计算/详情/返回恢复 | `testBlueprintQualityCalculationsAndNavigationRestore` | `se-layout-final` | 通过，76.108s |
| 任务合法性/星系/派系筛选与返回恢复 | `testMissionFiltersAndNavigationRestore` | `se-layout-final` | 通过，58.896s |
| 矿物稀有度/地点/导航恢复 | `testMineralRarityLocationsAndNavigationRestore` | `se-layout-round2` | 通过，58.136s |
| Wikelo 材料链接/筛选恢复 | `testWikeloMaterialLinksAndFilterRestore` | `se-layout-round2` | 通过，56.679s |
| 配装存储展开/导入预览取消/未知历史/空配置/重启恢复 | `testShipPresetImportPreviewAndEmptyRecovery` | `se-layout-round2` | 通过，259.094s |
| 资讯摘要/空正文/原文打开失败 | `testNewsReaderSummaryEmptyAndOriginalFailure` | `se-layout-round2` | 通过，26.211s |
| 资讯缩略单图预览/跨 tab/横屏/关闭回原卡 | `testNewsGallerySinglePreviewTabAndRotationRestore` | `se-rotation-after-reboot` | 通过，27.056s |
| 全局飞船搜索/详情旋转/返回后重新显式进入列表 | `testParityGlobalShipDetailRotationAndFreshExplicitEntry` | `se-rotation-after-reboot` | 通过，29.993s |
| 四 tab 导航 | `testParityCompactNavigationRoundTrip` | `se-layout-final` | 通过，14.204s |
| RSI 两步登录/公民资料/独立机库详情/精确金额/取消融解 | `testParityRsiProfileImagesDetailsAndAssetCancel` | `se-layout-round2` | 通过，115.820s |
| 市场匿名查看/本人挂单变更确认 | `testParityBusinessMarketAnonymousReadAndConfirmedOwnOrderChange` | `se-layout-round2` | 通过，49.201s |
| 仓库精确 Long 数量/取消后确认/刷新核对 | `testParityBusinessWarehouseExactQuantityCancelAndConfirm` | `se-layout-round2` | 通过，56.023s |
| 交易确认/精确金额/消息发送与恢复 | `testParityBusinessTransactionsAndMessagesUseActualFixtureReceipts` | `se-layout-round2` | 通过，135.467s |
| 隐私政策 H2/完整尾文、英文免责声明正文、实际系统分享 | `testParityLegalDocumentsAndDiagnosticShare` | `se-orientation-probe2` | 通过，102.105s |
| accessibility-extra-large 工具/角色修复/查询/飞船搜索/个人头卡/登录/机库 | `testParityLargeTypeToolRepairAndQueryReachability` | `se-layout-large-type` | 通过，21.890s |

默认字号最终参考图见 `se-reference-screens/`；大字号截图与横屏证据见下方。

## 真实失败与测试适配

- `se-layout-round1` 未进入测试：产品 `tools_planet_horizon` 资源引用未解析。主代理修复资源后重新编译。
- `se-layout-round2` 12项9通过，3失败：旧蓝图 helper 用屏高17%推算顶部，任务筛选摘要旧在按钮内，状态详情直接读取旧 AX 快照。分别改为真实固定返回行边界、独立摘要文本、等待详情存在；三项在 `se-layout-final` 全部通过。
- 法律 H2 使用 heading 语义后 AX 类型是 `Other`；旧 `staticTexts` 查找失败。改为全类型精确 label 后，`se-orientation-probe2` 确认 H2、正文尾段及分享完整通过。没有把宿主页头当作正文加载证据。
- 一次方向诊断构建被测试适配中不存在的 `lastMatch` API 阻挡；已改合法下标定位，未计作测试执行。

## SE 方向运行时排查

`se-layout-final` 与 `se-layout-android-reference` 的两项原旋转断言真实失败：请求 landscapeLeft/right 后 app、window 和原生截图仍为375×667。独立 `se-orientation-probe2` 仅采证，不把该诊断用例的 pass 当横屏验收。native 日志当时 `orientation=1;locked=false;window=375x667;appMask=26;rootMask=30;topMask=30`。

本机裁剪 Xcode 不含 `Contents/Developer/Applications/Simulator.app`；`simctl io` 也没有 orientation 操作，未使用 screenConfig 假造横屏。仅对专用 SE 执行 `shutdown`、`boot`、`bootstatus -b`，未 erase。之后 `se-rotation-after-reboot` 两个原测试在原横屏断言下均通过。`se-native-geometry.json` 记录两 run 从 `orientation=1;window=375x667` 到 `orientation=3;window=667x375` 再返回竖屏。

横屏改用 `XCUIScreen.main.screenshot()` 避免 app 截图的竖画布裁切。`se-rotation-screens/` 导出原生截图：raw raster750×1334带方向元数据，按方向呈现完整1334×750横屏。以 native window bounds 和实际呈现共同判断，不用 raw raster 尺寸单独宣称旋转。

## 大字号

先读回原值 `large`，设置并读回 `accessibility-extra-large` 后执行独立可达路径。`se-layout-large-type` 通过，导出7张截图到 `se-large-type-screens/`。工具错误可见、角色修复主操作可点、查询单列条目可点进入飞船搜索、个人头卡/展开RSI邮箱/收起后独立机库均可达。大字号没有套用默认字号齐行/第三项完整首屏断言。执行后恢复并读回 `large`。

## 最终默认字号补跑与收口

- `se-final-reference-verified` 中单列/8pt间距/头卡/登录机库/Guide进出通过20.179s，截图导出 `se-reference-screens/`。该轮工具因滚动后首次触摸被惯性消费而未进入角色页，故不计工具通过。
- `se-tools-final-card` 改整按钮单次中心press仍失败；截图明确角色卡完全可见，button `(12,396,351,80)` 在网格 `(12,208,351,344)` 内，未使用预组合离屏节点作为可点证据。
- 在相同整按钮点击前增加0.5s滚动稳定等待（与业务helper一致），`se-tools-settled-card` 单次press通过15.403s。保留完整来源说明/错误、默认齐行与第三工具、真实Safari打开/返回后尚未提交断言；不重试点击。点击前原生截图保留在bundle。
- `se-layout-android-reference` 的日志虽有单列和工具通过，但其失败轮结果打包受后续SE重启影响，未将该轮作为最终有效bundle来源。
- 临时 `testParitySimulatorOrientationDiagnostics` 已从普通suite移除；本机备份 `OrientationDiagnostics.swift.txt`，原诊断日志/xcresult保留。永久横屏、单列、大字号和所有安全确认断言保留。
- 最终再次读取SE `content_size` 为原值 `large`。测试改动不改变产品行为；本文件是验收证据，不代替长期requirements。

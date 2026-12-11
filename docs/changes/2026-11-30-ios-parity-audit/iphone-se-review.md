# iPhone SE 图片与页面复验

2026-12-02，目标设备为 iPhone SE（iPhone12,8）。任务依次检查每日 WB 排版、主导航动效、图片和 Android 已启用页面。以下用例名称均来自 `iosApp/SCMobiGlasUITests/BugPilotTests.swift`，运行结果须另附对应设备、结果包或截图。旧模拟器用例可用于回归对照。

## 两项视觉问题

| 项目 | Android 参照与旧版差异 | 复验方法 |
|---|---|---|
| 每日 WB | `fragment_wb.xml` 及 `WbFragment.buildItemView`。标题与刷新同排，来源和更新时间合并，搜索后直接显示列表。每行是 96×54 缩略图、名称、折扣价和划线原价，可选商品链接。旧 iOS 逐行显示操作、三条状态、两级价格及两颗文字按钮。 | 记录 SE 竖屏实际卡片数、首项到末项的可见范围与名称/价格的可读性。输入查询、键盘收起、无结果、局部重试、返回和跨 Tab 恢复分别操作。仅卡片主动作打开升级链接，商品入口单独打开商品；图片重试留在当前卡片。保持已有精确金额、折扣和来源能力。 |
| 主导航 | Android `MainActivity` 调用 `MobiGlasBottomBar.kt`，底栏有整体透视、图标绕底边起立、弹簧升降、缩放、框线形变与发光；旧 iOS 截图显示普通 Material 选中胶囊和单字图标。 | 录制「工具 → 资讯 → 查询 → 工具」与快速反向切换，检查过渡中间帧、前一项回落和选中项最终位置。四个入口均可点击，读屏有完整标签和选中状态。检查横竖屏切换后返回、已有搜索状态及内容末端可滚动。 |

## 图片

| 场景 | 可运行的用例或入口 | 证据要求 |
|---|---|---|
| WB 缩略图 | `testParityWbLocalImageRetryAndBackgroundRestore` 配置隔离的 RSI 夹具。另从普通工具页进入每日 WB 等待实际图片。 | 分开记录受控首次失败、局部重试成功、前后台恢复和实际来源成功或错误。错误不挤压价格，滚动时仍能阅读下一项。 |
| 飞船详情 | `testParityRealShipImageWithIsolatedAccountStorage` 使用真实网络。 | 100i 图像控件和实际像素。该用例证明该船对应的一张图，在没有上游响应记录时不能推断首选域或备用域命中。 |
| 资讯列表、正文、预览 | `testNewsGalleryImageFailureRetryAndOffscreenCancellation`、`testNewsGallerySecondImagePreviewAndBackgroundPause`、`testNewsReaderAllImagesPreviewAndFullTail` 使用资讯夹具；另用正常启动的资讯页。 | 验证失败重试、离页取消、前后台、预览页码和返回同一位置。真实资讯另记录当次可见的文章、网络状态以及实际可见图片；被页面挑战阻塞时保留证据。 |
| 头像、机库、验证码 | `testParityRsiProfileImagesDetailsAndAssetCancel`、`testRsiFixtureRequiresCaptchaBeforeAuthentication`。 | 记录真机夹具及图片的实际显示；账户隔离、内容和确认动作同时成立。普通账户实际图片仍需用户自己的登录。 |

## Android 页面与操作

| 范围 | 真机可执行检查 |
|---|---|
| Q01–Q03 搜索与导航 | `testParityGlobalEntityRouteAndRecentSearchRestart`、`testParityMaterialHitOpensMaterialBrowser`、`testParityGlobalShipDetailRotationAndFreshExplicitEntry`。验证实体去向、返回原词与重复进入。 |
| T01–T03 工具 | `testParityPublicToolsOfflineStatusAndOfficialRepairHandoff`，正常启动对照真实状态；计时与系统通知写入宜在独立测试容器运行。 |
| P01–P04、R01–R04 个人、机库 | 法律入口与系统分享见 `testParityLegalDocumentsAndDiagnosticShare`；隔离账户的详情、金额、动作取消及缓存见 RSI 夹具。正常安装只核对可达界面及版本，不自动对真实资产执行操作。 |
| L01–L03 本地内容 | `testBlueprintQualityCalculationsAndNavigationRestore`、`testMissionAllBlueprintRewardsAndReturnPosition`、`testMineralRarityLocationsAndNavigationRestore`、`testShipMiningModulesAndUnavailableLoadout`、`testWikeloMaterialLinksAndFilterRestore`、`testEmptySearchAndHardwareFilter`。提交、收藏、校准、预设写入类测试先确保使用独立存储。 |
| C01–C06 账户、目录、市场、仓库、交易、消息 | 普通安装验证公开入口和供应方不可用提示。受控 `testParityBusiness…` 系列验证可注入服务，另以 `testParityCatalogThreeResultsLandscapeAndMatchedMineralSupplementRestore` 检查线上目录命中。真实服务仍依赖 full 私有装配与账户。 |
| A01–A02 MobiGuide | `testParityGuideLocalToolsHistoryAndTabRestore` / `testParityBusinessGuideModelProposalNeedsTwoUserActions`。分别标识本地工具与受控模型；真实模型需用户提供。 |

## 首次运行证据

- 修复前 `pre-fix-app.png` 是设备启动后的工具首页，可见旧底栏和 WB 入口。该图没有打开 WB，也没有记录动画过程。
- `baseline-images.xcresult` / `baseline-images.log` 显示免费开发团队的三个设备应用名额已用完，无法安装额外 UI 测试 Runner；本次实际执行用例数为零。只有跑在此物理设备上的结果才计入本轮真机验收。
- 以上证据保存在本机 `~/Library/Caches/SCMobiGlasParity/20261202/evidence/`。
- 首次修订部署后，独立查看同一台 SE 的 `post-fix-tools-stage1.png`。工具页底栏四个入口有各自图标，选中的扳手与工具框上抬，框底有橙色标记，其他三项后仰。750×1334 截图中四个标签可见。这张图只观察到工具选中后的终态。

## 独立对照发现

- 每日 WB 的首次紧凑布局把返回和刷新整行放进可滚列表首项。Android 的页头位于滚动列表外，旧 iOS 返回操作也留在视口内。已反馈并复核返工源码：`WbPage` 的外层 Column 固定返回、标题、刷新和错误；来源、搜索和卡片占用余下的可滚区域。缩略区 96×54、局部重试、卡片升级与单独的 44dp 商品目标均保留。打包的 2026-08-30 WB 快照只包含一条 Stingray，长列表实际滚动仍需多条数据。
- iOS 窄屏已调用 Android 共用的 `sharedUi/MobiGlasBottomBar`。独立检查了整体透视、图标旋转、两个层级的升降、缩放和亮度，弹簧参数与原版一致。iOS 单独监听系统减少动态效果设置。Android 进入二级工具时隐藏主栏，iOS 二级页仍支持直接跨 Tab，需以 SE 实际可用列表高度评估。
- C06 补充核查。Android `MainActivity` 可绘制个人入口红点，订阅 `ChatUnreadStore.count`，但其唯一非清空写入 `refresh()` 调用主源码中固定返回零的 `ChatClient.unreadCount()`。当前配置在 full flavor 追加源码，未找到可替换该实现的绑定。尚无 Android 当前启用非零导航红点的证据，不能据此新增 iOS 迁移项；现有 iOS 消息页的未读数仍按 C06 验收。

## 真机截图与动态复验

独立按 `wifi-first-attachments/manifest.json` 映射查看宿主测试的原始截图。设备为实际 iPhone SE，应用以无线连接运行。

- WB 竖屏截图中标题、返回和刷新同排，搜索下方可见三张完整商品卡及第四张边缘。四条 WB 价格数据来自设备原有本地缓存。首张截图三个可见缩略图均是固定大小的加载占位；下一张截图的 Liberator、Galaxy 各自显示不同飞船照片，价格和商品入口没有移动或遮挡。Liberator 的长名称分两行。第一项可读 WB USD 525.00、划线原价 USD 600.00、节省 USD 75.00 和 12%；Marauder 在截取时仍显示加载中，第四项未展开。
- 真机导航截图按切换前、65、78、138、305 和 804 毫秒复核。由工具切到查询，先出现选中框底橙色标记，再看到扳手和工具标签下沉、查询图标和标签抬升，最后回弹稳定。65 与 78 毫秒捕到同一画面，后续中间帧有明确变化。指标文件记录相邻采样差异为 58、0、445、576、271，系统减少动态效果关闭。此处仅据实际图像确认可见动效，未测刷新率。
- 最终 `iphone-se-daily-wb.png` 与 `wifi-final-wb-attachments` 分别验证布局和列表末尾的图片状态。真实四项 Liberator、Galaxy、Marauder、Hyūn 全部显示各自的图片。四组折扣价和划线原价均在同一行，货币单位由折扣价提供，原价的读屏标签保留完整币种；前三项完整可见，第四项能看清图、价格和详情入口。滚动至末项后返回和刷新仍可达。此页签名缓存中的四条、模拟器内置的 S-65 Stingray 是不同的数据。
- 核对 `wifi-public-attachments` 的横屏焦点和收起键盘截图：检索框和「收起键盘」可见，标题/返回/刷新及四个主入口可达；编辑期间底栏缩为文字。收起后恢复透视导航、缩略图、完整价格与链接。宿主截图只含应用窗口，系统键盘像素不在图中。

## SE 模拟器独立运行与问题复核

模拟器为 iPhone SE（第三代），iOS 26.5，构建 23F73。前述真机运行在另一台设备。各次结果包以 `se-*.xcresult` 保存在同一本地证据目录，`se-independent-results.json` 逐选择器保留历史结果和最近一次结论。

- 首批七项实际运行，真实 100i、WB 局部坏图重试/后台、WB 搜索恢复及升级链接通过。资讯搜索、导航选中、RSI 验证流程的首次失败保留在 `se-sim-first.xcresult`。新闻搜索改用输入法的搜索操作；导航通过等待可访问选中状态发布进行断言；RSI 表单滚动从键盘上方的实显区域开始，邮箱挑战出现后滚回之前的输入区域。
- 实际来源的资讯列表和预览通过于 `se-refined-scenarios.xcresult`。截图 `se-proof-news/` 可见《2026年11月30日 每周简报》紫色花丛大图。若使用原先第一个 AX 匹配项，离屏卡片也可能被选到；用例现检查当前视口中的已解码图片。一次网络样例只能证明该来源和文章。
- 慢图由 DEBUG 资讯夹具独立构造。两图卡片首图的受控响应耗时八秒，随后成功打开同一张大图，截图 `se-proof-slow/` 有青色图形和 1/2 页码。原有手动切换延时和自动播放同轮通过。检查源码确认每个活跃视图独占呈现代次与令牌，失效请求不能发布，离页后停止计时，旧呈现的清理回调不能撤销新呈现。失败画面保留重试窗口；点击重试会在请求完成前撤销轮播时钟。
- RSI 验证码保持尺寸并能换图；隔离账号头像、机库商品图片、带分金额和取消资产动作已通过。SCM 仓库、市场、交易及消息、账号登录签到、Guide 双重确认均为受控提供方。Guide 复验在输入后核对完整合成模型地址，再离开编辑框。对应运行的隔离 trace 分别记录一次模型响应和一次仓库动作，未操作真实资产。
- 蓝图品质、任务奖励与返回位置、矿物、维克洛材料、采矿配装、全局搜索与最近历史、材料跳转、服务状态与官方修复页、法律与系统分享、计时通知均有实跑结果。BUG 硬件筛选使用实际页面的收起键盘操作和完整结果卡按键标签定位，在返回页和跨 Tab 后验证原查询与 GPU 选项仍然存在。

## 最终独立结论

从每个已经完成的 `.xcresult` 读取测试节点，以同一设备、同一 selector 的最近一次运行去重。19 个真机宿主验收项最近一次全部通过。SE 模拟器 31 个 XCUITest 最近一次全部通过。两套用例覆盖有重叠，结果按设备分别统计。较早的未通过记录均保留。

| 设备或执行方式 | 关键复验结果 |
|---|---|
| 真机，真实媒体 | 当前 WB 缓存的四条记录全部取到真实图，列表滚动至底部后固定返回和刷新可用，最近一轮 13.620 秒。真实资讯列表到预览、真实 100i 船图也通过。 |
| 真机，交互与页面 | 每日 WB 横屏键盘及返回、4 个主 Tab 和实际过渡中间帧、公开/受限入口、蓝图、维克洛、任务奖赏和返回位置均通过。任务完整路径最近一轮 33.482 秒，结果直接来自 `live-20261202-020203.xcresult`。 |
| 真机，隔离夹具 | RSI 验证码、头像、机库图片，WB 局部失败重试及资讯慢速首图均通过。登录和数据来自隔离测试容器。 |
| SE 模拟器，真实媒体 | 真实资讯的列表→预览为 46.672 秒。打包 S-65 的实际 RSI 图片曾在 TLS 阶段被拒绝（-1200）；沿同一地址、签名、策略独立重跑 15.003 秒成功。`se-proof-wb-packaged/` 截图显示红色 S-65，所在列表明确标记「内置快照」。 |
| SE 模拟器，慢图边界 | 八秒首图的大图打开 27.029 秒、原有自动/手动翻页 31.431 秒、坏图重试及离页 37.734 秒、前后台恢复 48.898 秒、单图预览跨 Tab/横竖屏 24.062 秒。 |
| SE 模拟器，功能与账户 | 账户头像/机库/取消资产 47.288 秒，验证码像素更换 24.118 秒；BUG 筛选 61.502 秒；Guide 两次独立确认 55.526 秒，trace 有一次合成模型回执和一次受控仓库写入。市场、交易和仓库的业务流程同属受控提供方数据。 |

模拟器原始各批次通过数依次为 `se-sim-first` 3/7、`se-live-and-pages` 7/9、`se-images-retest` 3/4、`se-module-coverage` 9/11、`se-refined-scenarios` 5/6、`se-final-retest` 4/4、`se-wb-packaged-recheck` 1/1。较早失败通过重新执行对应检查闭合，证据中没有把重跑累计为新增覆盖。

真实 SCM 私有提供方、真实账号的受保护头像/机库、真实模型及资产或交易提交仍需相应外部条件。本轮已闭合的是上述设备、媒体样例与实际操作，不代表所有历史来源或全部上游账户均已验证。

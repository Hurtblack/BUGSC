# 工具与资讯：第一阶段 Android → iOS 布局核对

日期：2026-12-02。只读核对产品代码及既有截图；未操作设备、未构建或运行测试。紧凑目标为 375pt。以下 Android 外观来自真实导航连接的 Fragment/XML/动态 View；未取得同状态 Android 截图，不能声称像素级对齐。iOS 未截图覆盖的页面仅作代码判定。

## 工具首页与服务器状态

- 路由：Android `ToolsFragment` 的 card_wb/timer/agent/repair/bug 均实际 navigate；card_coming 仅显示未启用的提示。iOS `SCMobiGlasApp.kt` → `ToolsHome` → 对应 ClientPage，五个工具可达。
- 已对齐：工具类别和三项状态含义；iOS 另保留来源、刷新时间、缓存/不可用与推断说明，符合稳定需求，不能为追求密度删掉。
- P1：Android `fragment_tools.xml` 为 46dp 三格状态 + 带图标的紧凑行，MobiGuide 为 170dp 星球图 hero；iOS `SectionHomes.kt` 的统一圆角卡 20dp 内边距、9dp 段距，没有图标/hero。既有 `post-fix-tools-stage1.png`（750×1334，即 375pt@2）首屏只能见 WB 和计时两项；状态卡占约 198pt。改为三格紧凑状态、来源说明次级可展开；恢复工具图标/行高节奏和 MobiGuide 特殊卡，确保三个常用入口首屏可发现。
- “更多工具”点击只会显示未启用的 Toast（ToolsFragment.kt:77）。它没有可达的网站目的地，本轮不增加此项。
- 保留：状态实际错误/未知、重试；不可复制 Android XML 初始“正常”为真实结果。长状态在 375pt 应换行且不挤出刷新按钮。

## 每日 WB

- 路由：Android `wb/WbFragment.kt` + `fragment_wb.xml`；iOS `WbPage.kt`。已有 `iphone-se-daily-wb.png` 为紧凑实图，带图、WB 绿价、原价划线、节省额、独立外链箭头均已呈现。
- 已对齐：横向图片+文字价格卡、同步/实时刷新、来源时间、列表和官网操作；iOS 增加搜索，属于有用扩展。
- P2：Android 顶部“每日 WB / 同步”40dp；iOS 同排“返回工具 / 每日 WB / 实时刷新”占用更宽，375pt 当前能显示但余量小。保持单一标题层、刷新缩短为“刷新”，将额外来源放二级行；长船名继续自然换行，价格用 FlowRow，不能裁掉币种/小数。
- 保留：缓存、包内和在线来源区别，失败重试；整卡升级入口与独立商品详情点击目标不能合并。截图底部第四卡被导航栏下沿截断属于可滚动列表的截屏状态，不能单凭此认定遮挡 bug。

## 行政机库倒计时

- 路由：Android `HangarTimerFragment` + `fragment_hangar_timer.xml`；iOS `HangarTimerPage.kt`。无本轮实际截图。
- 已对齐：状态、倒计时、五盏灯、同步、校准码、提醒与手动校准可达。
- P1 外观：Android HANGAR // STATUS、分格 54dp 数字、60dp 灯、控制/校准独立面板；iOS 为默认 Material 卡、displayMedium 数字、40dp 圆灯和纵向文本按钮。依照 Android 分组与数字面板重排，375pt 保证倒计时和主提醒操作首屏，校准放后续区块。
- 保留：草稿灯序“保存才生效”、取消、同步失败不覆盖确认锚点；iOS 通知授权/后台提醒能力按平台真实结果展示，不冒充 Android 闹钟实现。

## 角色修复

- 路由：Android `CharacterRepairFragment` + XML 内嵌 WebView，含重开/前进/后退；iOS `CharacterRepairPage.kt` 说明+打开 RSI 按钮。
- 平台差异：iOS 交给系统官网完成账号操作，当前需求明确要求此行为；缺 WebView 不能直接定为回归，也不应复制账号会话到浏览器。
- P2：将 iOS 说明/主按钮包装为 Android 同风格 RSI // ACCOUNT RESET 面板，并以紧凑状态区反馈打开成功/失败、允许重试。保留“打开不等于完成修复”的语义。

## BUG 列表、详情、提交与 IC

- 路由：Android `BugListFragment` → `BugDetailFragment`、`BugSubmitFragment` → `IssueCouncilFragment`（复制模板再进入内嵌网页）；iOS 工具 → `sharedUi/.../BugExplorer.kt`，内部列表、详情、本地投稿、分享码导入以及详情 IC 区可达。
- 已对齐：搜索、硬件/标签筛选、收藏、排序、解决步骤、分享码、本地投稿；iOS 不是只有占位页。详情有“复制 IC 模板”和“打开 Issue Council 官网”。
- P1 外观：Android BUG REGISTRY 与 + NEW、输入/标签区、条目/详情分区；iOS Material 筛选 chips/文本按钮须统一到 Android 方形 HUD 面板、紧凑标签及明确主操作。375pt 投稿/导入/收键盘三动作应允许折行，筛选不占满首屏，详情标题与收藏/导出需避免横向挤压。
- 平台差异：iOS IC 系统打开官网，不具备 Android 内嵌 IC 前进/后退页面。保留复制结果与真实打开结果，并始终说明尚未提交；若要求内嵌同款需作为单独行为决策。
- 证据限制：本轮无 BUG/投稿/IC 运行截图；不能声明这些页已经通过 375pt 键盘/长文本验收。

## MobiGuide、设置、历史

- 路由：Android `agent/AgentChatFragment` + `fragment_agent_chat.xml`、`AgentSettingsFragment` + settings XML；历史由聊天页操作展示。iOS `MobiGuidePage.kt`，紧凑工具栏/本地工具菜单、设置和历史弹窗均有真实连接。
- 已对齐：聊天列表、输入、本地查询、模型发送、取消、模型地址/名称/key、历史恢复/新会话；工具来源独立于模型文字。
- P1 外观：iOS 当前 compact 用横向滚动文字工具栏，设置为较长 AlertDialog；Android 有专用设置页、供应商/模型选择、认证方式、测试连接/保存。375pt 将聊天顶部折为“新会话/历史/设置”稳定可见，低频工具入菜单；设置改可滚动整页或大面板，底部保存固定可触，键盘后仍能收起/返回。
- 功能差异待确认：iOS 当前设置仅 API 地址、模型、API Key 和账户共享许可；未见 Android 供应商预设、认证方式选择、连接测试的对应 UI。此项不是换间距可解决，单列 P2 产品范围。
- 历史 P2：iOS 最高 360dp 弹窗列表；对齐 Android 历史项标题/当前态/时间层次，长标题截断但保留恢复动作。无实际历史/设置截图，不能认定键盘重叠已复现。
- 必须保留：key 仅进程内存、历史容量与失败可见、私有工具单轮许可与撤销、草稿完整预览及最后确认，不能以视觉简化删除。

## 资讯列表

- Android `news/NewsFragment.kt` + `fragment_news.xml`：16dp 外边距、UEE // NEWS、标题/来源说明、40dp 搜索；动态卡是 96×68dp 左图+标题慢滚/元数据/三行摘要，卡 padding14dp。
- iOS `NewsPage.kt`：搜索+搜索/刷新，LazyColumn，卡内 padding18dp、纵向图片区和文字；这是信息密度/卡片方向差异，非已对齐。
- P1：375pt 恢复 Android 左图右文的横向列表卡、标签与细元数据层次；搜索行保证输入最小可用宽度，把刷新做图标或次行，避免两个文字按钮压缩输入。长标题慢速滚动只在可见活跃卡运行；减少动态效果时静态可读。
- 保留：来源/快照时间、缓存/失败/空状态区分、精确失败请求重试、加载更多、滚动与查询状态保持；不能为压缩顶部将重试藏在屏外。

## 资讯详情、图片预览与验证

- 详情：Android 点击卡直接 `openLink(item.link)`，没有原生文章详情 Fragment。iOS `NewsReaderPage.kt` 是新增原生正文页（文章标题、元数据、正文/图片、原文和失败重试）。属于平台扩展，不能把 Android 不存在的详情当模板；P2 只统一 HUD 标题、正文宽度/行距、加载和失败样式。保留原文链接与阅读锚点。
- 预览：Android `ImagePreviewDialog`；iOS `NewsPreviewPage`。已看 `se-proof-news/57238282-C353-4879-96D8-2A054FA3F70A.png`（manifest 标注 live news preview），375pt 顶部标题+关闭、图片等比居中留空、主导航仍在，无拉伸。P2 对齐深色预览背景、图片序号/前后导航与关闭层级；留空来自等比显示，不当作图片缺失。保留列表/正文原位置和当前图返回。
- 验证：iOS `NewsVerificationPage.kt` + iOS WKWebView surface，显式取消/重试原资讯请求；Android 新闻页当前无对应原生验证页，只是原文系统打开。平台新增能力，不算布局缺页。P1 检查375pt双按钮/长错误与 WebView 剩余空间，必要时按钮换行并保持浏览区域有界；保留“网页操作后手动重试、服务响应才是结果”，不把打开网页当验证成功。

## 后续验收清单

1. P1 工具首页紧凑状态/工具行、MobiGuide 特殊卡；资讯横向卡；计时数字与灯面板；BUG HUD 分区；MobiGuide 顶部和可用设置面板。
2. P2 WB 顶部密度、角色修复说明面板、新闻详情/预览皮肤，以及模型预设的行为边界。
3. 每页375pt补同状态截图：默认/长标题/空/失败/缓存/键盘；设置与投稿滚到底；预览返回原位置；验证取消/重试；不得以桌面截图替代。
4. 本阶段仅新增审计文档，没有改变对外行为，稳定 requirements 无需更新；产品实现前仍需 requirements audit。没有执行构建、设备或模拟器验证。

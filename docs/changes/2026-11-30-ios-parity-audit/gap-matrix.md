# iOS / Android 功能差异矩阵

2026-11-30 初始盘点完成，基于当前源码静态核对。`待复现`不代表已确认运行缺陷；历史测试不算本轮通过。路径均相对仓库根。P1 优先解决主要流程与图片问题，P2 补齐辅助能力。

| ID / 优先级 | 分类与初始状态 | Android / iOS 证据 | 复现步骤与预期 | 依赖与验收 |
|---|---|---|---|---|
| Q01 P1 | 功能缺失，待修复 | `app/.../query/QuerySearchEngine.kt`、`QueryFragment.kt` / `composeApp/.../SectionHomes.kt` | 查询首页搜索实体、别名与模块；应离线排序、可跳转 | 共享索引；归一化、中文/英文/错字、无结果、路由和位置恢复 |
| Q02 P2 | 功能缺失，待修复 | Android QueryFragment recentQueries / iOS 无最近搜索 | 提交、返回、重启、清除；应保留有限去重历史 | 普通设置；重启、失败、清除验收 |
| T01 P2 | 功能缺失，待修复 | Android `ToolsFragment`、`RsiStatusClient` / iOS ToolsHome 无状态 | 工具首页显示平台/PU/AC来源状态；失败不得冒充实时正常 | 公开源与缓存；正常/降级/离线与重试 |
| T02 P1 | 功能缺失，入口禁用 | Android `CharacterRepairFragment` / iOS toolEntries enabled=false | 工具→角色修复；打开官方页面，登录/确认由用户完成 | 实际系统打开结果；失败重试、取消、返回 |
| T03 P2 | 平台差异，待实现/核对 | Android HangarTimerFragment 系统闹钟 / iOS 仅应用内倒计时 | 设置下次开放提醒；需符合 iOS 权限与后台能力 | iOS 通知权限与模拟器；拒绝、取消、过期时刻，不能宣称系统闹钟等价 |
| P01 P1 | 功能缺失，待修复 | Android ProfileFragment citizen/RSI profile / iOS ProfilePage 仅账号 | 登录后查看姓名、handle、头像、注册/地区/语言/招募码；缺值明确 | RSI profile 公共解析与缓存；离线保留、退出清理、旧代不发布 |
| P02 P2 | 功能缺失，待修复 | Android LegalFragment、assets/legal / iOS 无入口 | 个人→隐私/用户协议/免责声明；离线完整可读 | 打包相同文档；长文滚动与返回 |
| P03 P2 | 功能缺失，待修复 | Android diagnostics / iOS 无导出 | 个人→导出当日日志；系统分享且无敏感内容 | 平台分享适配；日期清理、失败、无密钥/输入/完整正文 |
| P04 P2 | 平台差异，待核对 | Android checkUpdate / iOS 无版本说明 | 展示当前版本；更新遵循 iOS 分发渠道 | 不复制 APK 安装机制；构建身份与真实渠道证据 |
| R01 P1 | 功能缺失，待修复 | Android InventoryFragment 图片与详情 / iOS InventoryCard 纯文本 | 登录机库→物品详情；图片、保险、状态、子物品等源字段完整可达 | 共享模型已有字段核对；夹具与长详情、返回恢复 |
| R02 P1 | 确认显示缺陷，待修复 | iOS ProfilePage `priceCents / 100` | 价格12345分显示USD123.45，不截断为123 | 纯金额回归，零/缺失与大数 |
| R03 P1 | 功能缺失，待修复 | Android InventoryFragment reclaim/gift/cancelGift / iOS 无动作 | 按权限显示操作，确认身份/对象后执行，失败保旧 | 公开RSI契约与隔离夹具；真实资产动作不自动验收 |
| R04 P1 | 行为/验证差异，待修复 | Android inventory/profile 持久缓存 / iOS owner 仅内存库存 | 完整刷新后冷启离线可读；页N失败保完整旧库存 | 会话代次/账号隔离；缓存失败、换号、退出与重启 |
| I01 P1 | 确认交互缺陷，待修复 | iOS WbPage.WbCard catch后bitmap=null | WB缩略图失败→显示固定占位与局部重试；价格不受影响 | 匿名适配与有界解码；坏图/超时/离页取消/重试 |
| I02 P1 | 待复现 | NewsImageLoader、NewsImage.ios、NewsGallery | 资讯列表/正文/预览检查真实源图片；失败保文字、局部重试 | PNG/JPEG/GIF/WebP、签名参数、HTTP、轮播、后台取消；受控与生产分记 |
| I03 P1 | 待复现 | ShipCatalogPage.ShipImage、ShipImagePlatform.ios | 飞船主图失败应尝试不同备用图，保详情并可重试 | 有界下载/解码、允许来源、超时与导航取消 |
| I04 P1 | 缺失展示+待复现 | ProfilePage captcha 与纯文本机库 / Android ImageLoader | 头像、机库图和验证码保尺寸；验证码失败可恢复 | 验证码走账户隔离；其他图按来源契约，格式与取消验收 |
| A01 P1 | 功能缺失，待修复 | Android AgentChatFragment runtime/history / iOS MobiGuidePage 简单POST | 工具查询必须有真实工具证据，保会话历史、恢复和新会话 | 共享Agent规则、模型设置安全存储；失败/取消/重启与不捏造数据 |
| A02 P1 | 追加内部盘点，已进入修复/验收 | Android `agent/ScmAgentTools.kt`、`AppUtilityTools.kt`、`OnlineShipAgentTools.kt` / 迁移初版只有5个本地工具 | 逐个核对24个实际注册工具、共享许可、只读结果、业务草稿/确认/真实回执 | `guide.md`逐工具表；受控provider+模型协议、主账户/宿主失效和脱敏历史；真实模型/供应方单独待验 |
| C01 P1 | 接入缺失，外部依赖 | ClientOnlineServices.Disabled、MainViewController零参宿主 | full显式注入后可用；公开默认零私有请求 | 缺供应方跨平台包/导出工厂/配置；禁止复制私有协议 |
| C02 P1 | 页面缺失，待修复；真实源依赖C01 | ClientCatalogService已有search/shipDetail / 本地目录页未使用 | 用户查询时在线优先、额度与来源准确、失败保本地 | 模拟provider可验，真实服务待C01；缓存/取消/匿名不依赖登录 |
| C03 P1 | 功能缺失，依赖C01 | Android ScmRegister/Password/Profile / iOS SCM仅登录卡 | 注册/找回/改密/资料/签到完整路径，临时输入不留存 | 公共能力契约不足，先供应方接口；真实写操作需用户参与 |
| C04 P1 | 功能缺失，依赖C01 | Android market 页面 / iOS 入口禁用 | 搜索/筛选/详情/挂单/订单操作与确认完整 | 公开契约+可测provider；真实服务与写操作单独验收 |
| C05 P1 | 功能缺失，依赖C01 | Android warehouse 页面 / iOS 入口禁用 | 物品查询/详情/出入库，失败不假成功 | 同上；数量/并发/取消/权限与确认 |
| C06 P1 | 功能缺失，依赖C01 | Android transaction/chat 页面 / iOS 无路由 | 我的交易/消息列表/详情/会话、未读与失败重试 | 供应方公开契约、分页与账号退出隔离 |
| L01 P2 | 已有实现，本轮待回归 | BlueprintCatalogPage、MissionCatalogPage | 品质/材料、所有奖励/地点/前置与双向返回不丢失 | 现行产品需求；定向回归和Simulator |
| L02 P2 | 已有实现，本轮待回归 | QueryCatalogPages、WikeloCatalogPage | 矿物完整产地/概率与兑换材料双向关联可达 | 现行产品需求；定向回归和Simulator |
| L03 P2 | 已有实现，本轮待回归 | ShipLoadoutPage、BugExplorer、HangarTimerPage、WbPage | 配装/分享/收藏/校准持久化和跨Tab恢复 | 旧码兼容、断网、重启、横屏与组合验收 |
| X01 | 排除：未发现可达入口 | WbccuChainFragment 仅nav声明，无产品navigate调用 | 不把孤立旧实现当成迁移遗漏 | 仅在确认当前启用入口后重开 |
| X02 | 排除：两端已禁用 | Android ToolsFragment cardComing toast / iOS无更多工具 | 不新增一个假可用的SCM网页工具入口 | 后续明确启用另行记录 |

`app/...`表示`app/src/main/java/com/euedrc/bugsc`，`composeApp/...`表示`composeApp/src/commonMain/kotlin/com/euedrc/bugsc/client`。源码行号随修复变化；验收记录引用具体测试与运行证据。

修复状态、子 agent 分工和验收结论见 verification.md；在实际通过前不将初始问题改成完成。

## 当前收口方式

上表保留修复前的初始状态，不能把其中“缺契约”当成当前代码结论。后续核对发现 Android 公开 Auth、Market、Warehouse、Transaction 数据源已有可移植契约；本轮已新增公开 typed provider、页面及主会话失效边界。C03–C06 的**公开实现与受控验收**可以独立推进，真正外部依赖是生产供应方装配/协议适配、真实账号与业务操作。

- C01：宿主显式装配与公开默认禁用保持独立；实际供应方包/配置仍未提供。
- C02：飞船和四类规范化在线文档均已接入；独立审查后追加 Android 的同身份本地详情补充，不用线上数据替换本地品质/概率规则。
- C03–C06：注册/登录挑战/密码/资料签到、市场、仓库、交易和消息的公开路径已实现，按批次执行 JVM、Native、UIKit 验收；受控服务结果不关闭真实业务待验。
- I02/I03：格式与受控失败样例、真实来源分别记录；一个成功图片或一次 curl 响应不能证明全部生产来源正常。
- A02：有公开契约的实际工具逐项补齐；Android 默认空 SCM 蓝图 gateway 和供应方缺失必须准确返回受限状态，不编造数据。

逐项最终通过/待验清单及证据以 `verification.md` 的实际结果为准。存在真实来源、设备或供应方待验时，不认定整轮完整 Android 对齐完成。

## 运行验收追加发现

| ID / 优先级 | 分类与证据 | 复现与预期 | 依赖与验收标准 |
|---|---|---|---|
| Q03 P1 | 实现缺陷，间歇性；`ShipCatalogPage.kt`入口query初始为空，layout后effect再切显式query；`ParityCrossModule`真实截图内容区空白、辅助树仅宿主header/Tab，无新进程崩溃；同selector未改代码重跑又通过，不能据此关闭 | 查询首页输入北极星→飞船命中→应立即可见搜索飞船/Polaris与列表，返回保原查询；热缓存与跨Tab反复进入均不空白 | 先单变量消除首帧默认query与layout后query/选择切换，滚动和online取消保effect；独立复核+至少连续15次入口/跨Tab/详情返回实际UIKit，无失败后再关闭；若仍失败记录组合/实际布局尺寸，不能将推测写为已确认框架根因 |

Q03最终入口复验：同步首帧后，原失败用例未改并连续3次通过；新增每轮7次入口/返回/跨Tab连续3轮通过，共21次未再空白，6/6无失败，证据`parity-ui-route-stress.log`。此为受控改动后的实际验收结论，不将“疑似Compose布局交错”升级为已确认内部根因。显式查询后详情横竖屏恢复及同词新入口独立UIKit也已通过，见`parity-ui-ship-final.log`。

## 2026-12-02 iPhone SE 追加项

| ID / 优先级 | 现象、证据与分类 | 复现和预期 | 依赖及验收 |
|---|---|---|---|
| WB02 P1 | 窄屏排版缺陷。Android WbFragment 的横向船图与价格卡，对应 iOS WbPage 原来使用接近正方形的图、逐行价格、双文字按钮及重复页头。 | 工具进入每日 WB。在 SE 竖屏同时识别船图、船名、两种价格和商品入口，滚动后仍能返回或刷新。 | 共用 WB 快照及图片加载器。真实四款图片和精确价格、坏图局部重试、横屏键盘与 Tab 命中检查见 iphone-se-review.md。 |
| N01 P1 | 导航动效缺失。Android MainActivity 使用 MobiGlasBottomBar，iOS 原显示 Material 单字导航。 | 在窄屏切换工具和查询。前项回落，新项抬升并回弹，四项均可直接选择。 | Android 与 iOS 共用手环底栏，iOS 极短高度保留文字入口。验收包含真机连续帧及横屏输入。 |
| I05 P1 | 资讯慢图轮播缺陷。NewsCarousel 原来在第一张图仍下载时触发四秒换页，离页会取消该图的请求。 | 给两图文章首图注入八秒延迟。等待期间应停留首图，解码后完整显示四秒再翻页。失败应展示可重试状态。 | NewsImageViewport、NewsCarousel、DEBUG 资讯夹具。单测先复现后通过，模拟器 XCUITest 与真机八秒响应分别复验。 |

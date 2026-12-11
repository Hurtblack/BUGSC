# 查询模块布局盘点（独立静态审计）

后续实拍校正：在与 iPhone SE 同宽的 375dp Android 完整版模拟器上，模块逐行排列，每行有图标、名称、用途和标签。下文首轮盘点中的双列建议已撤回，验收以[同宽实图](android-reference.md)为准。

日期：2026-12-02。范围：Android 查询首页、最近搜索、飞船与配装、蓝图与任务互链、矿物、维克洛及其可达详情。只读产品代码；未操作设备、未构建或重跑 UI 测试。375pt 结论是源码结构推导的布局风险，不冒充本轮实机截屏结论。前轮 evidence 目录有 mission-back-while-scrolling.png 及多套 xcresult；本轮未逐帧提取，因此不把历史通过当作当前视觉验收。

行为依据：`docs/requirements/product-behavior.md` 的查询、蓝图/任务、矿物、维克洛和本地配装契约，以及 `distribution-and-safety.md`。以下是改版范围建议，尚未实现，不修改稳定需求。

## 页面与证据清单

代码路径以下以 `A=app/src/main`、`C=composeApp/src/commonMain/kotlin/com/euedrc/bugsc/client` 缩写。Android 本组页面以 Fragment/XML 加 Kotlin 动态 View 为基准，并不是 Android Compose 页面；iOS 使用 C 下的 Compose Multiplatform 页面。不能只看 XML 就断言 Android 缺少动态详情。

| 可达页面/状态 | Android 证据 | iOS Compose 证据 | 375pt 信息层级及修复范围 |
|---|---|---|---|
| 查询首页、模块入口 | A/res/layout/fragment_query.xml:9–66；QueryFragment.kt:38、69 | C/QueryHomePage.kt:76–164 | Android 有 UEE 页眉、查询标题、图标、模块副文案和尾标签；iOS 为通用 Material 卡片。恢复同一数据库视觉层级、图标和紧凑模块行；保留辅助说明可换行。模块排序需产品确认，不擅自以视觉调整重排业务入口。 |
| 全局搜索、结果/加载/空结果 | QueryFragment.kt:111 动态横向结果行；fragment_query.xml:70 | QueryHomePage.kt:127–149 | iOS 固定顶部搜索+搜索/清空/收起键盘三按钮占首屏；搜索结果需实体名第一、类别/来源第二、路由第三，不能所有内容同字号。保留异步结果身份、目录部分失败重试。 |
| 最近搜索、复用/清除、读写失败 | fragment_query.xml:83–91，QueryFragment.kt:56 | QueryHomePage.kt:94–124；RecentSearchStore.kt | iOS 最近项是整宽按钮，八项可把模块推到很后；Android 最近查询位于模块后。应改紧凑历史行/可换行词条并保留完整可访问名称、显式清除和错误重试。位置改变是可见行为，应在总方案中确认。 |
| 飞船搜索、本地/在线结果、详情加载失败 | shipfit/ShipFitFragment.kt:80–145，fragment_ship_fit.xml:48 | ShipCatalogPage.kt:89–160 | Android 自动补全选择式；iOS 可滚动卡片式，这是平台差异，可保留交互。收起键盘、在线查询、不可用说明目前形成多个固定区域；合并成搜索工具行和次级状态，确保首条本地结果可见。 |
| 飞船详情、图片、官网、参数、槽位 | fragment_ship_fit.xml:76 起和 ShipFitFragment.kt；动态绑定不能漏查 | ShipCatalogPage.kt:165–227、271–274 | iOS 图片固定180dp，尺寸/船员/货舱/长宽高/价格逐项独占行，配装在多行属性之后。改身份头+图片+参数分组/窄屏键值行，配装为清晰主操作；槽位技术 key 降为次级但保留。图片失败仍留固定文本布局；官网只表示打开网页。 |
| 配装主页面、分类、槽位、组件安装/拆除、电力、汇总 | fragment_ship_loadout.xml；ShipLoadoutFragment.kt:80–126；PowerDistributionView.kt | ShipLoadoutPage.kt:158–237、302–310 | Android 分步骤 spinner 与电力图；iOS 分类横滑、槽位卡片、电力文本。可保持不同选择控件，但恢复步骤、主次操作与可视电力条/分组层级。顶部重置、存储和码操作不能压过分类与当前槽位；保留功率规则和本地模板免责声明。 |
| 兼容组件选择、无候选/无匹配 | ShipLoadoutFragment.kt 的 category/slot/component 选择与 ViewModel | ShipLoadoutPage.kt:120–152 | iOS 独立 picker 列表，应保留；候选名称、尺寸、类型、安装意图要分层。双返回按钮 Row（96–98）在窄屏/大字号风险较高，改主返回+当前上下文。 |
| 保存/恢复/清除、导入输入/预览/应用、覆盖坏存档确认 | ShipLoadoutFragment.kt:231、299–378；XML:177–257 | ShipLoadoutPage.kt:165–186、243–294 | 目前 iOS 多排按钮和长预览文本像工具面板。将存储/导入导出分组，危险确认保持独立；预览 slotTable 为长文本，应改按槽位记录排版，长 ID 换行。不得把预览直接变成应用。 |
| 蓝图搜索、五分类、版本、列表/空/错误 | fragment_blueprint.xml:50–161；BlueprintFragment.kt:166–239 | BlueprintCatalogPage.kt:80–156、159 | Android 分类 HorizontalScrollView；iOS 五个 TextButton 固定 Row，默认最小交互宽度加文字/大字号容易挤压。改可横滑分类或自适应换行，明确选中态。窄屏单页列表/详情保留，820dp 两栏不照搬到375pt。 |
| 蓝图详情、材料槽/品质、总品质、属性比较、关联任务 | bottom_sheet_blueprint_detail.xml；BlueprintDetailSheet.kt:104–245、283、314 | BlueprintCatalogPage.kt:278–345 | Android 底部 sheet、动态材料和表格；iOS 滚动详情。iOS 材料原文/中文/SCU/品质与属性文本需分卡；属性标题“基础·强化·变化”应对应实际列/逐属性键值，不靠点号拼接阅读。材料多选项控件需保留（Android spinner；iOS 逐项 TextButton）。 |
| 任务列表、折叠筛选、合法性/星系/派系菜单 | fragment_mission_query.xml；MissionQueryFragment.kt:159–229、303 | MissionCatalogPage.kt:77–113、131–140 | iOS 收起键盘与包含三种筛选全文的按钮共享 Row，长派系会占多行，固定头挤占结果。摘要单独一行，筛选操作独立；展开筛选内容纳入可滚动区或弹层，保留当前筛选摘要。 |
| 任务详情、前置/声望/简介/地点/目的地/奖励池/蓝图反链 | bottom_sheet_mission_detail.xml；MissionDetailSheet.kt:82–165 | BlueprintCatalogPage.kt:347–386；MissionCatalogPage.kt:116–125 | 全部可达，不应只覆盖首屏。iOS 使用同一 route renderer 处理任务↔蓝图链，需区分章节标题/数值/正文/可点击奖励；长地点与前置条件必须自然换行、滚到底。列表与各层详情返回位置继续保留。 |
| 矿物搜索、稀有度/FPS、版本/计数/列表 | fragment_mining.xml:55–118；mining/MiningFragment.kt:144、188 | QueryCatalogPages.kt:27–93 | Android 单行横滑稀有度；iOS FlowRow 七项占多行且在固定 Column 中。窄屏建议横滑或折叠筛选，搜索状态和计数合并次级信息；不削减筛选项。 |
| 矿物详情、属性、三种扫描签名、全部产地与概率 | MiningFragment.kt:239–499（列表项展开、系统分组、位置行） | QueryCatalogPages.kt:97–126 | iOS 独立详情可以保留；当前产地卡把组合与多个百分比堆在说明文字中。系统分组、地点主名/英文、含量、矿层概率/矿床权重应分层显示。不得固定截断产地或简化概率口径。 |
| 维克洛兑换列表、分支/分类、隐藏不可用 | fragment_wikelo.xml；item_wikelo_trade.xml；wikelo/WikeloFragment.kt:169–219、281–433 | WikeloCatalogPage.kt:131–220 | Android 卡片含奖励图与徽章、材料展开；iOS 列表只标题/奖励副文案，信息稀疏且失去状态扫描能力。恢复分支/状态/奖励/人情重点，但避免把全部材料直接铺在列表。筛选已 FlowRow，搜索和筛选在 LazyColumn 内可滚动，应保留。 |
| 兑换详情→所需材料→材料来源→使用该材料的兑换 | WikeloFragment.kt:363–419 点击材料展开获取途径 | WikeloCatalogPage.kt:223–259、307–379 | iOS path 路由包含 trade、requirement、material，已有独立材料详情和反查，比 Android 展开方式不同。保留双向关系，恢复需求数量、等级、人情和来源章节层级，明确未知/未标注。 |
| 材料反查列表、材料详情、数据说明/声望等级/待核实项 | Android 主列表材料展开，未在本轮发现与 iOS 独立反查/数据说明等价入口 | WikeloCatalogPage.kt:148–167、333–418 | 作为 iOS 既有能力保留，不能为了 Android 视觉一致删除。WikeloSearchField:263 的输入框与“收起键盘”共享 Row，窄屏输入可用宽度应验收；数据说明低优先级入口保留可达。 |
| 在线补充弹窗、加载/取消/缓存/失败/展开事实 | Android 各 Fragment searchOnline 与公用在线渲染 | OnlineCatalogEntryPanel.kt:27–96；OnlineCatalogShipPresentation.kt | 补充来源、保存时间、在线状态为次级，真实失败/不可用明确可读。详情长文本弹窗必须可滚动，关闭/取消在375pt和键盘开启时可达。 |

## 必须区分的行为边界

- 应保留：搜索、过滤、实体详情/反链、离线数据、最近八条与失败可见、查询/列表/各层详情位置恢复、品质计算、完整矿物产地、配船码预览后应用、本地存档错误/确认。视觉优化不能删字段或更改计算。
- 平台差异：Android Fragment/XML+动态 View、详情 BottomSheet/列表展开/Spinner；iOS Compose 独立详情、路由栈和兼容组件 picker。这些不自动构成功能缺失；目标是信息优先级与视觉语言对应，不是逐像素照搬 Android 控件。
- 功能未启用：默认公开 iOS assembly 的在线目录、SCM 市场和仓储由 capability 控制（QueryHomePage.kt:154–164、ClientOnlineServices.Disabled）。保留真实“未接入”状态，不能做成可用登录/查询；不用安装私有实现来完成视觉验收。在线飞船详情仅在真实 provider 或明确受控夹具下验收；夹具不证明生产在线可用。
- 材料选择属于既有能力：Android BlueprintDetailSheet.kt:104–168 使用材料 options 下拉；iOS BlueprintCatalogPage.kt:308–323 按 optionIndex 选择、多个候选显示 TextButton。应保留候选选择和草稿状态；候选多时可改为窄屏菜单，不能误记为缺失或固定取首项。

## 建议实施分工与验收

1. 查询首页/历史：QueryHomePage、QueryHomeResult 的数据库页眉、模块行、历史行、结果行；不改 LocalQuerySearchEngine 或 RecentSearchStore。
2. 飞船/配装：ShipCatalogPage、ShipLoadoutPage、在线飞船 presentation 的身份头、参数组、主配装入口、分组操作、槽位/组件卡、电力、全部配船码弹层；不改 editor/session 和计算器。
3. 蓝图/任务：BlueprintCatalogPage、MissionCatalogPage 的窄屏分类、筛选摘要、详情章节、品质控件、属性比较、奖励互链；多材料候选与品质草稿一并回归。
4. 矿物：QueryCatalogPages 的筛选与详情产地层级；不改 MiningCatalog/Presenter 的概率和排序。
5. 维克洛：WikeloCatalogPage 的兑换行/详情、材料反查/需求/来源、说明页；保留现有 path/state。
6. 共用在线状态：OnlineCatalogEntryPanel 与补充视图，协调全局主题，避免为每页堆重复不可用说明；保持默认 OSS 边界。

每项都需375pt截图验证：默认字号和大字号；搜索键盘开/关；长中文+英文名/技术ID；正常、加载、空、无匹配、失败重试；默认公开服务禁用。每屏只设一个清晰主任务；无横向溢出、按钮文字异常逐字断行、底栏遮挡或不可达内容。触控热区按平台可访问性要求，VoiceOver 名称/选中态可辨。

完整路径验收：查询→历史复用→实体；飞船→详情→配装→组件→返回→导入→预览→取消/应用；蓝图→品质→关联任务→奖励蓝图→逐层返回；任务→筛选→详情→蓝图；矿物→末尾产地→返回；维克洛→兑换→需求材料→来源/关联兑换→逐层返回，以及材料反查与数据说明。切换主 tab 后查询、筛选、编辑草稿和滚动仍保留。截图覆盖首屏和最末内容，不能仅以“按钮可点击”证明布局通过。

本次仅新增审计文档，产品可观察行为未改变；无需新增稳定 requirement。后续实施应执行需求审计与相关现有测试，并按改动范围做模拟器视觉验收。本次没有运行这些检查，不能标为通过。

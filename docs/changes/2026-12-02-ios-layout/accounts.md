# 账户、市场、仓库、交易与消息布局盘点

日期：2026-12-02。范围为 Android Fragment/XML 与共用 Compose 在 iOS 窄屏上的页面结构差异；只读代码，没有修改产品、操作设备、发起登录或业务提交。本报告是变化记录，不改变稳定需求。

## 证据与判定方法

路径前缀：C = `composeApp/src/commonMain/kotlin/com/euedrc/bugsc/client/`，A = `app/src/main/`。下表行号是当前代码锚点。375pt 验收列是待执行标准，不代表本轮已通过。代码可确定结构差异，无法凭代码确认实际像素裁切。

历史证据目录 `~/Library/Caches/SCMobiGlasParity/20261202/evidence/` 包含 `market-before-confirm.png` 和 `se-proof-account/manifest.json`；后者将截图对应到 `testParityRsiProfileImagesDetailsAndAssetCancel`，名称为 RSI 图片、精确金额与取消资产确认。本轮未把历史测试命名或附件存在等同于全部页面验收，也未重跑历史用例。

阅读依据：`docs/agents/INDEX.md`、`docs/requirements/INDEX.md`、`docs/requirements/distribution-and-safety.md`。宿主 `C/SCMobiGlasApp.kt:220` 已给窄屏统一 `imePadding`，`:259` 应用内容 padding；不能把每个页面没有局部 imePadding 直接报告为键盘遮挡。

## 个人中心与 RSI

| 页面/状态 | Android 依据 | Compose 依据与具体差异 | 375pt 验收/优先级 |
|---|---|---|---|
| 个人中心未登录/已登录 | `A/res/layout/fragment_profile.xml`；`A/java/com/euedrc/bugsc/ProfileFragment.kt:438` 起统计卡、`:467` 起标签值行 | `C/ProfilePage.kt:78` 单列 LazyColumn；RSI 内嵌完整登录表单，SCM 和应用信息随后，机库最后。Android 有专用登录页、紧凑统计和固定 92dp 标签列；iOS 主页面首屏结构明显不同 | P1：首屏账户状态与主入口可辨；不要靠长表单滚动才能发现其他账户。长昵称、邮箱、错误可换行 |
| RSI 密码登录 | `A/res/layout/fragment_rsi_login.xml:14` 有独立 RSI // ACCOUNT 页眉，输入 48dp、主按钮满宽 | `C/ProfilePage.kt:93–120` 内嵌 Material 输入、内容宽按钮；产品文案直接展示 Windows/macOS/iOS 存储实现 | P1：登录标题、字段、状态、主按钮层级与 Android 对齐；平台实现说明移至帮助，不挤占窄屏主任务 |
| RSI 图片挑战 | Android `fragment_rsi_login.xml:89` 图片 96dp、验证码另起整行 | `C/ProfilePage.kt:96–104` 密码、图片、验证码与“换一张”同一 Row，字段 weight(1f) | P1：375pt 和大字下验证码仍可输入、刷新按钮完整；图片不能被裁切。改成上下排列或自适应换行 |
| RSI 邮箱二步挑战/取消 | Android `fragment_rsi_login.xml:115` 起独立代码输入 | `C/ProfilePage.kt:95,108–118` 原密码位置切换验证码并提供取消；表单仍在个人中心卡片中 | P1：键盘出现后提交与取消均可滚到；取消后不得残留挑战或临时输入 |
| RSI 公民资料 | Android `ProfileFragment.kt` 的统计块和详情行 | `C/ProfilePage.kt:275–294` 图片旁 weight 列依次显示地区、语言，邀请码与复制另行 | P2：长地区/语言、邀请码不溢出；图片不挤到正文，缓存状态保留独立样式 |
| RSI 机库列表/子物品 | Android `ProfileFragment.kt` 动态卡片 | `C/ProfilePage.kt:172` 起列表；`:337` 子物品图片旁 weight 文本 | P1：长物品名、金额、小数、子物品都完整；图片缺失不改变卡片基本高度；点开后返回位置保留 |
| RSI 机库详情 | Android 个人中心动态详情 | `C/ProfilePage.kt:308–342` 独立滚动详情，信息为普通 Text 串列，包含项用顿号展开 | P2：长包含清单不会横溢；名称、可融价值和物品 ID 有明确层级；滚到底可见动作 |
| 融解/赠送/撤回表单及最后确认 | Android 资产交互从 ProfileFragment 进入 | `C/RsiAssetActionsCard.kt:91–168` AlertDialog，纵向可滚正文、密码隐藏、赠送称呼与邮箱；第一次只核对，第二次真实确认 | P1：375×667 键盘和大字下正文可滚、确认/取消仍可达；长 ID/邮箱换行。保持两阶段确认与取消清理，不为布局合并提交步骤 |

## 法律与诊断

| 页面/状态 | 对照证据与差异 | 375pt 验收/优先级 |
|---|---|---|
| 隐私政策、用户协议、免责声明各页 | Android `A/java/com/euedrc/bugsc/LegalFragment.kt:25–28` 用 WebView 加载 HTML；iOS `C/LegalPage.kt:24–35` 将 HTML 投影成文本块，所有块同一种 Text，`C/ClientSupport.kt:15` 经 NewsContentProjector。因此 HTML 标题/段落视觉层级并非直接保留 | P1：三份逐一核对标题、编号、段落、列表、链接文本与末尾；确认可滚到底。P2 恢复标题/正文层级；不可为还原样式遗漏法律内容 |
| 法律加载/失败/重试 | `C/LegalPage.kt:27–31` 有独立失败与重试 | P2：错误文本不挤出重试；切换三份文件不显示上一份标题配旧内容 |
| 当日诊断导出入口/分享结果 | `C/ProfilePage.kt:162–167` 与三个法律按钮同卡，普通 TextButton；iOS 存储在 `composeApp/src/iosMain/kotlin/com/euedrc/bugsc/client/ClientSupport.ios.kt:20` | P1：入口可见且可读，分享面板适配安全区；取消与失败有真实反馈。分享面板实际观感本轮未验证，不推断导出成功；不得展示敏感内容作布局样例 |

## SCM 账户工作流

| 页面/状态 | 对照证据与差异 | 375pt 验收/优先级 |
|---|---|---|
| SCM 登录/邮箱挑战 | Android `A/res/layout/fragment_scm_login.xml` 专页；iOS `C/ClientScmWorkflowPage.kt:68–144` 单列滚动，页内“返回账户”、标题、Material 表单、页底状态 | P1：标题与宿主返回不重复占用过多高度；邮箱挑战/处理中/失败状态与当前字段关联；输入焦点后提交可达 |
| 注册 | Android `fragment_scm_register.xml`；iOS `ClientScmWorkflowPage.kt:100–125` 密码、点选验证、发送、邮箱码、提交串列 | P1：全部字段滚动可达，键盘收起前后无截断；发送冷却不改变布局造成误触 |
| 找回密码 | Android `fragment_scm_password.xml:49–106` 重置组；iOS 同文件 `:102–125` 新密码在验证码前 | P2：按用户任务顺序核对字段和提示；不能把验证码验证与最终改密混为同一次点击 |
| 修改密码 | Android `fragment_scm_password.xml:35,98`；iOS `:100–125` 旧/新密码，提交后页底状态 | P1：键盘与错误提示不挡住提交；成功与失败不得只靠颜色 |
| 点选验证码/失败/重试 | Android 使用 captcha_view；iOS `ClientScmWorkflowPage.kt:157–207` 固定高 180dp、Fit 图片、点标映射、横向滚动刷新/重选 | P1：375pt 图片完整、点标与字形对齐，点选顺序可读；旋转/刷新后不残留旧坐标；加载失败不出现可提交假状态 |
| SCM 个人资料/签到/退出 | Android `ProfileFragment.kt` 紧凑资料、统计；iOS `ClientScmWorkflowPage.kt:80–93,210–225` 100dp 头像+文本、统计普通段落；刷新/签到/退出用 horizontalScroll | P1：三个动作无需猜测横向滚动即可发现；昵称邮箱在约剩余文本宽内换行；建议动作换行/纵排。签到状态和次数不被合并成难读长行 |
| 公开服务不可用 | `C/ProfilePage.kt:156` 和 `ClientScmWorkflowPage.kt:71` 显示未接入 | P0 边界：默认 OSS 不显示可用私有登录与业务表单，不为截图填造“已登录/成功”；full 或受控 fixture 的布局结论需注明来源 |

## 市场

Android 入口为 `A/java/com/euedrc/bugsc/market/MarketFragment.kt`，相关 XML 在下表。iOS 为 `C/ClientMarketPage.kt`。

| 页面/状态 | 具体差异与证据 | 375pt 验收/优先级 |
|---|---|---|
| 公开浏览、搜索、出售/求购 | Android `fragment_market.xml:20–124` 紧凑 HUD 页眉、总数、44dp 搜索与按钮同排、等宽 38dp 类型；iOS `:45–93` 顶部公开/我的/创建 FlowRow，再类型、整行输入、查询与收起键盘多行 | P1：键盘后列表仍有可用高度；收紧重复导航和查询区，保留当前搜索条件/总数；不能只优化空态 |
| 市场卡片 | iOS `:121–135` 100dp 图旁名称、状态、单价、用户地点、完整挂单号；Android 卡片由 MarketFragment 动态构建 | P1：长英文物品名+长编号下正文不挤成逐字竖排，图可随宽度减小；数量/金额完整 |
| 详情 | Android `fragment_market_detail.xml`；iOS `:153–219` 滚动标题/卖家/地点/时间/备注/物品图；卖家头像 80dp 后 Column 无 weight（`:170–176`） | P1：长卖家名应约束剩余宽度；长备注与外链完整换行。P2 图片与正文间距统一 |
| 联系/创建交易入口 | iOS `:207–215` 在详情底部纵排 Button；Android 详情 action 区 | P1：滚到底可达，匿名时解释禁用原因；不可为布局直接发起交易 |
| 我的挂单 | Android `fragment_my_market_orders.xml:28–58` 三个等宽筛选；iOS `:103–117` 类型选择、刷新、总数、列表；卡片底部 FlowRow 编辑/上下架/补量/删除（`:140–151`） | P1：四动作可换行，删除与普通操作区别明确；空/加载/失败/分页不改变当前筛选含义 |
| 创建挂单、物品搜索/添加、图片审核/上传 | Android `fragment_market_order_edit.xml`；iOS `:223–291` LazyColumn，完整字段和审核提示逐段堆叠 | P1：多物品、长审核拒绝原因、图片预览可滚动；搜索结果不要淹没已添加草稿；键盘后提交预览可达 |
| 编辑挂单 | iOS `:294–320` 数量、单价、品质及选择器串列；Android 编辑专页 | P1：末尾保存预览可达；返回草稿、校验和未知结果状态有清楚层级 |
| 创建/更新/上下架/补量/删除/图片上传确认 | iOS `:357` AlertDialog 内 max360dp LazyColumn 已滚动；每种操作显示相关标识 | P1：逐种核对长编号和多物品确认内容；按钮不截断。保留真实最后确认、未知结果人工核对，不自动重发 |

## 仓库

Android `A/res/layout/fragment_warehouse.xml` 与 `bottom_sheet_warehouse_{create,stock_in,item_detail,item_action}.xml`，对应 `A/java/com/euedrc/bugsc/warehouse/`。iOS `C/ClientWarehousePage.kt`。

| 页面/状态 | 具体差异与证据 | 375pt 验收/优先级 |
|---|---|---|
| 仓库首页/空间选择/库存搜索 | iOS `:48–93` 整页 LazyColumn，搜索/刷新/收键盘一条横滚 Row，创建/入库/星图另条横滚 Row（`:70,75`）；Android 专门紧凑工具区 | P1：重要动作不能仅藏横滑末端，改换行或主次纵排；长空间名称完整，过滤后空态保留条件 |
| 库存卡片/分页 | iOS `:96–115` 90dp 图+weight 列，数量/预留/可用一行 Text；Android `item_warehouse_inventory.xml` | P1：大数量、长地点、品质换行仍分清含义；上下页可见。P2 调整图片与窄文本比例 |
| 物品详情 | Android bottom sheet；iOS `:120–131` AlertDialog 内 max450dp 滚动，100dp 图片和 ID/库存串列、出库出售在正文中 | P1：长品名不把标题撑满，末尾两个动作可滚到；关闭与提交区分 |
| 创建仓库 | Android create bottom sheet；iOS `:162–175` max500dp 滚动表单+地点 DropdownMenu max300dp | P1：375×667 键盘时地点、名称、默认选项与预览按钮可达；下拉文字不横溢 |
| 入库 | Android stock_in bottom sheet；iOS `:176–184` 空间、搜索、结果、品质、属性，加数量备注 | P1：多结果/500字属性不遮最终预览；当前查询来源清楚 |
| 出库/上架出售 | Android item_action bottom sheet；iOS `:185–205` 独立 AlertDialog 表单，原因/金额/有效期/数量/备注 | P1：切换原因后必填备注可达；长数字完整，数量与价格有独立标签 |
| 预览确认/未知结果人工核对 | iOS `:134–145` 可滚确认与解除锁定确认 | P0 边界：布局优化不可省略预览或将解除锁定当重试提交；P1 长备注和确认按钮均可达 |

## 交易与消息

| 页面/状态 | 对照证据与具体差异 | 375pt 验收/优先级 |
|---|---|---|
| 我的交易/状态筛选/分页 | Android `fragment_transaction_list.xml`；iOS `C/ClientTransactionPages.kt:57–79` 四个 FilterChip 固定 Row，未换行/横滚 | P1：375pt 扣除宿主边距后四筛选均显示，大字仍可操作；优先改 FlowRow/等宽自适应 |
| 交易详情/刷新/取消/交付 | Android `fragment_transaction_detail.xml:39–46` 分字段样式；iOS `ClientTransactionPages.kt:33–54` 大段多行 Text，160dp 图、动作位于 LazyColumn 末尾 | P1：长双方名字、双联系方式、编号与日期均换行；主要状态与金额可扫读。两顶部返回/刷新按钮不能压缩成多行不可读 |
| 创建购买/出售交易 | iOS `ClientTransactionPages.kt:93–121` 数量/运费输入、所有末级位置逐行 FilterChip；位置多时会很长 | P1：大量位置时仍方便找当前选择，合计与核对可达；可改搜索/选择器，不丢末级限制 |
| 取消/交付/新交易最后确认 | `ClientTransactionPages.kt:81–85,121–124` AlertDialog 的 text 为普通 Text，没有显式滚动（对比市场确认已滚动） | P1：长物品名、地点、编号、大字必须保证完整确认信息和取消/确认都可见；按可用高度滚动。未实测前标为溢出风险 |
| 会话列表 | Android `fragment_chat_conversations.xml`、`ChatConversationListFragment.kt:64` 纵向动态卡；iOS `C/ClientChatPage.kt:26–39` 48dp 头像+weight 文本，lastMessage 无行数限制 | P1：2000字最后消息不能把单卡拉成数屏，应限制摘要行并省略，未读数和时间仍清楚 |
| 单聊消息页 | Android `fragment_chat.xml:18–100` 头像、单行标题、交易时间/联系方式；`ChatFragment.kt:265–340` 区分左右气泡与来信头像。iOS `ClientChatPage.kt:42–53` 只有标题，双方消息均满宽 Card，以“我/对方”文本区分，没有对应头像和方向布局 | P1：恢复左右、颜色/名称等多重发送者线索；P2 对齐头部布局。交易时间/联系方式是信息面差异，需核对公共 DTO 能力后决定，不在布局盘点中编造数据 |
| 消息输入/发送/未确认重试 | Android 输入+发送同排、最多4行；iOS `ClientChatPage.kt:54–59` 整行输入最多3行，按钮另排，可能再加同编号重试一行；宿主已有 IME 处理 | P1：375×667 键盘展开、3行输入、错误和重试同时出现时，消息列表仍可滚；发送/重试不被挤出。保持同编号重试，不重复新建消息 |
| 所有业务不可用/未登录/加载/错误/空态 | 各 Compose 页开头有 available/session gate；市场/仓库/交易/消息入口由宿主 provider 决定 | P0：公开构建必须真实显示不可用，受控数据不能声称真实业务验收。P1 所有状态应有清楚标题、解释、返回或重试，不能只展示悬空一句话 |

## 修复顺序与验收闭环

1. P0 作为每项改版约束：保留 OSS/full 隔离、账户独立状态、敏感输入临时性、真实最后确认及未知结果核对。没有发现需要修改稳定行为需求的已实现变化，本轮只新增审计文档。
2. P1 先处理固定 Row 与隐藏横滚动作（交易筛选、SCM 资料、仓库工具）、交易确认长内容、市场卡片/卖家长文本、消息超长摘要；这些有直接结构依据，仍需设备确认实际表现。
3. P1 再逐页对齐导航/标题/输入/主要动作/状态/列表的顺序，避免宿主与页内重复返回、表单及顶部状态吃满屏高；不把功能相同当作布局一致。
4. P2 统一 HUD/Material 卡片、文字字号与间距、法律标题层级、机库字段层级、消息头部视觉。涉及缺失数据的差异单列需求确认，不顺带扩展私有服务。
5. 验收矩阵至少使用 375×667pt、375×812pt，默认和放大字体、键盘收起/展开；每页覆盖未登录、不可用、加载、错误、空、多数据及长文本；录下顶部、中段、底部与所有确认弹窗截图。受保护页面使用已授权 provider 或明确受控 fixture，不执行真实提交来凑截图。

本轮验证：代码和历史附件清单只读检查完成；未构建、未运行设备测试、未核验在线账户或业务结果。最终页面一致性与无裁切结论待上述矩阵实测。

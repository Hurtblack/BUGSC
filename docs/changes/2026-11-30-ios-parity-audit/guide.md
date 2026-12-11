# A01 MobiGuide 本地工具与历史会话

## 实现边界

- 使用进程级 `ApplicationGuide.forHost()` 的唯一 `GuideSessionOwner` 与 `LocalGuideOwner` 保存配置、输入、会话、运行状态。宿主重建和页面fallback都加入同一个owner，不重新读取存档或创建竞争写入者。
- 保留既有 `MobiGuideProtocol.requestBody`、`responseText` 和 endpoint 形态；新增兼容 OpenAI function tools 的请求/回复处理。HTTP 和模型错误不再把原正文或上游错误message直接展示在UI。
- 五个工具沿用 Android `search_ship`、`search_blueprint`、`search_mission`、`search_mining`、`search_wikelo` 名称及只读 `term` 参数。它们读取实际打包资料与既有共享查询规则，不读取私有实现，不需要账号或模型Key。
- 本地查询可直接使用；模型也可请求这些工具，真实执行后按原 `tool_call_id` 回传。工具来源在UI单独标明；模型回答没有伪造的工具来源标识。未知工具返回明确不可用，不执行任何操作。
- 工具结果最多返回前5条并显示完整匹配计数；矿物产地示例最多5处且明确说明完整列表在查询页；12,000字符结果上限有明确部分结果提示，不把示例冒充完整资料。
- 每次模型回复最多4个调用；本轮最多4次模型请求、120秒完整时限；重复工具/关键词立即停止。模型回复限1MiB UTF-8、最终文字16,384字符，问题最多8192字符、工具词512字符；请求上下文超过1MiB明确失败。父取消和用户取消透传，晚到结果不能写入新会话。
- 不提供市场、资产写操作、SCM账号或私有在线工具，不以模型文本声称交易操作已执行。完整Android Agent能力仍受C01/C03–C06依赖，不以本批完成代表完整业务Agent已经迁移。

## 持久数据

- 独立普通本地文件保存历史、API地址与模型名称；API Key只在当前 owner 内存，不进入历史schema或日志。对话与诊断是不同数据。
- 最多10个会话、每会话40条消息、整个UTF-8文件1MiB；保留当前会话与较新内容，不截断单条消息。UI说明保留策略。
- Desktop与iOS使用临时文件+原子替换，读取先限制字节并严格解码UTF-8；坏类型、损坏、超限与读取失败均保留原文件并提供重试。保存失败保留旧磁盘快照，UI明确当前内容仅本进程保留，可重试保存。
- 进程唯一owner串行化保存并核对revision；已开始的原子写在取消后仍完成，重建宿主的后续新快照也经过同一队列，取消不允许旧结果恢复新会话。宿主scope取消不会销毁这条写入队列。
- 每次页面进入登记不透明lease；离页直接取消该页的HTTP/工具任务但保留会话、配置和未发送输入。新宿主先进入时立即使旧页工作失效；旧宿主晚到的dispose只关闭自己的lease，不能取消新页请求。阅读位置也在同一个lease门禁内保存，外部不能直接写位置字段，旧页的晚到dispose不能覆盖新页已保存的视口。
- iOS受控验收使用已有合法news验收UUID派生独立history目录；非法非空UUID返回不可用存储，不回退普通历史，也不使宿主构造崩溃。

## 验证

- RED由主代理统一执行：`parity-profile-owner-isolated-red2-20261130.log`缺GuideStore/GuideSessionOwner；`parity-assets-guide-red-20261130.log`缺共享toolRequestBody/toolResponse，均为新缺失实现的预期编译失败。
- 新增Owner7项、History4项、Shared协议3项、Desktop实际打包工具/原子存储2项；涵盖无Key本地查询、真实工具结果与id、取消旧回调、历史恢复/保留/坏数据与安全错误。
- 独立复核指出跨宿主owner竞争写和页面离开未取消两个P2后，新增 `ApplicationGuideTest` 四项。`parity-guide-registry-red-20261130.log` 6秒预期编译RED缺少registry/lease；修复采用进程唯一owner与页面lease，GREEN与真实UIKit跨Tab取消由主代理统一验证。
- 最终复核进一步发现页面在lease检查前无条件写视口；新增第5项A→B→B先保存19/78→A晚写2/4→C恢复19/78回归。`parity-viewport-cache-red-20261130.log` 3秒预期编译RED缺少三参leavePage；实现将视口保存并入受lease保护的关闭操作，复验由主代理执行，不重复已通过的无关工作。
- 本批不自行验收自己；GREEN、Native、Simulator和独立复核由主代理统一执行并记录。尚未以真实模型供应商、真实SCM服务或iOS真机完成验收。

## 稳定需求维护输入

新增本地只读工具、明确来源、历史保留与API Key生命周期、故障/取消保证，需要主代理在实际验证后更新稳定需求。未实现的完整在线业务能力不写成当前事实。

## A02 Android 实际注册工具差异盘点

以下为源码盘点和待实施设计，不是运行验收通过记录。依据 `app/src/main/java/com/euedrc/bugsc/agent/AgentChatFragment.kt:416` 的 `buildRuntime()`：本地工具与同名线上工具明确合并，再追加 SCM、应用工具与订单草稿工具，去重后共 **24** 个名称。未注册的旧工具不计入。A01 仅完成其中五个名称的打包数据路径；同名不代表线上行为已经对齐。

| Android 已注册名称及参数 | 盘点时 iOS 差异（A01） | 已公开契约与实施边界 |
|---|---|---|
| `search_ship(query/term)` | 仅本地，没有 Android 的线上搜索后完整详情 | `ClientCatalogService.search("ships",...)` + `shipDetail(id)` 已有。线上真实结果优先、失败回本地并标来源；在线记录权威字段不被本地覆盖 |
| `search_blueprint(term/query)` | 仅本地，无线上蓝图详情/合并 | 通用 `search("crafts",...)` 已有；C02 已补规范化 `catalogDetail`，A02 消费该契约，不读取原始 wire |
| `search_mining(term/query)` | 仅本地，无线上矿物详情/合并 | `search("mineables",...)`，详情已接同批 C02 公开规范文档；本地共享 `MiningCatalog/MiningPresenter` 可保留 |
| `search_mission(term/query)` | 仅本地，无线上任务详情/合并 | `search("missions",...)`，详情已接 C02；本地 `MissionSpecialFilter` 等共享规则已可用 |
| `search_wikelo(term/query)` | 仅本地，无线上 missions 查询/详情与本地关系补充 | 线上资源仍为 `missions`，不能假设独立 wikelo API；本地 `WikeloCatalog` 可保留 |
| `search_local_index(term)` | 缺失 | Android `AgentEntityIndex/AgentAliasNormalizer` 位于 Android 源集，不能直接依赖；可直接复用当前 QueryHomeCatalog/LocalQuerySearchEngine 的真实打包索引和 failedDomains，明确索引覆盖范围 |
| `search_online_ship(query,limit)` | 缺失 | 可直接使用公开目录 ships，limit 1–12；禁用 provider 零请求，不依赖 SCM 登录 |
| `get_online_ship_detail(id)` | 缺失 | `shipDetail(id)` 与完整 `ShipRecord` 已有；不得将有损 `ShipCard` 映射称为完整线上详情 |
| `get_online_component_detail(type,id)` | 缺失 | 盘点时缺契约；随后主代理与 C02 补充 `catalogDetail("components",id)` 规范化文档。A02 只消费该 typed 文档，默认 Unavailable；不推导 Android 原始字段或私有协议，type 不会被拼为私有请求路径 |
| `search_scm_blueprint(term)` | 缺失，但 Android 当前注册实现也受限 | Android `ScmBlueprintSearchTool` 调 `gateway.request`；`DefaultScmAgentGateway.request` 在 `ScmAgentTools.kt:90` 实际返回空 JSONObject。公开 Client 尚无 SCM 蓝图查询契约，不把工具注册视为可用数据，不复制旧路径或私有协议 |
| `search_scm_item(term)` | 缺失 | `ClientMarketService.searchItems(session,keyword)` 已有。复用 typed 物品 ID/名称；不暴露供应方正文 |
| `search_market(query/term,side,page,limit)` | 缺失 | `ClientMarketService.page` 已有，包括 BUY/SELL、分页、精确价格字符串；如 provider 可匿名则不额外要求登录 |
| `list_my_orders(side)` | 缺失 | `ClientMarketService.ownOrders` 已有；需要当前主 SCM 会话，限量结果并标实际分页/来源 |
| `list_my_market_activity()` | 缺失 | 市场 `ownOrders` + 交易 `page` 已有；只输出所需订单/状态/金额，不输出 mobile/email/token/头像或私有媒体 URL |
| `manage_my_order(action,orderNumber,unitPrice,remainingQuantity,status,expireTime,quality,confirm)` | 缺失 | typed `ClientMarketMutation.Update/SetStatus/QuantityAdd/Delete` 与现 owner prepare/confirm、未知结果 ledger 已有。模型参数 `confirm` **不授予提交权限**；需 UI 两步确认后使用真实 typed receipt |
| `list_warehouse_inventory(query,warehouse,page)` | 缺失 | `ClientWarehouseService.spaces/inventory` 已有；名称/ID歧义必须要求选择；quantity/reserved 为 Long，不走 Double |
| `manage_warehouse(action,warehouse,spaceId,location,item,itemId,inventoryId,quantity,quality,attributes,unitPrice,reason,note,description,isDefault,confirm)` | 缺失 | 公开空间/地点/物品/库存及 CreateSpace/StockIn/StockOut/Sell、规则与 owner review/confirm 已有。源对象重新读取核对、真实 idempotencyKey/未知写锁必须沿用 owner；只生成 proposal 不写 |
| `scm_sign_in(action=status/sign)` | 缺失 | `ClientScmWorkflows.signInSummary/signIn` 已有。status 只读；sign 先 proposal 与 UI 确认；不能沿用 Android 工具默认为 sign 的自动写行为 |
| `draft_scm_order(query,side,item,quantity,unit_price,quality,location)` | 缺失 | `ClientMarketPublishValue/Rules`、物品搜索和地点可用。Android 自然语言 parser/resolver 位于 Android 源集，尚不能 shared 直接调用；结构化输入可真实解析并生成 typed 草稿，缺/歧义字段追问，不编造 item/location 或照抄 JVM BigDecimal |
| `get_daily_wb(query,limit)` | 缺失 | 共享 `WbSession/WbRemoteProtocol` 与现 platformWbTransport 已有，可读取/刷新真实快照，必须显示 LIVE/CACHED/PACKAGED 与生成时间；失败保快照不能声称实时 |
| `get_hangar_timer()` | 缺失 | 共享 `HangarTimerSession/Engine/Sync`、`platformTimerStore/platformFetchTimerScript` 已有；读取现持久校准/真实同步来源，不自建不同默认时间冒充当前状态 |
| `get_rsi_inventory(query,type,limit)` | 缺失 | 当前 `AccountSessionOwner.rsi.inventory` 与共享格式化规则已有；工具只读现机库缓存，不重新登录/自动刷新、不访问 cookie；须标是否完整/缓存与来源 |
| `get_rsi_server_status(service)` | 缺失 | `ToolStatusRepository/ToolStatusCodec` 已有公开 RSI status feed 路径和缓存；实际新鲜/缓存/失败必须分开显示，不能默认正常 |
| `list_app_capabilities(query)` | 缺失 | 以实际装配 provider、当前启用工具定义和确实缺契约动态生成；不复制 Android 固定能力列表以免误称可用 |

参数来源：`OnlineShipAgentTools.kt`、`OnlineCatalogAgentTools.kt`、`AgentLocalSearchTools.kt`、`ScmAgentTools.kt`、`AppUtilityTools.kt` 与 `ScmOrderDraftTool.kt`。部分工具继承默认 `term` 参数；表中兼容别名来自各自 `run()`。Android 的业务阻塞包装、JVM JSON/BigDecimal 和 `ScmSearchTermExpander/ScmOrderDraftParser` 不属于现 shared API；可复用的跨平台领域规则为已有 `ClientMarketRules/ClientWarehouseRules/ClientTransactionRules` 与打包目录规则。

### A02 接线与安全实现（待 GREEN / 独立验收）

1. 进程唯一 `ApplicationGuide.forHost(services, accounts)` 幂等装配业务工具，继续保留现会话、配置、历史串行写队列和页面 lease；宿主替换或主 SCM 会话立即失效时取消旧请求/工具/proposal。匿名目录不依赖 SCM 登录。
2. `MobiGuideProtocol` 保留旧五工具默认 API，增加显式工具定义与通用有界参数对象。服务的实际 available 状态生成能力描述；未知工具、额外字段、坏类型、超长参数和禁用供应方均不触发副作用。round/call/响应限制继续生效。
3. 查询 executor 只用 typed 只读契约；业务写 executor 只能产出 `GuideProposal.Market/Warehouse/SignIn`。模型传 `confirm=true` 也不能提交。proposal 为进程内不透明当前代对象，不写历史，不序列化会话；切页/换号撤销。
4. Guide 预览 UI 调现业务 owner 的 prepare/review，第二次用户明确点击才 confirm；沿用现 owner 的源对象验证、权限、幂等与未知结果锁。回传实际 typed receipt/rejection/unknown，不解析 UI 文本猜测成功，不在结果未知时重放。主代理协调 owner 增加可选真实结果观察入口，Guide 不改其他业务 owner 文件。
5. 不将 Key、会话、验证秘密、请求头、供应方原文、mobile/email或私有媒体链接送入模型或历史；限定白名单业务事实。敏感业务工具结果及其模型派生轮次采用进程内暂存，持久历史仅保留明确的安全占位（不以隐式删正文伪造完整历史）。普通模型轮结束、离页、取消草稿、新建/恢复会话、模型地址/名称/Key变化均撤销本轮许可；生成待确认 proposal 的轮次仅保留到处理草稿。撤权同步关闭 coordinator 及旧票据，重新授权不能恢复旧草稿。主账户 `onPrivacyInvalidation` 与 `privacyGeneration` 同时绑定，RSI/SCM注销或同值重新登录也会撤销，不仅比较会话值。

### A02 验收门槛

先测试并由主代理执行 RED，再扩 schema/runtime。覆盖实际注入只读结果、Disabled 零请求、匿名目录不依赖登录、模型 confirm 零写、proposal 两步确认且真实 receipt、unknown 不重写、注销早于 UI 重组的立即失效、晚到回调、跨 Tab 取消、历史无凭证/秘密及协议兼容。真实供应方未装配/真实账号未输入保留明确待验；受控夹具不能关闭这些外部项。A02 全部完成须逐工具复验，不能以部分工具可用关闭整个条目。


### A02 实际实现与证据

- 新 `GuideBusinessTools/GuideUtilityTools` 已落地24名称的 typed 查询/能力说明/proposal 路由；缺供应方返回明确不可用，SCM蓝图保留 Android 默认空gateway这一确证限制。非飞船目录读取规范 `CatalogDocument` 并标 source/version；失败时使用真实本地关联数据，不覆盖线上权威字段。飞船详情保精确Long金额、有界子挂点/default component/关联resource与装备概要，并提示任何截断。
- `GuideProposalCoordinator/GuideProposalReview` 复用现有市场、仓库与签到业务 owner；第一次用户点击准备完整预览，第二次明确确认才消费票据。仓库使用 `ApplicationWarehouse.gateForSession` 的同一账号/服务写锁；市场沿现 process ledger。取消/未知结果不自动重放；实际 typed回执/rejection/unknown 单独显示来源，未靠UI字符串推断成功。
- 默认不向模型 advertise 私人工具，也不执行恶意私人工具调用。允许本轮共享后，SCM/RSI业务正文及模型派生回答只留内存，磁盘历史显示明确占位。旧许可上下文不能进入另一次许可或模型端点。白名单结果不含凭证、邮箱、联系方式、私有头像/媒体URL或上游原文。未登录的初始状态返回明确登录提示；只有执行中的身份变化触发取消。
- WB工具尝试真实刷新并保留实际快照和来源；状态工具区分新Feed/缓存/不可用。计时器工具每次实际调用尝试与页面相同的 `platformFetchTimerScript/HangarTimerSync` 上游同步，成功后复用 `HangarTimerSession` 保存才称同步成功；失败保留已确认校准并标本地/失败，没有校准时明确不可用。同步期间新增手动校准优先，取消与晚到结果不写存档，本地校准读取失败时即使取得有效上游也不覆盖未知旧存档。RSI库存类型采用 Android 的 Upgrade 完整正则、paint/livery/skin、package关键词和 canUpgrade 权限规则，避免凭宽泛 upgrade 字符串猜测CCU。
- `parity-guide-business-red-20261130.log` 为共享schema新API的实际编译RED。`parity-business-review-runtime-red-20261130.log` 38 tests / 12 failures 中，Guide的撤权再授权旧票据、取消草稿跨轮许可、非法edit数量/品质/有效期、RSI分类共6项明确失败；对应实现已返工。`parity-guide-boundaries-red-20261130.log` 3 tests / 3 failures 记录RSI同值重登、嵌套ship/component、未登录静默取消三项RED，随后已修复。
- 新增测试：`MobiGuideBusinessProtocolTest` 3项、`GuideBusinessToolsTest` 13项、`GuideBusinessBoundaryTest` 5项，共21项。主代理统一执行后续GREEN、Native、UIKit与独立复验；本代理未运行构建/Simulator，不能把当前可编译点视为通过证据。真实模型、供应方与账号未验项目继续保留。


### A02 计时器工具补齐

主代理确认 `get_hangar_timer` 属于本次24工具对齐范围，已补 `GuideTimerTool`，`GuideUtilityTools` 仅替换该分支。`parity-guide-timer-red-20261130.log` 为实际compile RED（缺GuideTimerTool）；独立 `GuideTimerToolTest` 7项覆盖真实同步保存后来源、失败保原校准、安全异常、无校准不造默认值、保存失败、取消与NonCancellable晚到结果、同步期间更新的手动校准。该补丁未引入新端点或原始协议，未扩展到未启用工具。GREEN与独立复验仍由主代理执行，本代理不自行认定通过。


### A02 计时器失败回退并发复核

独立复核发现：上游失败/超时直接回退请求前的A时，同步期间用户已保存的B或清空操作没有被读取，旧A会被误标“当前本地校准”。新增 `GuideTimerToolTest` 四项回归：失败后B、超时后B、失败期间清空、重新读取失败时只能标此前未核对快照。此时计时器测试共11项。主代理实际执行 `parity-timer-fallback-full-red-20261130.log`：11 tests / 4 failures，新增四项全部失败，原七项通过。随后已仅调整fallback为可取消地重读当前存档：成功读取B则使用B，明确已清空则不可用，只有重读失败才显示标注“此前快照/无法确认当前”的历史推算；整个回退路径不写存档。工具schema中的计时器描述也同步改为尝试上游同步并在失败后重读本地来源。该修复保持既有来源准确性和取消契约，不新增对外功能或稳定需求；后续GREEN/Native与独立复验由主代理统一执行。

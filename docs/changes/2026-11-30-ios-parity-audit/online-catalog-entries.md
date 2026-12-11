# C02 非飞船在线目录

## Android 可达行为与契约

公开 `OnlineCatalogLookup` 为蓝图使用 `crafts`、矿物使用 `mineables`，任务和维克洛使用 `missions`。每轮默认最多3个匹配并读取对应详情；维克洛先查原词，仅空成功时尝试移除“维克洛/维科洛/wikelo/兑换/怎么换”等词的第二候选。限流、繁忙、不可用不触发第二候选。

- 蓝图展示来源配方、制作时长、来源任务、版本；本地材料候选、完整品质曲线、任务掉率仍权威。
- 矿物线上补充阻力、不稳定性、分布、参考最高卖价及出售地点；本地产地概率和计算不被线上覆盖。
- 任务和维克洛线上补充组织、描述、可共享/可重复和版本；本地兑换关系不被改写。
- 当前Android部分页面会按稳定身份/严格名称匹配，把在线资料附加到对应本地详情，未匹配资料作为单独卡片。客户端提供独立在线查询Dialog，并把已成功读取的同身份蓝图、任务、矿物和维克洛兑换文档附加为本地详情中的只读来源section，不把在线命中误导航进本地计算页，不自动请求新的在线资料。

新增公开 `CatalogDocument`、事实/段落和 `CatalogDocumentResult`。DTO只有纯文本、资源和稳定ID、来源标签及可选名称/版本；不含原始HTML、JSON、endpoint、Cookie或凭据。供应方负责把上述公开Android字段映射到规范化DTO。`ClientCatalogService.catalogDetail`默认Unavailable，旧适配器仍兼容；默认公开服务零保护请求。

## 页面与缓存

蓝图、任务、矿物页面在现有参数后新增 `catalogService: ClientCatalogService = ClientOnlineServices.Disabled.catalog`；维克洛保留 `initialMaterialMode` 后新增同参数。在线查询明确由按钮提交，编辑词、离页和新查询取消旧工作，校验代次后才发布/持久化。一次查询只有一条失败提示，区分配额、繁忙、未提供详情与未命中，不把缺失的详情伪装成功。

页面只保留紧凑入口，结果放在稳定Dialog中显示已提交关键词、最多3项、来源、保存时间及本次在线/已缓存标记，避免横屏时在线结果把本地weight列表挤为0。实时性由客户端状态控制，不由供应方来源标签决定。来源事实和段落只读，始终保留原本地列表、筛选、计算及详情入口。默认服务禁用时明确说明本地仍可用。

每个宿主持有独立page lease；按钮提交、重试、词变化取消和宿主dispose均通过该lease校验。旧宿主晚到的effect/dispose不能取消或替换新宿主查询，不能以面板独立无条件cancel绕过宿主生命周期。

详情附加使用共享纯身份规则：先限制同resource，再匹配稳定ID/Android实体键；没有稳定命中时，仅比较规范化的明确中英文名称别名（来源命中名称可补足文档可选名称），不使用标题、模糊包含或第一条命中猜测。一个文档对应多个本地条目、多个冲突文档对应同一本地条目时不任意附加。身份索引独立加载失败只省略在线补充，不能禁用仍可用的本地详情。维克洛任务资料只附加到对应兑换详情，不把同名材料误当任务。

每个目录种类保存最后一轮成功的最多3项规范化资料，Desktop/iOS使用有界UTF-8读取、schema校验和同目录临时文件原子替换。新owner可不发起任何保护请求恢复这份缓存；有效详情5分钟内重复命中不请求详情，过期失败保留原保存时间与缓存标记。缓存读取/写入失败不禁用本地资料；失败写入不冒充已持久化成功。准备文件后再次核对当前代次，旧请求不能提交缓存，临时文件在取消后清理。

iOS缓存跟随已有合法UUID验收namespace；非法非空namespace返回安全失败的存储对象，不回落普通目录。缓存仅包含公开目录显示资料，无账户输入或会话值。缓存容量明确限于每种目录最后3项，不声称保存全部历史目录或供应方协议缓存。

## 验证与待验

- 主代理实际compile RED：`parity-transactions-creation-red-20261130.log`缺CatalogDocument/OnlineCatalogEntryOwner等；该日志原本拟测交易创建但被本批缺类型阻挡，因此只用作本批RED，不算交易runtime证据。
- Guide复用的规范化组件文档范围新增后，主代理实际runtime RED：`parity-catalog-components-red-20261130.log`执行2项、身份/来源校验中components断言1项失败，再仅放行该资源。未新增组件目录页、网络实现或私有字段。
- 独立审查发现旧面板无条件cancel会越过page lease、横屏内联结果可能挤掉本地列表。`parity-catalog-lease-red-20261130.log`实际compile RED缺持lease辅助后，实现宿主Access统一校验，并把结果移到Dialog；相关runtime及横屏UIKit待主代理复跑。
- Android可达操作复核发现尚缺同身份本地详情附加。主代理实际`parity-catalog-identity-red-20261130.log` compile RED缺`CatalogLocalIdentity`/纯匹配helper后，实现四域来源section。新增shared身份5项、client只读复用1项回归；纯匹配检查resource、稳定ID优先、中英文canonical、多个本地/线上歧义与坏来源，client确认不增加请求且旧lease不能读取新宿主资料。最终GREEN/四域运行验收待主代理。
- 独立复核发现真实打包任务`b9144071-cf16-4012-a33f-a39d42cdc260`与`0366d1ca-40fc-41af-a6bf-a335fe4b51e4`等共用英文标题。旧逻辑仅给选中任务补完整别名，会把歧义误当唯一。`parity-mission-identity-red-20261130.log`实际compile RED缺摘要身份字段/测试可见函数后，任务轻量摘要统一携GUID、debugName和中英文标题，所有候选使用同一身份投影。历史/混合摘要身份不完整时全体只允许GUID匹配；内部missions摘要格式版本令旧任务索引重建，manifest严格校验、其他目录与用户数据不变。新增真实打包同名任务、历史索引迁移及共享摘要兼容回归，运行结果待主代理。
- Shared覆盖Android资源/维克洛候选、来源身份与显示预算；Client覆盖显式提交、limit3、详情缓存、过期失败回退、默认未提供详情、限流候选停止、晚到取消、冷owner缓存恢复和存储失败。Codec覆盖类型/schema/深度和兼容可选字段；Desktop真实临时目录覆盖冷读取、目录隔离、丢弃写与坏UTF-8。iOS单独校验验收目录隔离。
- GREEN、Native链接、Simulator受控页面和独立验收由主代理统一运行后记录。这里未把静态检查当运行通过。
- 真供应方适配包/显式装配未提供，不能推导私有wire或用夹具关闭真实来源待验。现有仅实现search/shipDetail的provider会准确显示通用详情未提供；其余纯客户端入口、契约、取消和缓存不因该依赖而整体阻塞。

# 查询与工具首页批次

对应 Q01、Q02、T01；T02 由主代理接入官方系统打开动作。

## 实现

- Android 原 `QuerySearchEngine(AgentEntityIndex)` 保留接口，委托 shared `LocalQuerySearchEngine(List<QueryEntity>)`。`QueryDestination` 与结果类型保持原包名；归一化、评分、排序、去重和短词模糊匹配规则沿用本轮起点源码。JVM 使用 `Normalizer.Form.NFKC`，iOS 使用 Foundation compatibility composition。
- 新增 `QueryHomePage(onOpen: (QueryDestination, String?, Boolean) -> Unit, modifier)`；搜索打包飞船、蓝图、任务、矿物与维克洛摘要，失败域单独提示并可重试。回调第三参表示维克洛材料浏览模式；普通功能入口和兑换命中为false。准备目录期间仍可搜索功能入口。不读取全量飞船槽位或全局装备。
- 页面回调将稳定ID转换为目标页可搜索的原始名称，避免把矿物GUID/飞船ID直接填入只按名称匹配的搜索框。SCM市场/仓库缺真实provider，模块及命中项明确禁用，不误路由其他页面。
- 最近搜索为8条、trim、大小写不敏感去重；iOS普通设置与Desktop Preferences持久化。读取错误不伪装空历史，不自动抹掉损坏值；写失败保旧并显示重试/清除。
- `ToolStatusPanel` 从固定官方RSS匿名获取事件，解析置于shared并复用既有Ksoup SAX/XML模式，不新增依赖。显示平台、PU、AC、时间及“依据事件订阅推断”说明；没有可用来源时显示未知。缓存/刷新区别可见，失败保留此前快照并可重试。
- `https://robertsspaceindustries.com/en/account/reset` 与现Android角色修复目标一致；iOS须显式打开官方页面，由用户在网页登录及确认，不声称浏览器实际加载完成或共享登录cookies。

## 测试与证据

- 主代理统一串行运行Gradle，避免并发写构建目录。
- RED：`LocalQuerySearchEngineTest` 缺少新shared类型；`RecentSearchStoreTest`、`ToolStatusTest` 缺少对应client实现。主代理已确认这两批编译RED（日志见总verification）。
- 初次实现曾误用另一Ksoup包，主代理编译暴露后已改为仓库固定的 `com.mohamedrejeb.ksoup` SAX模式，未新增库。
- 新shared测试覆盖全角、标点、多字段别名、有限中英文错字、短词排除、确定性排序与任务/模块路由。client测试覆盖历史重启/去重/上限/失败保旧/损坏保留，以及RSS活动事件/Resolved边界/无效响应/缓存来源与刷新失败。
- 本机2026-11-30对官方RSS的Python HTTPS探测返回URLError，未取得生产feed；没有关闭证书校验，不声称生产源成功。
- 真实RSS形状补充回归在 `parity-first-client-green-status-red-20261130.log` 实际失败：Ksoup把显式自闭合`atom:link`也标为implied。修复只放行非结构元数据叶节点，RSS/channel/item/title/description仍拒隐式闭合，避免截断响应被当成有效正常状态；相同测试待主代理复跑。
- iOS 首轮 Native 编译发现 Foundation 的 compatibility composition 是扩展属性，原显式导入不全。查本机 Kotlin/Native Foundation klib 元数据后补入扩展属性 import；新增2项iOS专属测试覆盖全角/连字/分解音符及canonical身份，后续Native编译已越过该错误，实际运行待统一验收。
- 查询/工具普通设置新增受控验收隔离。nil保留原键前缀，合法UUID捕获并小写规范化到独立前缀，非法non-null返回操作安全失败的settings对象，factory不在composition抛异常且不触碰普通设置。`parity-native-prefix-red-20261130.log` 6秒编译RED确认缺helper后实现；新增2项Native测试只写两个随机验收空间并清理自身测试键，不修改普通搜索历史。最终GREEN由主代理统一记录。
- 独立复核发现维克洛材料命中丢失浏览模式，导致“钛 / Titanium”被送入兑换查询后无匹配。`QueryHomeMaterialRouteTest` 用真实打包资源及临时SQLite验证完整加载→搜索钛→材料模式=true，并验证真实Polaris兑换与模块为false；`parity-material-route-red-20261130.log` 1秒预期编译RED后增加material identity集合、三参路由回调及目录factory测试注入，不修改共享enum或Android行为。主宿主和Wikelo初始模式由主代理接线，GREEN/Simulator另验。
- GREEN、iOS编译与Simulator实际UI由主代理记录；本文件不预填通过结论。

## 集成与所有权

本agent仅修改Android查询委托，并新增shared查询/状态规则、client查询/工具状态文件及对应平台设置适配、测试。未修改主宿主、SectionHomes、其他目录页、构建配置、Swift宿主或XCUITest。主代理将查询首页纳入SaveableStateProvider，向现有目录页传initialQuery，并把ToolStatusPanel插入Tools布局。

## 尚未完成

独立需求/质量验收未进行；生产RSS可达性与Simulator交互需分别记录。公开模块缺少私有能力时不为SCM入口提供假成功。

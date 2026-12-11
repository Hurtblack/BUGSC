# 个人中心与机库展示批次

## 范围与静态复现

- R01：原 shared `RsiHangarItem` 只保留身份、名称、价格、状态、保险、页码和权限；原 ProfilePage.InventoryCard 无图片/详情。图片、日期、包含与子物品等源字段在解析时丢失。
- R02：原 `priceCents / 100` 整数除法截断小数；原机库解析的 `Double * 100` 再转Int也会使0.29等金额丢分。本批改为十进制字符串转整数分，零价与未知价分别保留。
- P01：原个人中心只有账号标识，没有公民资料。Android已有公开GraphQL account与citizen页面读取，适合提取独立共享模型/解析；账户会话和缓存由主代理接入。
- P02/P03：个人中心为主代理提供法律文档与诊断回调，不自行写宿主/构建配置。

## 约定接口

- `RsiCitizenProfile` 保留displayName、handle、avatarUrl、referralCode、enlistedAt、location、fluency；缺失保持空值。
- `RsiCitizenProfileParser.parseAccount` / `parseCitizen` / `merge`；GraphQL account字段优先，公开页面补齐其余资料。
- 机库追加默认字段以兼容旧构造：imageUrl、date、contains、subItems、upgradeData、priceAvailable。
- 匿名图片复用图片agent提供的`CatalogImage(urls, description, modifier, maxEdge=384)`；验证码字节使用有界解码，保持账户请求隔离。
- ProfilePage新增默认回调`onOpenLegal:(String)->Unit`与`onExportDiagnostics:()->Unit`，保持旧调用兼容。
- 版本由`versionLabel`传入；列表与按物品ID保存的详情滚动状态独立，宿主两个入口分别提供SaveableStateProvider。
- `RsiAssetProtocol`复用Android已启用的官方三动作请求体、根页meta CSRF；响应保留显式成功和受限安全code，不回显上游正文。`RsiAssetActionsCard`先输入、再核对、最后明确确认；一次性票据阻止重复确认。密码与收件人输入不使用可保存状态。
- ProfilePage的`onAssetAction`默认null；宿主显式提供回调和`assetEnabled/assetBusy/assetStatus`才有可执行入口。缓存库存不能直接授权资产动作。真实来源/账户/资产操作不由夹具代替。

## TDD与验证

主代理已确认`parity-query-profile-red-20261130.log`中RsiHangarDetailTest/RsiCitizenProfileParserTest因缺新API编译RED，之后才实现。测试覆盖源图片、日期、完整子物品、签名URL、精确分、零价/未知与旧缓存兼容、严格账号字段、来源资料合并和非活动HTML排除。

R03的`parity-assets-guide-red-20261130.log`也先因缺RsiAssetProtocol/Action/确认票据API编译RED，之后实现。RsiAssetActionsTest覆盖三请求体、CSRF、安全错误、单票消费/取消/旧票/权限变化、非法输入和Giftable不能当作未领取礼物。

GREEN、Native和真实Simulator交互由主代理统一运行与记录；尚不在本文件宣称已通过。

自审额外回归：`parity-citizen-denial-red-20261130.log`实跑5项中1项失败，指出script标签上的明确来源拒绝标记被忽略。之后修正标记检查为仅忽略已经处于非活动子树中的元素，保留普通script内部假字段排除；等待统一GREEN。

真实UIKit额外RED：`parity-ui-additional.log`的`testParitySyntheticAssetRequiresFinalConfirmationAndSendsOnce`在输入临时夹具密码、点击核对后确认Dialog消失，没有出现最终确认按钮，也没有发出资产POST。修复只涉及资产Dialog交互：增加明确的“收起操作键盘”和输入法完成/下一项动作；核对前使用Dialog自身的FocusManager清焦并隐藏键盘；禁止外部区域点击关闭，保留显式取消和Back取消。未改变确认票单次消费、临时输入生命周期或owner提交逻辑。等待主代理以同一实际UIKit用例复验，不将该修复当作已经通过。

后续稳定按压与密码标签等待仍出现第二空Window；不能仅归因于SecureTextField或键盘，具体原生呈现原因尚未实证。结构修复将Dialog、gate和临时form输入移到`InventoryDetail`稳定composition；Lazy操作卡仅发送打开回调，不再拥有这些状态。详情销毁时显式清空密码、收件人和确认票；仍不使用saveable、磁盘或进程全局状态。没有改owner、Swift测试或提交协议，交主代理继续真实UIKit复验。

## 边界

不接触.private；未自动进行真实赠送/融解等写操作；不将合成资料与图片称为真实账户验收。资产POST取消/超时不得自动重试，应先刷新机库核对。

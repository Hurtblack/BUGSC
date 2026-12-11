# C04 市场与我的挂单

## 来源与范围

仅依据当前可达 Android `MarketFragment`、`MarketDetailFragment`、`MarketOrderEditFragment`、`MyMarketOrdersFragment`，以及公开 `MarketOrderDataSource` / `MarketPublishDataSource` 和 DTO / 校验规则。未读取 `.private`，未编写 HTTP、签名、认证或上传协议。

- 市场列表区分出售/求购，默认每页10项、关键词检索与挂单详情；我的挂单每页20项，可筛全部/出售/求购。
- 新挂单包含类型、交易地点、上架/下架、7天/14天/永久、多物品及各项数量、单价、可选品质。数量必须为正Int，单价为精确正十进制，品质为空或0–1000；重复物品和不存在的地点不得提交。地点选择使用来源地址树的叶节点。
- 编辑保留原上下架状态，修改单价、剩余数量、有效期与可选品质。管理动作包括上架、下架、补数量和删除。Android没有独立“取消挂单”服务方法；取消是预览/编辑取消，交易取消属于C06，未发明额外挂单协议。
- 多物品挂单的供应方适配需要先建物品清单再建挂单；清单标题沿用首物品名与总项数、最多50字符。任一步未知结果均不可重复提交。
- 物品图片包含审核状态读取与上传。审核中不可重复上传；读取失败不伪装“暂无图片”。Android以MIME检查JPG/PNG/WebP，再按MIME选择`.jpg`/`.png`/`.webp`后缀，不靠原文件后缀推定内容。

## 契约与页面

新增 shared `ClientMarketService` 及来源中立DTO、请求、结果与变更类型，均在`com.euedrc.bugsc.client`包，不影响Android同名类。公开宿主默认`market=null`，只有明确注入且available时启用。

所有服务调用显式传`ScmClientSession?`。公开市场读取可以匿名；我的挂单与写操作由owner校验登录状态，服务仍须执行服务端权限检查。金额使用十进制字符串，不经过Double转换。未知错误只有安全分类，不把异常正文、地址或凭据传到用户界面。

`ClientMarketPage(service, session, modifier, onTrade, onContact, onPickImage, owner, initialOwnOrders)`包含公开市场、我的挂单、完整来源详情、创建与编辑表单。交易/联系通过可选回调交给C06/聊天；页面不直接创建交易。

`onPickImage`默认null时明确显示当前版本不可选择上传；接入时只接收一次系统选择的字节/MIME/文件名。客户端上传字节预算为8MiB（`CLIENT_MARKET_IMAGE_MAX_BYTES`），这是本机内存预算，不代表已知的服务端上传限制。没有永久文件写入、照片遍历或自动上传。选择后先有界解码并显示确认预览，第二次明确确认才调用供应方。

目录图片调用供应方`media(session, originalUrl)`取得字节，再复用现有有界解码与生命周期取消；不猜测SCM媒体host、不向通用匿名/资讯会话复制账户Cookie。

## 事务、读取与确认

- 读操作按账户与通道代次保护，取消和晚到结果不得发布。分页追加使用已提交的筛选/关键词；失败保留旧完整结果与页码，重试精确复用失败请求。
- 创建、修改、上下架、补数量、删除、上传都先冻结完整预览；取消零请求，消费当前预览一次后才能调用服务，重复或旧预览不得提交。
- 写结果未知或提交后离页取消必须锁住重放；只有显式刷新我的挂单并由用户确认已核对后，才允许重新准备操作。锁须按供应方引用身份与账号保留在进程内，不能因页面owner重建消失；不落盘、不持久化秘密。
- 发布与管理失败不乐观改写旧挂单。成功只展示供应方实际返回的编号；缺少编号时提示刷新查看，不从同名挂单猜测新编号。

## 验证

- 初始shared DTO/校验、client owner测试的缺类型RED由主代理实际运行确认，见`parity-market-rules-red-20261130.log`和`parity-workflow-red-20261130.log`。
- 新增跨owner未知/提交中保护及上传专属核对三项回归。首次尝试被跨模块smartcast和测试泛型阻挡；再一次发现deferred用例在预期断言失败前未释放NonCancellable gate，已改为finally释放/join，挂起轮不算有效RED。最终`parity-business-runtime-red2-20261130.log`实际执行到市场三项并全部失败后，才实现进程CAS ledger。
- Ledger按供应方引用与稳定账号身份保存写ticket、revision、in-flight/unknown；不保存密码、token、图片字节或协议内容。离页/换号取消前将不确定操作锁定，旧回调不能清锁；新owner与同账号刷新token也不能重放。普通挂单与上传分别要求开始于Unknown之后的对应资料刷新，再由用户确认核对；刷新本身不自动清锁。最终GREEN由主代理统一记录。
- 市场owner注册主账户即时失效桥，主账户退出/换号时先清旧UI状态并取消旧请求；读取、媒体与写入前后均核对当前主会话，不等下一次页面重组。销毁时注销注册；失效不清除同账号未知写ledger。
- 独立审查发现离页把结果标记为Unknown后，NonCancellable供应方写仍可能执行；也发现上传Success后的审核读取窗口仍可复用旧快照。`parity-business-review-runtime-red-20261130.log`实际执行38项、12失败，市场新增physical两项与上传两项均真实失败后再返修。Ledger保留独立physical占用直到协程真正完成（含取消前未运行的job）；占用期间不能ack或新写，只有写真正结束后开始的对应刷新才能人工核对。上传按服务/账号/物品保留代次，审核读取立即失效旧快照、读取中禁止上传，预览确认须匹配当前读取及上传代。跨owner上传快照额外用例此前未跑，不记为RED，等主代理实际GREEN。
- `parity-market-decimal-red-20261130.log`实际执行5项、精确十进制边界1项失败后补上Android BigDecimal的有符号Int scale边界校验。独立Java探针确认`1e2147483648`可表示、`1e2147483649`不可表示，因此修正最初测试的该边界，保留另外两个真实溢出失败样例；不经过Double、不猜测服务端金额上限。新增边界回归及ledger最终GREEN待主代理运行。
- 稳定要求覆盖：精确金额与完整表单、匿名读/登录写、预览取消与重复确认、原分页重试、换号晚到保护、未知结果人工核对、跨owner锁、上传审核与选择边界。
- 实际市场/供应方、真实账户、真实发布/删除/上传均未验。受控服务、Native、Simulator和独立审查结果不得互相替代。

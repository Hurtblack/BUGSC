# C03 SCM 可注入账户工作流

## 公开契约与真实依赖

此前把C03–C06整体归为“缺供应方接口”过于笼统。Android公开`AuthDataSource`已经声明注册、找回、改密、图片验证码、邮箱验证码、完整资料、签到与退出；本批据这些应用侧契约迁移，不读取.private、不复制HTTP地址、加密或私有协议。

新`ClientScmWorkflows`位于shared的client命名空间，包含available、login及captchaRequired（查询失败安全侧需要验证码）、captcha/verify/sendCode、register/reset/change、profile/signInSummary/signIn/logout。已登录操作显式传入当前ScmClientSession。供应方需要实现这些typed方法与取消责任，提供适用目标的导出工厂；生产网络、会话更新、挑战真实性和服务成功仍须真实包与用户参与验证。

无provider或available=false时无可用输入表单、不请求验证码、不恢复或伪造SCM结果。ScmAccountService.workflows默认null与宿主路由由主代理整合。

## UI与状态

- `ClientScmWorkflowPage(service, session, route, onBack, modifier, onAuthenticated, onLoggedOut, onNavigate?, authenticationKey?)`提供LOGIN/REGISTER/RESET_PASSWORD/CHANGE_PASSWORD/PROFILE。新增导航回调可选，无回调不显示无效导航按钮。
- 页面owner输入均为普通内存状态，离页/换账户取消请求并清密码、邮箱码、验证码图片和opaque proof；旧代回复不能发布、保存或调用认证回调。主账户owner通过acceptScmSession统一代次与安全存储，不由新页面绕过。页面owner由service/route/authenticationKey/session共同确定，认证与退出回调固定捕获创建时的attempt与session，不把旧owner的晚到结果转交新attempt回调。
- 登录先按邮箱查询是否需图片验证（异常默认需要）；点选验证成功才携带opaque proof。邮箱二步验证只在请求该步骤时发送code；该账户需要图片验证时取得新图片，保持Android的新设备/无效邮件码行为。
- 登录与发送邮件在调用provider前一次性消费当前图片proof，同时清空图片、点选和“验证通过”状态；失败、异常或未知结果均不可复用，须取得新图片。注册与找回发送邮件成功后按60秒倒计时再允许重新发送；不把仅点击发送按钮当成功。输入/资料、响应失败均不把提供方原始错误正文显示出来。
- 图片提示词、原始图坐标由typed provider提供；默认310×155保留既有Android格式。fit-center触摸按原图转换，空白留边不算点。原图Base64解码与现有有界PNG/JPEG/GIF/WebP解码在后台，失败显示换图/重新点选，失败不自动循环换图。
- 资料保留全部公开字段：昵称、头像来源、邮箱、mark、RSI验证、赞助等级、挂单数、组织、注册时间、信誉、订单上限及用户组；签到来源摘要与实际签到结果分离。退出点击立即使页面请求代次失效、清输入和本地session并同步回调主账户清理，busy不阻止退出。随后在独立应用scope捕获旧session执行最长5秒的协作式远端best effort，失败或离页均不恢复本地登录态，也不发布任何新会话或页面结果。
- SCM头像通过注入workflow provider的media(session,url)获取，保留有界解码与重试；匿名目录图片源规则没有被放宽。供应方实际媒体鉴权/CDN仍待真实验证，文字资料成功不等于头像真实成功。

## 安全与验证

- shared只新增应用侧DTO与抽象service，不新增真实HTTP；没有持久化密码/邮箱码/proof，没有自动注册、改密或真实签到请求。
- 认证成功返回的session必须为登录态、有正用户ID且邮箱与当前提交相符，再交主账户owner持久化。资料返回ID必须与当前session匹配；换号/关闭页面拒绝晚到结果。
- 最小tests-only RED为`parity-workflow-red-20261130.log`：新Workflows/Profile/Owner等缺失导致compileTestKotlinDesktop失败，之后实现。包含共享坐标/公开mail枚举/opaque输出及owner不可用零请求、点选登录、一次proof与倒计时、换号晚到清理测试。
- GREEN、Native与真实UIKit由主代理统一执行，不将注入夹具验收当作生产服务成功。生产供应方包、真实验证码、账号安全状态及头像CDN仍待验。

## 可继续迁移的其余业务

- 仓库公开WarehouseDataSource已足够迁模型、空间/地点/分页/质量/入出库/上架UI、幂等key与确认；生产provider才外部依赖。
- 市场MarketOrderDataSource、MarketPublishDataSource和TransactionDataSource已有DTO、表单校验与动作策略。KMP需隔离org.json、BigDecimal和File，不能以Double替代既有精确写入金额，不能把这些本地适配工作当供应方阻塞。
- ChatClient/Socket/Inbox目前是固定空/断开stub，AppServices没有chat注入槽；现有签名/ChatModels足够先做可注入列表/历史UI，但真实WS ticket、连接、发送确认语义需要供应方。不能把Android聊天壳当作已验证完整功能，也不能沿用stub的空数据/Unit结果伪装在线成功。

## 独立审查返修：认证与凭证生命周期

- 实际RED：主代理 `parity-business-runtime-red2-20261130.log`，本模块两项logout与两项proof测试均真实执行失败。此前悬挂被终止的运行不计RED。
- 新测试分别覆盖：远端退出未完成前本地立即清理、离页不取消远端best effort、资料busy时退出与拒绝不协作的晚结果；登录和发送邮件在远端挂起时已消费proof，并分别验证失败码/异常后第二次提交不重放proof。
- deferred夹具均在finally释放；不协作旧job在清理路径join，等待开始有5秒上限。主代理统一执行GREEN、Native和UIKit，本记录不把尚未取得的运行结果列为通过。
- 本批修复已授权的安全/账户生命周期契约，长期requirements由集成主代理统一审计，不复制真实凭证或服务错误正文。

### 主会话同步失效

- 新增主账户集成用例 `mainAccountInvalidationClosesOldWorkflowBeforeRecomposition`，同一主provider分别执行退出与换userId，验证重组前已清临时秘密、不协作晚到资料不能发布、旧owner不再调用provider。主代理实际RED为`parity-business-invalidation-red-20261130.log`，该测试真实失败后再接生产。
- workflow owner初始化向`ClientBusinessOwners`注册`close`，主账户注销、换号、退休同步使旧owner失效；关闭幂等并注销回调。已登录业务在请求与结果发布前均核对主session authority。匿名登录/注册保留主opaque attempt门禁，不因无已登录session而被拒绝。
- 集成测试finally释放不协作夹具并join、关闭owner、退休主owner取消authority、取消scope。后续GREEN由主代理统一运行。

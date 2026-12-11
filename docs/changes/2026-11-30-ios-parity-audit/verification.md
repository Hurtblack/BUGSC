# 执行与验证

## 起点与环境恢复

- 2026-11-30：用户批准实施。初始分支 `codex/windows-desktop`，存在大量既有 tracked/untracked 改动；未提交、不改暂存区。
- 起点803个源码/文档/资源文件SHA256与git status保存在本机 `/Users/hurtblack/Library/Caches/SCMobiGlasParity/20261130/evidence/`；不将全部历史差异当成本轮修改。
- 构建卷和Xcode镜像处于已附加但未挂载状态；普通 `diskutil mount` 两次失败。分别正常detach再attach后，`SCMobiGlasBuild` 与只读 `FP80-Xcode` 挂载成功。未删除缓存、格式化、强制卸载或修改系统默认Xcode路径。
- 后续命令显式使用 `/Volumes/FP80-Xcode/Xcode.app/Contents/Developer` 与原Gradle缓存设置；Android仅执行OSS测试/构建，不启动Android模拟器。构建卷容量不足时正常停止专用模拟器/Gradle、detach后将现有镜像扩容为20GiB并恢复；未清除用户数据。
- 最后一轮UIKit在Kotlin framework链接时发生libtool errno28，尚未启动任何测试；真实原因是构建镜像所在FP80外盘仅2.3GiB空闲（内部APFS仍有9.6GB）。停止Gradle和专用Simulator、正常detach后，将现有14GiB稀疏镜像复制到本机缓存目录再挂载，保留外盘原镜像，不清库、不删除缓存或用户数据。恢复后重新构建并运行，失败日志 `parity-ui-delivery.log` 保留为构建失败证据。

## 差异盘点

主代理完成四主Tab、Android可达导航、iOS宿主与服务装配、本地工具、目录、账户、业务和图片链路的静态盘点。差异矩阵区分确认缺失、静态缺陷、待复现与平台差异；尚不构成运行验收。

## 分工与修复

- `image_repair`：图片加载/解码/重试、真实100i选源修复；MobiGuide工具/历史/模型业务草稿、应用级owner/page lease、在线飞船和仓库。
- `query_tools`：共享查询规则、全局首页/最近搜索、RSI状态订阅、市场、规范在线文档/同身份补充及独立磁盘索引升级。
- `profile_hangar`：机库解析/详情/图片/金额、公民资料、资产确认、iOS本地通知与SCM账户工作流；并独立审查未参与实现的Guide与主代理业务。
- 主代理：差异盘点、公共typed接口/宿主集成、账户缓存/代次、诊断/法律/版本/角色修复、交易/消息及图片选择器、Swift隔离夹具、统一构建/实际运行和稳定需求。
- 无并行修改同一文件。未运行真实账号、资产或模型供应商请求；私有服务不伪造成功。

## 自动化与Simulator

证据根：`/Users/hurtblack/Library/Caches/SCMobiGlasParity/20261130/evidence/`；Gradle日志使用 `/Volumes/SCMobiGlasBuild/evidence/`。

当前已实际执行的代码验证（后续代码变化必须重跑相关检查）：

| 证据 | 实际结果 |
|---|---|
| `parity-route-frame-final-green-20261130.log` / `route-frame-final-jvm-results.json` | Shared264、Client347、Android OSS474，共1085项，零失败/错误/跳过；OSS APK、shared/client Native测试链接通过，41s |
| `native-client-route-final/result.json` | 专用iOS Simulator实际执行283个不同用例，零失败且正常结束；现有Apple Development签名宿主中Keychain往返通过，Foundation网络使用59346/59347 loopback夹具 |
| `native-shared-final-delivery.log` / `.json` | 专用iOS Simulator实际执行262个不同用例，零失败且正常结束，exit0；含Foundation NFKC与在线文档身份规则 |

以上为修复任务别名歧义、100i备用选源、ships旧索引升级及飞船入口首帧的代码cohort；均实际运行而非仅链接。最早950项/179项和中间1078项/258项的记录留在原日志，不作为最终交付数字。

真实RED与返工证据保留，未改写为通过：初始缺API编译失败，缓存覆盖/孤立删除/补充字段合并运行失败，SCM验证码消费/退出/主账户旧回调，市场物理在途/图片版本、仓库换号失效、交易创建锁与Guide权限/参数边界等实际失败；最新 `parity-timer-fallback-full-red-20261130.log` 为11项中4项失败，修复后 `parity-reviewed-client-green-20261130.log` 全部通过。`parity-catalog-identity-red-20261130.log` 为缺同实体匹配API的编译RED。各批次详情见对应专题文档及原日志。

UIKit实际运行结果（不同cohort不得相加为一次完整通过）：

| 结果包/日志 | 实际结果 |
|---|---|
| ParityFirst / parity-ui-first.log | Guide本地工具/历史20.845s、WB局部重试/后台11.272s通过；搜索时序、诊断分享和验证码焦点失败，后续修复复验 |
| ParityFocus / parity-ui-focus.log | 3/3通过：搜索实体/最近记录/重启21.488s；法律长文/分享32.072s；公民头像/机库详情/精确分/取消资产表单47.082s |
| ParitySearchShare / parity-ui-search-share.log | 搜索21.210s和真实可见可操作的系统分享Copy28.516s通过；材料测试预期错误Titanium改为实际钛，后续通过 |
| ParityReviewed / parity-ui-reviewed.log | Guide横屏10.375s、竖屏18.309s和RSI完整机库分页/缓存/退出重启126.144s通过。材料存在真实Lazy列表崩溃，补稳定key/contentType后复验；资产Dialog状态移至稳定详情宿主 |
| ParityFinalFlows / parity-ui-final-flows.log | 实际iOS通知授权、替换、取消与重启恢复28.133s通过；其余失败保留原证据 |
| ParityAssetTools / parity-ui-asset-tools.log | 2/2通过：服务离线重试+官方角色修复系统浏览器往返11.618s；合成资产二次确认43.438s，`asset-confirmation-trace.json`实际记录POST仅一次 |
| ParityLocalRegression / parity-ui-local-regression.log | 蓝图39.587s、BUG投稿117.155s、矿物56.236s、资讯坏图重试29.088s、资讯后台44.117s、完整正文82.635s、配装98.188s、维克洛46.058s通过；任务标题与材料期望的测试错误后续修正 |
| ParityBusinessReviewed / parity-ui-business-reviewed.log | 8项中3通过：任务全部蓝图奖励/返回130.448s；SCM点选登录、资料头像、签到、退出冷启34.930s；材料全局搜索与路由11.083s。4项业务被测试脚本的弹窗背景Tab/可变输入label定位打断，已修脚本待重跑；真实100i图片45s未加载，保留失败态，继续排查 |
| ParityBusinessFinal / parity-ui-business-final.log | 5项中4通过：市场75.056s、交易消息52.409s、仓库33.829s、在线3项/横屏关闭/同身份本地详情补充/离开恢复48.998s。Guide实际双确认与供应方回执已出现，但测试预期文案错误失败92.044s；修正为实际typed结果文案后单独复跑 |
| ParityDeliveryRestored / parity-ui-delivery-restored.log | 6/6通过：Guide实际受控模型协议草稿→预览→最终确认78.971s；iOS系统图片选择器打开/取消72.486s；改密80.092s；找回36.392s；注册返回会话32.008s；**无网络夹具的真实100i图片12.699s**。主代理已查看导出的实际飞船截图，保原RSI失败而走UEX备用，无TLS绕过 |
| ParityRouteStress / parity-ui-route-stress.log | 原搜索/返回/最近记录重启用例连续3次通过20.000/18.677/19.979s；新增7次进入+返回+跨Tab测试连续3次通过59.274/59.629/59.522s，共21次进入未再空白。6/6、237.082s，无失败；没有调整原失败用例或放宽等待来隐藏问题 |
| ParityShipFinal / parity-ui-ship-final.log | 2/2通过：显式全局查询→Polaris详情→横竖屏保留详情→返回→同词重新进入列表21.424s；最终代码真实100i图片再次通过13.196s。无新内部缺陷，旋转未引入entryId或扩大宿主改动 |

截图与辅助树已经实际检查，不只依据应用提示文本。受控业务服务、模型协议与真实来源分别记录：所有business fixture必须DEBUG、offline及有效UUID显式启用；真实100i测试不注入网络夹具、仅隔离账户存储。合成业务回执不能关闭实际供应方待验。

最后组合回归 `ParityCrossModule / parity-ui-cross-module.log`：Guide工具/历史/跨Tab恢复17.166s通过；全局搜索→飞船出现实际空白内容21.614s失败，失败截图/辅助树与诊断已保留。同步入口首帧后原用例连续3次、新增21次入口均通过，按Q03验收标准关闭该失败样例；不能据此宣称已证明Compose内部根因。没有把单个6/6扩称为所有UI完整通过。

## 当前条目对应证据

| 条目 | 已实现/验证与剩余边界 |
|---|---|
| Q01/Q02/Q03 | Shared搜索归一化/规则、真实打包路由与iOS最近记录/重启已通过；材料实际路由为“钛” |
| T01/T02 | 来源化状态/失败重试及官方角色修复Safari往返已通过；生产Feed当前状态单独依赖上游 |
| T03 | iOS真实通知授权/替换/取消/重启已通过；与Android系统闹钟为明确平台差异 |
| P01/P02/P03/P04 | 公民资料、头像、离线完整法律、实际系统分享与版本说明已实现；夹具资料/UI/分享已验。iOS真实分发更新渠道不伪装APK更新 |
| R01/R02/R03/R04 | 长机库详情/图片/精确金额、分页/完整缓存/退出冷启及合成资产二次确认单次POST已通过；真实账号/资产仍待用户与真实服务 |
| I01/I04 | WB占位/局部重试/前后台、头像/物品/验证码受控成功和有界PNG/JPEG/GIF/WebP、错误/超时/取消等Native路径已验；真实头像/验证码供应源单独待验 |
| I02 | 资讯正常正文/图库、坏图重试和前后台实际UIKit通过；真实生产挑战/上游图片仍待验，不由夹具关闭 |
| I03 | 100i图片失败已通过独立UEX备用及旧索引升级恢复，JVM/Native及真实100i UIKit/截图通过；原RSI TLS来源问题仍外部待验；不扩大为所有生产飞船来源均通过 |
| A01/A02 | 24个注册工具逐项盘点并接typed契约；本地工具/历史/横屏、权限/账户边界及实际受控模型协议双确认/真实typed回执已通过。真实模型/私源未验，空SCM蓝图gateway保持受限 |
| C01 | 默认公开装配保持不可用且零私有请求；跨平台生产包/工厂/配置缺失，明确外部待验 |
| C02 | 飞船与规范文档查询、缓存、取消和同身份只读补充已实现；真实同名任务歧义已返修并测试。横屏三结果/详情来源/离页恢复UIKit已通过，真实供应方待验 |
| C03 | 公开账户工作流/主会话代次、proof消费/退出已通过JVM/Native；登录签到退出冷启UIKit通过，注册/找回/改密/输入清理/返回UIKit均已通过；真实账户/邮件/写操作待验 |
| C04/C05/C06 | 市场匿名浏览/精确金额/管理确认、仓库精确Long/取消再确认、交易确认/消息实际回执已在受控UIKit通过；实际供应方/真实订单与对话待验 |
| L01/L02/L03 | 蓝图、任务全部奖励/往返、矿物、维克洛、配装、BUG、本地通知及持久化已执行对应UIKit与自动化回归；不宣称未运行的全设备/系统版本组合 |
| X01/X02 | 仍为已盘点排除项，不为不可达旧码或双方禁用入口新增假功能 |

## 独立验收

- `query_tools` 独立检查图片批次，未发现确认的P1/P2；提出实际UI生命周期、父卡误触、真实来源仍需运行证据。
- 新建、未参与实现的 `independent_review` 先后发现慢缓存覆盖新数据、完整缓存被降级、清除失败跨host丢意图、partial补充字段丢失、诊断缺阶段/HTTP、材料路由错误及失败交错；主代理补真实RED后修复并复验。
- `profile_hangar` 独立审查Guide/图片，发现旧host晚dispose能覆盖新视口；原实现者增加lease保护及第5个交错测试。图片源边界、有界解码和本地工具来源静态符合约定。
- 审查发现的文档过度概括（Desktop分享方式、主动模型请求与隐私开头）已收紧；不把静态复核当UIKit或生产源通过。

- 最后两轮未参与实现的`independent_review`复核任务完整别名/唯一性、Timer异步失败回退与新校准、ships备用源及旧持久索引升级。其发现的同名任务误附加和ships旧header保留问题均先补真实RED再返工；静态复验未发现剩余P1/P2，实际运行仍以本表为准。

## 外部依赖与未验证项

缺跨平台私有服务包/工厂/配置，SCM真实服务与真实账户、资产操作不可由合成夹具代替。资讯生产挑战、WB/RSI真实媒体、真实模型供应商、用户真实账号、iOS真机和Windows运行尚未验。公开typed能力完成不代表默认公开版已启用私有服务，亦不代表本轮完整Android对齐已全部关闭。

## 另行请求：同网iPhone真机

用户追加允许尝试同网iPhone。Apple工具实际发现已配对的iPhone SE，developer mode为enabled，但CoreDevice tunnel为unavailable，xctrace列于Devices Offline。此为调试连接状态，不表示手机没联网。已进一步查询details与当前列表，并告知可用USB建立连接后再试无线。未安装真机包或声称真机通过，未取消配对、重置手机或读取真实账号数据。

## Requirements audit

已按实际实现更新product-behavior、account-diagnostics与打包隐私说明：全局查询/最近记录、公开工具、资料/机库/确认操作、缓存生命周期、诊断安全字段与导出、Guide只读工具/历史、图片重试和iOS本地通知。公开typed SCM页面/工作流及模型草稿确认已作为可注入能力写入契约；真实供应方实现与实际业务验收仍单独待验，不写为默认公开版已启用。沿现ADR0005/0009等平台适配与应用级状态边界，无新的独立架构决策。

## 最终交付复核

- Q03：原始失败样例保留；首帧受控修复后原用例3次、新增21次重复入口全部通过，随后详情横竖屏及同词新入口通过。没有将疑似布局交错写为已证明的框架内部根因。
- `ui-cohort-results.json`保留各cohort真实通过/失败，旧失败不改写；`business-confirmation-trace.json`保留实际单次写入/发送与无上传证据。不同平台相同测试不相加宣称为唯一用例总数。
- 当前安装二进制与本次Xcode产物SHA256一致，打包隐私文档与源码SHA256一致，见`installed-delivery-identity.json`。
- 稳定需求已更新；沿现ADR与shared/平台适配边界，无新独立架构决策。主代理最终执行requirements audit hook及`git diff --check`，未提交、发布、上传或改暂存区；基线803文件保留，本轮无删除。
- 构建镜像本机副本继续挂载供后续使用，外盘原镜像保留。本轮loopback受控服务在验收结束后关闭，不清除模拟器或用户普通账户数据。
- 仍有C01生产私有装配、真实模型/账户/业务写操作、部分生产媒体与iPhone待验，**不认定整轮完整Android对齐全部完成**。

最终未参与实现的`independent_review`已独立核对上述21次入口、原用例3次、详情横竖屏/同词重入、真实图片以及最新JVM/Native原始结果，未发现剩余可独立推进的P1/P2或过度完成声明。外部待验项维持开放。

## 2026-12-02 iPhone SE 无线复验

每日 WB 排版、主导航动效、资讯慢图轮播的新增问题和判据见 gap-matrix.md 的 WB02、N01、I05；逐项真机截图和模拟器独立复核见 iphone-se-review.md。手机已通过局域网回装并启动日常开发包，部署回执见 device-install.md。

本次 iPhone SE 实际运行 19 个不同的 app-hosted XCTest 方法，按方法与来源模式组合计 20 项，最新复验均通过。独立 iPhone SE 模拟器执行 31 个不同的 XCUITest，最新复验均通过。Android OSS 474 项、shared JVM 264 项、Desktop 350 项通过。开发用受控账号、延时源及 SCM 测试供应方的结果单独计量；生产私有供应方、真实账号图像和真实资产业务仍待具备相应条件后验证。稳定需求已同步每日 WB、iPhone 主导航及资讯轮播计时行为。

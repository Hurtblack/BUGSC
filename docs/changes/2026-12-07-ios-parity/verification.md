# 2026-12-07 iOS 移动端同步验证

## 验收范围

| 路径 | 核验内容 |
| --- | --- |
| 一级导航 | 工具、资讯、机库、查询、个人信息的屏幕顺序和选中状态。个人信息切换至一级机库，回购页返回机库。窄屏底栏沿用 Android 腕屏组件，iOS 读取系统“减弱动态效果”设置。 |
| 机库回购 | 模拟登录、首次读取失败、重试显示条目、翻页到空清单、上一页、条目详情、打开及关闭系统 Safari 界面、返回机库。回购请求只读取当前 RSI 会话的官网清单；账户切换后的迟到响应由会话测试覆盖。 |
| HUD 与每日 WB | 任务星系菜单选择 Stanton 后再次打开，检查选中状态。窄屏实际读取 WB 价、原价和节省金额，并断言 WB 价和节省金额并排。共享金额测试覆盖缺价、同价及高于原价一分钱。 |
| 资讯 | 提交搜索后刷新第一页，读取失败时旧标题继续显示。重试成功后旧标题消失，新标题只出现一次。 |
| 工具与查询 | 同一次点击产生独立的服务状态和行政机库校时结果。第一次校时成功，再次校时失败仍能显示已保存的校准。工具页隐藏 BUG 分享，查询“机库库存”返回无匹配，Full 版 SCM 个人仓储可进入登录页。 |

## 单元与回归测试

下列 Gradle 任务在本机通过。测试报告记录 432 项通过，失败、错误与跳过均为零。

- Android OSS 单元测试的 `*RsiBuybackTest` 与 `*MobiGlasBottomBarTest` 共 14 项。
- `:shared:desktopTest` 的 `*NewsFeedSessionTest`、`*Wb*`、`*HangarTimer*` 与 `*LocalQuery*` 共 67 项。
- `:composeApp:desktopTest` 共 351 项，包括账户更换后拒收迟到的回购清单。

## 运行条件

- iOS 26.5 模拟器使用隔离的调试账户和受控网络响应。列表由应用实际解析 HTML 生成。官网操作验证到打开与关闭 Safari，未使用生产账号登录或提交购买。
- WB 金额布局使用已加载的报价快照。窄屏截图标记为本地缓存，Liberator 的 WB 价为 USD 525.00，原价为 USD 600.00，节省 USD 75.00。远端实时报价、RSI 风控、生产 SCM 仓储和真机交互未验收。
- 早期一轮 XCTest 在查询页切换后反复读取辅助功能元素位置时，记录到一次 Compose 辅助功能崩溃。将用例改为等待固定搜索框出现并直接点击后，该操作在两台模拟器复测通过。尚未定位底层崩溃原因。
- 早期测试曾将夹具校准写入测试模拟器的普通偏好存储。最终校时测试使用独立的偏好命名空间。手动复用这些模拟器时，以再次成功联网校时的结果为准。
- Android 机库估值、堆叠和资产仪表盘有单独的平台范围约定。本记录对应本次五项移动端同步。
- Xcode 27.2 链接器提示 ICU 对象文件以 iOS Simulator 17.2 编译，工程模拟器部署目标为 15.0。此轮运行环境为 iOS 26.5，未验证 iOS 15。

## 构建产物与随包数据

Xcode 最终运行结果如下。两次运行合计 10 次 UI 用例执行，均通过。

| Scheme | 模拟器 | XCTest 结果 |
| --- | --- | --- |
| SCMobiGlas | iPhone 17e，iOS 26.5 | [5/5 通过，含 HUD 选中状态](../../../iosApp/build/TestResults/Dec7-Public-Acceptance.xcresult) |
| SCMobiGlasFull | SCMobiGlas SE Parity，375 点宽，iOS 26.5 | [5/5 通过，含 Full 仓储入口和五个一级页签往返](../../../iosApp/build/TestResults/Dec7-Full-Acceptance.xcresult) |

公开版和 Full 版的模拟器应用均通过 `codesign --verify --strict`。逐文件比较 SHA-256，两版应用随包的 5 份蓝图 JSON、6 份飞船配装 JSON 和 1 份每日报价 JSON 均与 Android 的对应资源一致。

- [公开版模拟器应用](../../../iosApp/build/Build/Products/Debug-iphonesimulator/SCMobiGlas.app)
- [Full 版模拟器应用](../../../iosApp/build/Dec7-Full-Simulator/SCMobiGlas.app)
- [五个一级入口](../../../iosApp/build/TestResults/Dec7-Screens/hangar-navigation.png)、[测试账户的回购列表](../../../iosApp/build/TestResults/Dec7-Screens/buyback-fixture.png)、[每日 WB](../../../iosApp/build/TestResults/Dec7-Screens/wb-prices.png)、[HUD 筛选菜单](../../../iosApp/build/TestResults/Dec7-Screens/hud-choice.png)

# Android 机库重设计：验证记录

## 实际执行的命令与结果

- `./gradlew :app:testOssDebugUnitTest :app:assembleOssDebug`
  - 结果：BUILD SUCCESSFUL。
  - 单元测试：493 项，0 failures / 0 errors / 0 skipped（含新增 `InventoryListModelTest`、`InventoryActionLogTest`）。
  - 产物：`app/build/outputs/apk/oss/debug/SCMobiGlas-debug-v1.1.2.apk`（约 29 MB）。
- `./gradlew :app:assembleFullDebug`
  - 结果：BUILD SUCCESSFUL（full 变体私有源集存在，仅验证编译与打包）。
- 说明：仓库存在 oss/full 两个变体，`:app:testDebugUnitTest` 任务名歧义，实际使用 `testOssDebugUnitTest`。
- 过程中一次增量编译缓存异常（同源集声明被报为 internal 不可访问、顶层扩展函数未解析）；执行 `./gradlew :app:clean` 后重跑通过，属于构建缓存问题，不是源码问题。

## 覆盖到的行为

- 筛选（全部/可融解/可赠送/可升级/CCU）、搜索（大小写不敏感、覆盖展示名与源字段）、排序（默认/价值升降/最新/名称）、统计（项数/总值/可融/节约）与“溢价 CCU 不计入节约”均有单元测试。
- 本地操作日志：最新在前、条数上限、邮箱片段不入库、清空、损坏存储读为空，均有单元测试。
- RecyclerView 虚拟化、图片走已有带缓存的 `ImageLoader`、资产与行数据在 `Dispatchers.IO/Default` 准备、逐页 `submitList`：由编译与单测覆盖结构，未做性能实测。

## 未验证

- 未在真机或模拟器上做人工交互验收：进页流畅度、底部弹窗与动作栏、搜索/筛选/排序的实际手感、日志弹窗、官方页面内登录态注入与操作流程，均未实机确认。
- 升级页与回购页地址未在真实登录态下对线上站点验证可用性；页面内失败由官方站点自身呈现。
- 未做 UI 截图对比，未执行完整 pre-merge 复审。
- iOS/桌面 Compose 机库本轮未改动，也未运行其测试。

## 机库筛选与转译增量验证

- 执行 `./gradlew :app:testOssDebugUnitTest :app:testFullDebugUnitTest :app:assembleOssDebug :app:assembleFullDebug`，构建通过。OSS 500 项、full 509 项单测全部通过。
- 新增回归覆盖无图片的舰船子项、同名礼包与多船礼包、中英文搜索、近似船型的原文回退、缺少船价的 CCU、分组组合条件、已存链的具体物品 ID、明确零价与历史缓存中的未知价格，以及堆叠后的条数和具体 ID。
- 使用独立 Android 36 模拟器和离线样例缓存。三件物品中的两份相同 Starter Pack 显示为「黑弯刀 ×2」，同时按舰船和终身保险筛选后显示「2 / 共 3 项」，点开堆叠并选第二份可见对应 ID。清除条件、切回原文和取消堆叠均通过界面验证。安装最终 APK 并重新打开后，仍按原文显示两条独立物品。
- 需求审计已将筛选组合、原文回退、当前船展示和堆叠身份约束写入 Android RSI 机库需求。测试采用合成库存，未访问真实账号。

## 列表行双价值（当前/可融）与加高行高

- 用户要求：列表每一项新增“可融价值”显示（玩家关注），同时把行高加高（原行偏扁），只改 item 项的布局与显示。
- 改动：`item_inventory_row.xml` 缩略图 64dp → 72dp、行内边距 8dp → 10dp、行间距 8dp；新增固定标签“可融价值” + `tv_row_reclaim`（15sp 粗体 accent）；徽标 `tv_row_badges` 与日期 `tv_row_date` 移到独立一行；原 `tv_row_price`（当前价值）从行内移除。
- 追加要求（同一轮）：可融价值与当前价值都要显示，当前价值比可融价值更强调；物品属性徽标回到行右侧原位置。
- 最终行布局（`item_inventory_row.xml`）：缩略图 72dp、行内边距 10dp、行间距 8dp；价值行 = 固定标签“当前价值” + `tv_row_value`（16sp 粗体 accent，占主视觉）+ 右侧 `tv_row_badges`；次行 = 固定标签“可融价值” + `tv_row_reclaim`（12sp 常规、mid 色）+ 右侧 `tv_row_date`。原 `tv_row_price` 已移除。
- `InventoryAdapter`：缩略图请求尺寸 `72 * density`；当前价值取 `row.currentValueCents`，可融价值取 `row.item.priceCents`（`priceAvailable` 为假时显示 `--`），两者与详情弹窗“当前($)/可融($)”同源同口径，缺失显示 `--` 不伪造 0。
- 中途修正：徽标与日期同时放在价值行右侧时，主数字被挤到省略（预览中出现 `$5…`）；因此把日期移到可融价值行右侧，徽标保留在当前价值行右侧。
- 验证：`./gradlew :app:testOssDebugUnitTest :app:assembleOssDebug :app:assembleFullDebug` BUILD SUCCESSFUL，OSS 502 项单测 0 失败。
- 预览：`design-preview/hangar-redesign-preview.html` 与 `.png` 已同步最终行样式（列表示意改为 4 行以避免裁切）。
- 未验证：未在真机或模拟器上确认实际行高、强调层级与窄屏是否仍会省略；数值与字号来自布局常量，未做多字号/多屏幕实测。

## 升级后礼包估值修复

- 回归覆盖已缓存的公民新手礼包（可融 $250、英仙座目录价 $800、节约 $550），以及多艘同型船、部分船价缺失和汇总下界。已有未应用 CCU 差价与溢价测试通过。
- OSS 502 项、full 511 项单元测试通过，两种 debug APK 均构建通过。full 调试版已在连接的小米手机上覆盖安装并启动。设备限制 ADB 模拟点击，未在该手机上打开真实物品详情核验数值。

## 机库账户金额与个人页预览

- 顶部改为当前机库价值、机库价值、信用点。两项机库金额独立加总全部物品有据可查的金额，缺价项数单列。信用点单独读取当前 RSI 账户商店余额，无法获取时显示 `--`。
- 已验证已知零、缺价、部分缺价、不可回收物品、缓存船包、升级差价及信用点响应解析。OSS 504 项、full 513 项 Android 单测全部通过，两种 debug APK 均构建成功。
- full 调试版已覆盖安装到连接的小米手机，主 Activity 冷启动成功。本轮未在手机上逐项对账真实账户余额。
- 个人信息页交付示例数据设计图 `design-preview/profile-connected-preview.png`，待用户选择是否实施。

## Android 个人信息页

- 已按确认的预览实现独立 RSI、SCM 账号区。RSI 账单消费额与机库原值同排，支持复制邀请码和查看公民资料。SCM 保留改密、退出、交易指标、可折叠详情、签到和服务。
- Android OSS 506 项、full 515 项单测通过，两个 debug APK 均已构建。账单解析覆盖真实零值、千位分隔、嵌套文本、缺失与错误币种。已更新稳定行为要求。
- API 36 模拟器使用隔离用户和离线示例数据，检查了 RSI 已登录与 SCM 未登录同时展示、缓存机库价值、不可用消费额、资料弹窗、复制入口和协议折叠。未执行真实账号的退出、签到或交易。
- full debug 已覆盖安装至连接的小米手机并启动。未核对真实账单金额。

- SCM 交易指标标题曾在纵向容器中继承 0dp 宽度。已调整为整行宽度并增加布局回归检查。full debug 覆盖安装前后均做了真机截图核对，已登录状态下标题和全部四项数值正常显示。

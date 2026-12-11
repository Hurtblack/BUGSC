# 验证记录

## 已验证

- `./gradlew :app:testOssDebugUnitTest :app:testFullDebugUnitTest`：通过（最终代码）。
- `./gradlew :app:assembleOssDebug`：通过（最终代码）。
- 单元测试覆盖：5 栏在 320 / 360 / 430dp 下的槽宽、选中与邻位姿态、让位延迟随距离递增，以及各屏宽下模块净间隔不小于 11dp。
- 组件真实渲染：用临时 `ImageComposeScene` 探针在 360dp 宽、3 倍密度下渲染首项 / 中间项 / 末项三种选中态，据此发现并修复三处问题：
  - 图标光晕撑大容器，把图标挤到左上角 → 改为 `drawBehind` 以图标为中心向外绘制，不参与布局。
  - 选中框漏掉上抬 → 补回 14dp 上抬。
  - 选中框上抬方向写反（向下）→ 修正为向上。
- 探针验证完成后已删除，渲染结果保留在 `design-preview/boards/navbar-compose-*.png`。
- 去掉选中框底部凹口后重跑同一探针重新渲染（首项 / 中间项 / 末项）：选中框为完整圆角矩形、底边平直，橙线居中且距底边 4dp；变宽与上抬保持不变。`navbar-compose-*.png` 已更新为去凹口版本。
- 探针里的图标是自建的占位几何图形，不等于 Android 端的 material 图标。
- `design-preview/boards/navbar.html` 的方案 A2 已同步改为无凹口圆角框并重新渲染 `navbar.png`；看板里的「现状」对照仍保留旧凹口，用于对比。

## 第二轮（去凹口、去掉旧底色、动效与面积）

- 去掉选中框底部凹口后重跑探针：选中框为完整圆角矩形、底边平直，橙线居中且距底边 4dp。
- 去掉底栏下方旧底色、缩小栏高、动效改刚度差之后：`:app:testOssDebugUnitTest`、`:app:testFullDebugUnitTest`、`:app:assembleOssDebug`、`:composeApp:compileTestKotlinDesktop` 全部通过。
- 单元测试中「让位延迟随距离递增」的断言改为「弹簧刚度随距离变软」（420 / 320 / 240）。
- 重跑探针渲染新尺寸：栏体明显变矮，选中抬起、间隔、光晕保持；`navbar-compose-*.png` 已更新。
- `design-preview/boards/navbar.html` 的方案 A2 数值、参数表与 `navbar.png` 已同步到新实现。

## 未验证

- 未在 Android 真机或模拟器上运行，未验证动效观感、投影与光晕的实际渲染效果。
- 未验证「机库」标签在未登录状态下进入 RSI 登录页、登录后返回该标签的返回栈行为。
- 面板延伸进系统导航栏的效果未验证：桌面渲染的系统导航栏 inset 为 0，探针覆盖不到，需要真机或模拟器确认底部不再露出页面底色。
- 动效流畅度改后未在设备上验证；二级页底栏的淡入淡出同样未在设备上验证。
- 未验证 iOS 端。

## 范围说明

- 本次只改 Android。已确认 `MobiGlasBottomBar` 保持共用（`sharedUi` commonMain），iOS 端会同步获得新视觉；iOS 侧不做分区调整，验证留到后续。
- 桌面目标已随 `:composeApp:desktopTest` 编译通过，说明共用源码在非 Android 目标下也能编译；这不等于 iOS 实机验证。

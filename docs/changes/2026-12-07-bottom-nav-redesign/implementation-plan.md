# 实施计划

## 顺序

1. `sharedUi/.../MobiGlasBottomBar.kt`：面板化（投影渐变 + 亮线 + 不透明面板）、倾角与抬升参数、框宽内缩规则、邻位让位与按距离阶梯延迟。
2. `app/.../MainActivity.kt`：`topLevel` 与 `items` 在下标 2 插入「机库」，未读角标下标由写死的 3 改为按标签查找。
3. `app/src/main/res/navigation/nav_graph.xml`：更新顶层目的地注释。
4. `app/src/test/.../MobiGlasBottomBarTest.kt`：按 5 栏与 12dp 内边距更新宽度断言，新增姿态与间隔断言。
5. `docs/requirements/product-behavior.md`：同步稳定行为。

## 关键取舍

- 用 `Animatable` + `LaunchedEffect` + `delay` 实现邻位阶梯延迟；`animateFloatAsState` 的 `spring` 不接受延迟。
- 姿态目标收敛到纯函数 `mobiGlasTabPose(distance)`，便于单元测试，不在 Composable 里散落魔法数字。
- 选中态与邻位挤压共用同一个延迟值：模块被选中时延迟为 0，变回未选中时按新距离延迟。
- 框宽内缩作用在点击区内部，点击区仍占满槽宽，不缩小可点击范围。

## 风险

- `InventoryFragment` 未登录时会 `popUpTo(inclusive)` 弹出自身再进登录页，与 `navigateTab` 的 `saveState/restoreState` 组合后的返回栈行为未静态验证。
- iOS 端四个分区共用新视觉，槽宽与间隔按 4 栏换算，未在 iOS 上实测。

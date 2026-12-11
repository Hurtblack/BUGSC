# Android 机库重设计：实现方案

## 顺序

1. 纯逻辑先行并可测：`InventoryListModel`（筛选/排序/统计）、`InventoryRowFactory`（展示与 CCU 汇总）、`InventoryActionLog`（本地日志编解码）。
2. 列表层：`InventoryAdapter`（RecyclerView + ListAdapter + DiffUtil）、行布局 `item_inventory_row.xml`，缩略图改用已有带内存/磁盘缓存的 `ImageLoader`。
3. 页面层：重写 `fragment_inventory.xml` 与 `InventoryFragment`，去掉分页与调试面板，进页先渲染缓存，资产准备放 `Dispatchers.Default`，逐页 `submitList`。
4. 详情层：`InventoryDetailSheet`（BottomSheetDialog），统计 + 事实 + 子物品 + 底部动作栏。
5. 官方页面：新增 `RsiOfficialPageFragment` + 布局 + 导航条目，复用 `RsiCookieStore.injectIntoWebView` 与 `RsiWebViewSetup`。
6. 文档与验证：更新 `docs/requirements/product-behavior.md`，补测试并跑构建。

## 行为变更说明

- 机库页不再加载与展示 RSI 公民资料（头像/昵称），该内容由个人信息页承担；这样进页不再额外发起资料请求。若需要保留机库页的账号标识，应作为后续小改动补回。
- 机库页不再做本地分页（每页 10 项 + 上一页/下一页），改为整表虚拟化列表。

## 列表行增量（可融价值 + 行高）

- 仅调整 `item_inventory_row.xml` 与 `InventoryAdapter` 的绑定；行内同时显示带固定标签的当前价值（主）与可融价值（次），徽标回到当前价值行右侧，日期放在可融价值行右侧，缩略图与内边距同步加大。
- 行内两个价值与详情弹窗“当前($)/可融($)”使用同一取值与同一缺失语义（`--`），避免两处口径不一致。
- 主数字需要足够宽度：徽标与日期不放同一行，避免强调数值被省略。

## 风险

- RecyclerView 依赖目前来自 material / viewpager2 的传递依赖；若编译不可用再显式声明。
- 官方页面地址可能随官网改版变化；页面内失败由官方站点自身呈现，应用不代为判定结果。
- 逐页 `submitList` 会触发后台 diff，列表很大时以 pledge id 作为稳定 key 避免整表重绘。

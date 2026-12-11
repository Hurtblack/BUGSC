# Android 文字按钮布局约束

## 问题

不要给文字按钮设置窄固定宽度，同时继续依赖系统或 Material 主题的默认 `minWidth`、背景 inset 和 padding。厂商主题、系统字体缩放和显示缩放会进一步缩小内容区域，造成中文字符缺失或裁切；控件在设计稿中的几何位置足够，并不代表文字实际可用宽度足够。

## 项目约束

- 紧凑文字按钮优先使用 `wrap_content + 明确 minWidth`，或在宽容器中使用 `0dp + weight`。
- 显式设置 `minWidth`、水平 padding、`maxLines=1`、居中和 `textAllCaps=false`，不要继承不透明的厂商默认值。
- 文案可能变化或需要支持字体缩放时，设置保守的 autosize 范围；不能靠 `ellipsize` 隐藏操作名称。
- 同行按钮较多时先调整结构，例如把次要操作移到下一行，不要不断压缩每个按钮。
- 新建普通紧凑按钮复用 `CompactActionButton`、`WeightedActionButton` 或 `FullActionButton`；仓储别名样式只承载模块命名，不复制约束。
- `WarehouseLayoutPolicyTest` 防止仓储文字按钮重新引入 1–119dp 的固定宽度，并检查已审计搜索按钮使用共享样式。

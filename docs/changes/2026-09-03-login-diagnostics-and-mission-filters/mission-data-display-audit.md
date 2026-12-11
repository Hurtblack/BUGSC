# 任务数据与界面展示对照

数据源：`app/src/main/assets/blueprint/scmdb_missions.json`，当前共 1533 条。

## 修改前已经展示

- 标题、中英文标题回退、任务类型、派系、星系。
- 报酬、接单成本、蓝图掉率、限时、个人/放弃冷却。
- 战斗、非法、可共享、一次性、蓝图数量徽章。
- 最低/最高声望、声望奖励、任务简介。
- 任务地点、目的地、蓝图奖励池和可获得蓝图。

## 本次增加展示

| 数据 | 当前覆盖 | 展示方式 |
|---|---:|---|
| `category` | 1533 | 任务详情“数据分类” |
| `availableInPrison` | 1533 | 任务详情“监狱可用” |
| `canReacceptAfterAbandoning` | 1533 | 任务详情“放弃后重接” |
| `canReacceptAfterFailing` | 1533 | 任务详情“失败后重接” |
| `prerequisites.crimeStat` | 766 | 犯罪等级范围 |
| 前置条件中的地点范围 | 1530 | 去重后最多展开 12 个可读地点 |
| `completedContractTags.tags` | 784 | 显示需要满足的前置条件数量，并说明缺少可读任务名 |
| `completedContractTags.excludedTags` | 58 | 显示不得具备的完成条件数量，并说明缺少可读任务名 |

## 当前仍不直接展示

| 数据 | 原因/建议 |
|---|---|
| completed/excluded Contract Tag UUID | 内部标识对用户无意义；需要上游提供 Tag→任务名映射后再显示具体名称。 |
| `factionGuid`（1500 条） | 已有可读派系名，GUID 无需面向普通用户。 |
| `guid`、`debugName` | 主要用于诊断；如后续需要报告任务数据问题，可放进复制诊断信息而不是常驻详情。 |
| `hideInMobiGlas` | 当前没有 `true` 记录；未来出现时应先确认是否代表不应展示。 |
| `includeWhenSharing` | 属于游戏内部共享判定细节，语义尚未验证，暂不翻译为稳定行为。 |

## 认证/执照标题数据观察

当前数据中可观察到 7 个认证或执照标题，但产品不再为其提供独立分类；用户仍可按标题正常搜索：

1. 见习赏金猎人执照（Tracker Training Permit Certification）
2. 入门级赏金猎人执照（Tracker Beginner's Permit Certification）
3. 正式赏金猎人执照（Tracker License Certification）
4. 职业赏金猎人执照（Journeyman Tracker License Certification）
5. 精英赏金猎人执照（Advanced Tracker License Certification）
6. 大师级赏金猎人执照（Master Tracker License Certification）
7. 罪犯追捕执照（Suspect Apprehension Certification）

`onceOnly=true` 有 27 条，与上述标题不是同一概念。

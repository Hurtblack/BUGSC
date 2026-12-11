# SCMobiGlas

<!-- impeccable:product-schema 1 -->

## Platform

adaptive

## Users

SCMobiGlas 面向中文《星际公民》玩家，游戏中和离开游戏后的使用场景同等重要。

- 游戏中，玩家用手机查材料、蓝图或任务，查看服务状态，或确认机库灯状态并计时。查到当前需要的信息后就能继续游戏。
- 离开游戏后，玩家用手机研究飞船配装、查看市场和管理机库。在列表和详情之间往返时，需要能继续刚才的查询和比较。

## Product Purpose

把游戏资料、常用工具、资讯和玩家自己的账户数据放在同一个中文客户端。玩家可以从一个具体问题出发，例如「这份蓝图需要什么材料」或「我的机库里有哪些船」，找到答案并判断它的来源。

## Operating Context

四个主入口为工具、资讯、查询和个人信息。工具聚合计时、每日 WB 和 MobiGuide 等功能。查询承接资料检索，个人信息承接身份和账户。Android 是面向发布的客户端，iOS 由 SwiftUI 宿主承载 Compose Multiplatform 界面。各端功能以实际交付为准。

## Capabilities and Constraints

- 飞船、蓝图、矿物和维克洛兑换等资料有随包数据。在线市场、账户和其他服务依赖相应的数据提供方和发行版本。
- 涉及个人数据时区分 RSI 账户、SCM 账户与未登录状态。受限服务不可用时，要让玩家知道哪些操作还能完成。
- MobiGuide 的回答应能区分模型生成的文字和实际查询结果。提交订单等真实交易需要玩家明确确认。

## Product Principles

- 快速查询应让玩家尽早看到答案。需要反复比较的流程应保留足够的名称、单位、来源和导航上下文。
- 玩家应能判断数据来自本地资料、在线服务还是缓存，以及什么时候值得重新获取。
- 两个移动端使用可辨认的主入口。iPhone 的紧凑导航沿用 Android 的腕表式标签，并支持辅助功能标签与减弱动态效果。

## Evidence on Hand

产品背景见 [project-background.md](docs/context/project-background.md)。稳定的导航和跨端交互以 [product-behavior.md](docs/requirements/product-behavior.md) 为准。发行、隐私和交易确认边界以 [distribution-and-safety.md](docs/requirements/distribution-and-safety.md) 为准。

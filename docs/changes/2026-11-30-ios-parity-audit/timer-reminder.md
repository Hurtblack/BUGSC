# iOS 机库本地通知提醒（T03）

## 行为与边界

- 按现有`HangarTimerEngine.nextOpenAtSeconds`和用户点击时的已确认`session.anchor`计算目标。提前5/30分钟和自定义非负Int分钟沿用Android选择；提前0表示预计开放时提醒，目标已过期则拒绝，不静默移到下一周期。
- 页面进入、回到前台、查询状态只读取系统权限和pending，不触发授权。只有显式点击设置才在尚未选择权限时请求alert/sound授权；拒绝、过期、系统失败或没有对应pending都不报设置成功。
- 使用UserNotifications本地通知，不等价于Android系统时钟闹钟；前台倒计时仍可用。实际显示和声音取决于系统权限、专注模式和设置，pending并不证明通知已经展示。
- 一条固定请求ID支持替换与取消；add同ID直接替换，不先删掉旧提醒。取消只处理本功能ID，不调用removeAll、不删除其他通知或已展示通知。
- 已设通知捕获当时校准与预计开放时间；重新同步、导入或校准不会静默修改系统提醒。用户重新点击设置才替换。
- 系统状态读取失败时保留最近确认的提醒信息，并显示失败和查询/重试入口，不把保存的偏好当作系统pending。
- Desktop适配明确不可用，不模拟已设置。

## 接口与平台实现

`TimerReminderService`分离permission/requestPermission/pending/replace/cancel，`TimerReminderOwner`可注入服务和时钟。页面只消费状态，测试用夹具不需要原生通知权限。

iOS用完整UTC年月日时分秒的`UNCalendarNotificationTrigger`，保存非敏感校准时间、开放时间、提前分钟和提醒时间元数据。读取pending要求固定ID、版本、非重复calendar trigger与实际nextTriggerDate一致；坏记录为失败，不伪装无提醒。

普通ID为`com.euedrc.scmobiglas.hangar-reminder`。现有`credentialNamespaceForAcceptance`合法UUID会派生独立`.acceptance-<uuid>`后缀；非法非null配置关闭服务，绝不退回普通用户ID。不同验收UUID不会清除彼此或用户通知。

原生变更使用跨页面互斥lane；已调用add的原生完成不能随导航取消而提前释放lane，避免旧add越过新的替换/取消。尚在授权/读取的取消会阻止后续add。若用户离页发生在add已开始后，已获明确授权的OS操作可完成，下次进入重新查询实际状态，不在取消路径假报成功或删除别的请求。

## TDD与实际验证

主代理先运行`parity-review-reminder-compile-red-20261130.log`，9s因缺TimerReminderService/Owner/Status等新API编译失败，之后实现。

`TimerReminderTest`覆盖10个场景：规则/提前/时钟倒退边界、读状态零授权/零变更、显式设置与pending确认、拒绝与授权期间过期、失败保旧/无pending不报成功、取消失败重试、授权期间取消、不随新校准静默改变、不可用平台与UUID隔离、静默授权不冒充有声授权。

初次Native整合编译`parity-guide-lease-red-native-20261130.log`发现K/N对UNMutableNotificationContent继承属性仅暴露只读getter；四处改为显式setTitle/setBody/setSound/setUserInfo后交主代理复编。

GREEN、Native编译及真实Simulator授权/拒绝/替换/取消/pending由主代理统一执行，尚未在本文件宣称通过；未运行真机或验证实际声音展示。

## 来源核对

- 本机Xcode固定SDK的`UserNotifications.framework/Headers/UNUserNotificationCenter.h`说明相同identifier的add替换旧请求，以及pending查询和按ID移除接口。
- [Apple：请求通知权限](https://developer.apple.com/documentation/usernotifications/asking-permission-to-use-notifications)要求安排通知前核对当前授权；[授权状态](https://developer.apple.com/documentation/usernotifications/unauthorizationstatus)区分拒绝、授权与静默/临时状态。
- [Apple：Calendar trigger](https://developer.apple.com/documentation/usernotifications/uncalendarnotificationtrigger)与[nextTriggerDate](https://developer.apple.com/documentation/usernotifications/uncalendarnotificationtrigger/nexttriggerdate%28%29)用于绝对时刻和实际待触发日期核对。

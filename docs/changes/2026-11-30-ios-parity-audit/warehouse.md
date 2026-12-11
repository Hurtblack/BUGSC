# C05 SCM 仓库公开契约与界面

## 对齐来源与边界

核对当前可达Android WarehouseFragment、创建/入库/物品详情/出库/上架表单，以及公开WarehouseDataSource DTO和纯校验规则。新ClientWarehouse类型仅描述公开应用能力，不包含HTTP、端点发现、密码、私有加密或供应方协议。默认没有provider或没有有效SCM账户时显示明确状态，读取/写入均零调用。

`ClientWarehouseService`的每个方法显式接收ScmClientSession。空间、地点、20条库存分页、物品搜索、创建空间、入库、出库和上架均有typed接口。创建空间沿原公开契约不增加idempotency参数；其他三类写操作保留原opaque idempotencyKey入口。媒体bytes与公开星图网页为可选provider能力，默认不伪造图片或链接，不增加任何原生HTTP实现。

## 实现行为

- 所有节点ID、空间ID、物品ID、库存量、预留量、分页total均使用Long；页数以整数除法计算，无Double/Float。可用量避免减法溢出，预留超过总量时可用量为0。
- 上架单价为精确十进制原文，支持现Android BigDecimal接受的普通小数与有界科学计数形式，不经过二进制浮点；有效期保留7天/14天/永久及立即上架开关。
- 品质为可选0–1000整数，属性最多500字；出库六种原因保持，OTHER必须备注。入库必须选已有空间和实际物品搜索结果，创建必须选仓储可用地点，出库/上架只能基于当前完整库存行，不能伪造节点或超过可用量。
- 筛选、分页、详情、数量/预留/可用/地点/品质和原英文名均可达；库存读取失败保留原完整页和其已提交筛选，不把编辑中的词替换为重试目标。详情和表单可滚动，键盘有明确收起入口。
- 每项写操作先生成确认预览，再由用户明确确认。预览绑定当前revision和来源对象；确认立即消费ticket，重复点击/旧ticket不再发请求。幂等key在本次预览生成，不因同一ticket被点两次而重发。
- 读与写区分：供应方异常原文不进入UI；Confirmed才显示确认结果，Rejected按安全原因分类，异常/Unknown/离页取消中的实际写入都保留未知结果锁，不自动重复写。
- 未知结果锁按账号保存在进程级gate，跨页面、宿主重建和同账号重新附着保留；旧请求仍未结束时不允许新写。必须在原操作结束后的新库存读取完成后，由用户再明确声明已经核对才解锁；单纯刷新不代表已确认原写结果。
- 不持久化或自动重放写草稿/请求。进程重启不是本批声称的持久未知操作日志能力；新进程仍须读取来源并重新预览，真实跨重启业务操作另需供应方/账号验收。
- 页面lease离开、账号/服务替换会使旧代失效并取消工作；旧成功、失败或finally不能恢复旧账号数据。退出时不把供应方session写入普通设置或日志。
- 仓库owner注册到主账户业务失效桥。主AccountSessionOwner注销或换号时同步退休owner，确认ticket和后续读取在Compose重组之前就失效；每次enabled/current也核对主会话authority。旧owner注销注册且保留同账号未知/在途writeGate；同账号重新登录即使session值相同，工厂也不会重用retired对象。

## 验证状态

`parity-business-core-green-20261130.log`虽然文件名含green，该次实际exit1并在shared compileTest缺少ClientWarehouse类型，为本批预期编译RED；不能将文件名当作通过。新增shared规则5项与owner5项，覆盖Long边界、精确价格、确认一次性、未知结果锁、读失败保旧和跨owner旧写隔离。

独立复核发现主账户失效与页面重组间的旧owner窗口后，新增真实AccountSessionOwner→Warehouse集成3项。`parity-business-invalidation-red-20261130.log`中3项均实际runtime失败，随后接入主authority/同步invalidator并修正同值session的retired工厂重用。GREEN与独立复验由主代理统一执行。

主代理统一运行GREEN、Native、UIKit，并由未实现本批的子agent复验。本实现者未自行构建或运行模拟器。真实SCM provider、账户及生产写操作尚未验，合成provider不代表私有服务已经接入。

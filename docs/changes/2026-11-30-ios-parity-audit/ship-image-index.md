# 飞船图片来源索引升级

飞船导入规则已将独立UEX图片保留为备用来源，但既有持久化ships header仍可能缓存两个RSI gallery地址。只修改导入器不能修复已安装客户端的旧索引：公开源文件hash未变时，磁盘索引不会重新导入。

`PackagedDiskCatalog`在严格验证manifest版本、来源个数和hash之后，仅对内部ships签名增加`image-source-v1`。首次读取旧ships header时重建该目录，之后可以冷启动直接复用新索引；missions保留独立的`mission-identity-v1`，其他目录、来源参数、槽位、用户配装和普通设置不清理。

主代理实际RED：`/Volumes/SCMobiGlasBuild/evidence/parity-ship-index-red-20261130.log`，1项实际执行失败后，才增加生产salt。`PackagedShipImageIndexMigrationTest`使用真实打包飞船及槽位，先保存含旧RSI备用地址的完整index和原manifest ships签名，再验证更新为UEX direct、主图与槽位保持、missions摘要/详情sentinel独立保留，以及新索引冷owner无来源重读。测试不删除旧cache制造成功，不操作用户普通数据库。

最终GREEN、Native和Simulator真实图片结果由主代理统一记录；此处索引回归不替代真实图片加载验收。

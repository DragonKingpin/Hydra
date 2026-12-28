# Odin Exec GUID 迁移

停留在旧版本的环境无需提前收紧约束。按库执行，先在副本验证：

1. 备份并核对当前库。确认表中暂无 guid、uk_guid，执行 odin_task_instance_exec_guid_expand.sql。原自增主键、两个 Attempt 业务唯一索引以及 PID 绑定逻辑保持不变。
2. 升级所有写入者，包括 Shadow 的人工重跑入口。新增流水使用 GenericInstanceExec.create 和现有 GuidAllocator。查询、恢复、进程绑定、状态更新不得重新分配执行身份。
3. 用 Java 11 源文件模式运行 `java -cp <classpath> InstanceExecGuidBackfill.java`。classpath 包含已构建的 pinecone、ulfhedinn 和 MySQL Connector/J。由现有部署渠道从标准输入依次提供 JDBC URL、用户名、密码，每项一行，不放入命令行或脚本。工具分批只更新空 GUID，显式保留 update_time，支持中断后重跑。
4. 确认旧写入者退出后重跑，直到输出 0。先执行 odin_task_instance_exec_guid_finalize.sql 中的检查查询，确认 total_count = distinct_count 且 invalid_count = 0，再执行其中的 ALTER。
5. 检查实例详情中各条流水的 guid，确认与表中 guid 一致。重试、重跑产生新的执行流水；已存在的流水恢复时保留原 GUID。

如果需要回退到无法写入 guid 的版本，先恢复可空，保留唯一索引和所有既有 GUID。再次升级后重新补齐。回退示例：

```sql
ALTER TABLE odin_task_instance_exec
  MODIFY COLUMN guid VARCHAR(82) DEFAULT NULL COMMENT '实例执行流水GUID';
```

ALTER TABLE odin_task_instance_exec
  ADD COLUMN guid VARCHAR(82) DEFAULT NULL COMMENT '实例执行流水GUID' AFTER id,
  ADD UNIQUE KEY uk_guid (guid) USING BTREE;

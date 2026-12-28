-- Run only after every writer has been upgraded and the backfill reports zero missing identities.
SELECT COUNT(*) AS total_count, COUNT(DISTINCT guid) AS distinct_count,
       COUNT(CASE WHEN guid IS NULL OR TRIM(guid) = '' THEN 1 END) AS invalid_count
FROM odin_task_instance_exec;

ALTER TABLE odin_task_instance_exec
  MODIFY COLUMN guid VARCHAR(82) NOT NULL COMMENT '实例执行流水GUID';

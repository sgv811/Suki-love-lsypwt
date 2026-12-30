-- MySQL 5.7 / 8 增量升级：Suki 数据库 v10 → v11。
-- 暂停业务写入后，在现有 Suki 数据库中执行。已完成的回填会跳过。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS suki_log_check_in_stats (
  couple_id BIGINT NOT NULL COMMENT '情侣空间ID',
  member1_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '邀请方现有打卡视频条数',
  member2_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '接受方现有打卡视频条数',
  shared_days BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '双方均有打卡记录的归档日期数',
  PRIMARY KEY (couple_id),
  CONSTRAINT fk_suki_check_in_stats_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SukiLog 情侣空间累计打卡统计';

START TRANSACTION;
-- 仅在 v11 首次升级时聚合旧每日记录和时间线记录。
INSERT INTO suki_log_check_in_stats (couple_id, member1_count, member2_count, shared_days)
SELECT daily.couple_id, SUM(daily.member1_count), SUM(daily.member2_count),
       COUNT(CASE WHEN daily.member1_count > 0 AND daily.member2_count > 0 THEN 1 END)
FROM (
  SELECT entries.couple_id, entries.log_date,
         COUNT(CASE WHEN m.member_slot = 1 THEN 1 END) AS member1_count,
         COUNT(CASE WHEN m.member_slot = 2 THEN 1 END) AS member2_count
  FROM (
    SELECT couple_id, user_id, log_date FROM suki_log_timeline_entry
    UNION ALL
    SELECT couple_id, user_id, log_date FROM suki_log_entry
  ) entries
  JOIN suki_couple_member m ON m.couple_id = entries.couple_id AND m.user_id = entries.user_id
  WHERE NOT EXISTS (SELECT 1 FROM suki_schema_version WHERE version = 11)
  GROUP BY entries.couple_id, entries.log_date
) daily
GROUP BY daily.couple_id;
INSERT INTO suki_schema_version (version) VALUES (11)
  ON DUPLICATE KEY UPDATE version = suki_schema_version.version;
COMMIT;

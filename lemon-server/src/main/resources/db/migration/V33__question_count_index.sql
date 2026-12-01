-- 工作台、题目搜索的题目计数（deleted = 0 AND status = ? [AND module_id = ?]）原来要扫整张题目表（6 万行、带题干和解析），
-- 线上偶尔要几秒；加一个只含这三列的小索引，计数直接在索引里完成
CREATE INDEX `idx_deleted_status_module` ON `question` (`deleted`, `status`, `module_id`);

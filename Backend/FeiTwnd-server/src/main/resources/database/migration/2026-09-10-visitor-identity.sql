-- ============================================================
-- 访客身份识别改造：指纹唯一 -> 服务端签发的身份key（第一方Cookie）
-- 适用：本次更新之前已经建库的存量环境
-- 新建库直接使用 feitwnd.sql，不需要执行本文件
-- 执行前请先备份 visitors 表
-- ============================================================

-- 1. 新增身份key列（可空：存量行为空，访客下次访问时由后端自动认领）
ALTER TABLE visitors
    ADD COLUMN visitor_key varchar(64) NULL COMMENT '访客身份key,服务端签发的匿名身份标识(第一方Cookie)' AFTER fingerprint;

-- 2. 身份key唯一；MySQL 唯一索引允许多个 NULL，存量行不受影响
ALTER TABLE visitors
    ADD UNIQUE INDEX uk_visitor_key(visitor_key);

-- 3. 指纹不再唯一：同一设备特征允许多个访客（换浏览器/清Cookie都会形成新身份），改为普通索引
--    说明：若你的库里没有 uk_visitor_fingerprint 这个索引名，请先 show index from visitors 确认后调整
ALTER TABLE visitors
    DROP INDEX uk_visitor_fingerprint,
    ADD INDEX idx_fingerprint(fingerprint);

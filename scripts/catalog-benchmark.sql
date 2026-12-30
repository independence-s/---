-- 仅用于新建的 menucheck 测试库，先由 Spring Boot 初始化演示数据。
-- 需存在商家 1，且该商家还没有订单。不要在业务库执行。
USE menucheck;
SET SESSION cte_max_recursion_depth=30000;
INSERT INTO accounts(username, password_hash, role)
WITH RECURSIVE nums AS (SELECT 1 n UNION ALL SELECT n+1 FROM nums WHERE n<500)
SELECT CONCAT('benchmark-',n),'unused','DINER' FROM nums;
INSERT INTO meal_orders(diner_id, stall_id, request_id, status, total, delivered_at)
WITH RECURSIVE nums AS (SELECT 1 n UNION ALL SELECT n+1 FROM nums WHERE n<21000)
SELECT a.id, 1,UUID(),
CASE WHEN n<=20000 THEN 'COMPLETED' WHEN n<=20500 THEN 'PENDING' ELSE 'PREPARING' END, 12.50, IF(n<=20000,NOW(),NULL)
FROM nums JOIN accounts a ON a.username = CONCAT('benchmark-', 1 + MOD(n,500));
ANALYZE TABLE meal_orders, dishes;

-- 对比同一食堂的旧相关子查询和新批量统计，记录实际读取行数和循环次数。
EXPLAIN ANALYZE
SELECT s.id, (SELECT COUNT(DISTINCT o.diner_id) FROM meal_orders o
    WHERE o.stall_id = s.id AND o.status IN ('PENDING','PREPARING')) AS waiting_diners
FROM stalls s WHERE s.canteen_id=1 ORDER BY s.floor_number, s.id;

EXPLAIN ANALYZE
SELECT stall_id, COUNT(DISTINCT diner_id) AS diners
FROM meal_orders
WHERE stall_id IN (1,2,3,4) AND status IN ('PENDING','PREPARING')
GROUP BY stall_id;

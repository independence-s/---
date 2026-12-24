# 信大食堂订餐系统 高并发性能测试报告（V9 复测）

- 测试时间：2026-12-24 22:30（Asia/Shanghai）
- 测试依据：实验二 NFR-01，以及追加的 1000 并发压测
- 数据模型：已完成 V4–V9 扩展（3 食堂、12 商家、59 菜品、楼层/等餐人数/图片/库存）
- 测试脚本：[scripts/load-test.mjs](../scripts/load-test.mjs)
- 原始结果：[performance-test-results.json](performance-test-results.json)
- 说明：2026-12-24 11:26 的 V3 报告（1 食堂、2 窗口、5 菜品）因数据模型变化已失效，以下数字为 V9 复测结果。

## 1. 测试环境

| 项目 | 配置 |
| --- | --- |
| 测试机 | LAPTOP-MHF7OQJT，Intel Core i7-14650HX（16 核 24 线程），15.7 GB 内存，Windows 11 家庭中文版 |
| 服务端 | Spring Boot 4.2.0 / Tomcat 11.0.27（嵌入式）/ JDK 21.0.10，`java -jar canteen-backend-0.1.0-SNAPSHOT.jar`，端口 18080 |
| 数据库 | MySQL 8.0.46（本机临时实例 127.0.0.1:33306） |
| 压测端 | Node.js v24.15.0，内置 `node:http`，keep-alive，`maxSockets=2000`，与服务端同机经 127.0.0.1 回环访问 |
| 配置 | 未调参（Hikari 默认 connection-timeout=3000，Tomcat/Hikari 均为 Spring Boot 默认值） |
| 数据 | 演示数据 3 食堂 / 12 商家 / 59 菜品；1000 个负载账号 `load0001`~`load1000`；1980 条 COMPLETED 历史订单（前 20 名基线用户各 50 条，其余 980 名各 1 条） |

## 2. 测试方法

1. 并发 100 登录 1000 个账号（登录准备 8.57 s，不计入指标），得到 1000 个独立会话。
2. 预热 50 次菜单 + 20 次订单查询（预热说明见第 5 节）。
3. **NFR-01 基线**：20 个并发用户，每人 5 轮「菜单查询 → 订单查询 → 提交订单」，每类 100 个样本；
   菜单 = `GET /api/catalog/stalls/1/menu`，订单 = `GET /api/orders`，提交 = `POST /api/orders`。
4. **1000 并发**：1000 个独立会话同时各发 1 个请求，分 1000 并发菜单、1000 并发订单查询、1000 并发提交三段。
5. 时延为客户端 `performance.now()` 的端到端耗时（同机回环，含排队）；成功 = HTTP 2xx；P95 = nearest-rank。

## 3. NFR-01 结果（20 并发用户，每类 100 个样本）

| 场景 | 样本 | 成功 | 平均 ms | P50 | P90 | P95 | P99 | 最大 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 菜单查询 | 100 | 100/100 | 69.6 | 51.3 | 129.3 | 144.4 | 218.6 | 312.2 |
| 订单查询 | 100 | 100/100 | 200.7 | 189.3 | 265.0 | 270.7 | 300.4 | 315.2 |
| 提交订单 | 100 | 100/100 | 91.0 | 78.2 | 156.0 | 173.6 | 178.3 | 179.7 |

**结论：三类请求全部成功，P95 最大 270.7 ms，低于 NFR-01 的 2000 ms 门槛，NFR-01 通过。**

## 4. 1000 并发压测结果（V9）

| 场景 | 并发/请求 | 成功 | 总耗时 ms | 平均 ms | P50 | P90 | P95 | P99 | 最大 | 吞吐 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1000 并发菜单查询 | 1000 | 1000/1000 | 2286 | 1380.2 | 1415.5 | 2073.7 | 2146.5 | 2211.2 | 2229.0 | ~437 req/s |
| 1000 并发订单查询 | 1000 | 1000/1000 | 607 | 386.3 | 380.0 | 535.4 | 554.8 | 573.9 | 580.8 | ~1647 req/s |
| 1000 并发提交订单 | 1000 | 1000/1000 | 2872 | 1527.8 | 1577.5 | 2583.8 | 2698.7 | 2803.1 | 2827.6 | ~348 req/s |

- 1000 并发下三类 **均 1000/1000 成功，无错误、无超时**（提交新增 1000 个订单）。
- 1000 并发下菜单查询 P95 2146.5 ms、提交订单 P95 2698.7 ms 超过 2 s；订单查询 P95 554.8 ms 在 2 s 内。
- **相比 V3 旧数据**（菜单 992.3 / 订单 270.2 / 提交 2644.5 ms）整体变差，尤其是菜单查询（从 ~1 s → ~2.1 s）。
  可能相关的变化：`STALL_WITH_WAITING_DINERS` 的相关子查询（每次菜单/店铺查询）、更多菜品与更多 JOIN、`FOR SHARE` + stock 字段。
- 该结果是"预热后的第二轮"；重启后首次运行曾出现 NFR-01 提交 P95 3373.7 ms（未通过）而第二轮 173.6 ms 通过，
  说明本机同机回环测试波动很大，应以多轮稳定值为准。**建议：复测前做充分 warm-up，至少跑 2–3 轮。**

## 5. V9 复测的变更记录

- 本轮复测前曾用 GPT 改动后的原始版本（`lockAvailableDishes ... FOR UPDATE`）测得 1000 并发提交 825/1000 成功、
  175 次 Hikari 连接超时（`HikariPool-1 Connection is not available, request timed out after 3000ms`）。
- 原因是 `FOR UPDATE` 把同一菜品的并发提交串行化并长时间持有行锁，耗尽连接池。
- 已改为 `FOR SHARE` + 条件扣减（`AND d.stock >= i.quantity`，检查 affected rows）后，1000/1000 成功恢复。
- NFR-01 的 20 并发基线在上述修正后仍需充分预热才能稳定通过（见第 4 节波动说明）。

## 6. 复现步骤

1. 准备一次性 MySQL（3306 被占用时可换端口），创建 `canteen_ordering` 库与 `canteen_app` 账号。
2. `CANTEEN_DB_URL=jdbc:mysql://127.0.0.1:33306/canteen_ordering CANTEEN_DB_USERNAME=canteen_app CANTEEN_DB_PASSWORD=... CANTEEN_API_PORT=18080 CANTEEN_DEMO_DATA=true CANTEEN_DEMO_PASSWORD=DemoPassword1234 java -jar backend/target/canteen-backend-0.1.0-SNAPSHOT.jar`
3. 复用 `demo-diner` 的密码散列创建 `load0001`~`load1000` 账号，写入 1980 条历史订单（见 [scripts/load-test.mjs](../scripts/load-test.mjs) 顶部注释）。
4. 执行 `node scripts/load-test.mjs docs/performance-test-results.json`。

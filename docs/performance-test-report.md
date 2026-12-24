# 信大食堂订餐系统 高并发性能测试报告

- 测试时间：2026-12-24 11:26（Asia/Shanghai）
- 测试依据：实验二 NFR-01，以及追加的 1000 并发压测
- 测试脚本：[scripts/load-test.mjs](../scripts/load-test.mjs)
- 原始结果：[performance-test-results.json](performance-test-results.json)

## 1. 测试环境

| 项目 | 配置 |
| --- | --- |
| 测试机 | LAPTOP-MHF7OQJT，Intel Core i7-14650HX（16 核 24 线程），15.7 GB 内存，Windows 11 家庭中文版 |
| 服务端 | Spring Boot 4.2.0 / Tomcat 11.0.27（嵌入式）/ JDK 21.0.10，`java -jar canteen-backend-0.1.0-SNAPSHOT.jar`，端口 18080 |
| 数据库 | MySQL 8.0.46（本机临时实例 127.0.0.1:33306） |
| 压测端 | Node.js v24.15.0，内置 `node:http`，keep-alive，`maxSockets=2000`，与服务端同机经 127.0.0.1 回环访问 |
| 配置 | 未调参，沿用 application.properties（Hikari connection-timeout=3000，Tomcat/Hikari 其余为 Spring Boot 默认值） |
| 数据 | 演示食堂 1 个、窗口 2 个、菜品 5 个；1000 个负载账号 `load0001`~`load1000`；1980 条 COMPLETED 历史订单（前 20 名基线用户各 50 条，其余 980 名各 1 条） |

## 2. 测试方法

1. 先用并发 100 登录 1000 个账号，拿到 1000 个独立 JSESSIONID 会话（登录总耗时 6.86 s，不计入指标）。
2. 预热：50 次菜单请求 + 20 次订单查询。
3. **NFR-01 基线**：20 个并发用户，每人循环 5 轮「菜单查询 → 订单查询 → 提交订单」，
   每类正好 100 个样本（20 用户 × 5 轮）。菜单查询 = `GET /api/catalog/stalls/1/menu`，
   订单查询 = `GET /api/orders`，提交订单 = `POST /api/orders`。
4. **1000 并发**：全部 1000 个独立会话在同一时刻各发 1 个请求，分为三个独立阶段：
   1000 并发菜单查询、1000 并发订单查询、1000 并发提交订单。
5. 时延为客户端 `performance.now()` 从发起请求到读完响应的端到端耗时（同机回环，含排队时间）；
   成功 = HTTP 2xx；分位数为 nearest-rank 法。每个场景同时记录状态码分布。

## 3. NFR-01 结果（20 并发用户，每类 100 个样本）

| 场景 | 样本 | 成功 | 平均 ms | P50 | P90 | P95 | P99 | 最大 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 菜单查询 | 100 | 100/100 | 32.96 | 30.6 | 61.0 | 80.5 | 109.9 | 114.51 |
| 订单查询 | 100 | 100/100 | 99.49 | 97.5 | 145.3 | 149.0 | 152.4 | 155.70 |
| 提交订单 | 100 | 100/100 | 63.64 | 54.3 | 90.9 | 101.1 | 126.2 | 165.56 |

**结论：三类请求全部成功（无 4xx/5xx、无超时），P95 最大 149.0 ms，远低于 NFR-01 的 2000 ms 门槛，NFR-01 通过。**

## 4. 1000 并发压测结果

| 场景 | 并发/请求 | 成功 | 总耗时 ms | 平均 ms | P50 | P90 | P95 | P99 | 最大 | 吞吐 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1000 并发菜单查询 | 1000 | 1000/1000 | 1060 | 875.42 | 868.8 | 978.8 | 992.3 | 1006.2 | 1040.68 | ~943 req/s |
| 1000 并发订单查询 | 1000 | 1000/1000 | 294 | 222.91 | 238.6 | 265.5 | 270.2 | 277.4 | 284.92 | ~3401 req/s |
| 1000 并发提交订单 | 1000 | 1000/1000 | 2819 | 1422.28 | 1390.0 | 2517.4 | 2644.5 | 2759.2 | 2780.36 | ~355 req/s |

结论：

- 1000 并发下三类请求 **1000/1000 全部成功，无错误、无超时**（提交订单 1000 个新订单入库，`meal_orders` 从 1980 → 3080）。
- 1000 并发 **菜单查询 P95 992.3 ms、订单查询 P95 270.2 ms**，仍在 2 s 内（菜单数字经第 6 节复核为预热偏差，稳态下两者同量级）；
  **1000 并发提交订单 P95 2644.5 ms**，若套用 NFR-01 的 2 s 门槛则不达标，但全部请求最终成功（最大 2780 ms）。
- 提交订单的瓶颈最明显：**下单涉及事务、行锁和多张表写入**，1000 并发时吞吐约 355 req/s，
  时延从 20 并发的 P95 101 ms 放大到 1000 并发的 P95 2644 ms。
- 说明：这是同机回环压测（压测端与服务端共享 CPU/内存），未调参的默认配置下测得；
  实际部署时压测端与服务端分离可得到略低的客户端时延。NFR-01 的 2 s 口径是 20 并发用户，已通过；
  1000 并发为仅作压力观察的补充场景。

## 5. 复现步骤

1. 准备一次性 MySQL（3306 被占用时可换端口），创建 `canteen_ordering` 库与 `canteen_app` 账号。
2. `CANTEEN_DB_URL=jdbc:mysql://127.0.0.1:33306/canteen_ordering CANTEEN_DB_USERNAME=canteen_app CANTEEN_DB_PASSWORD=... CANTEEN_API_PORT=18080 CANTEEN_DEMO_DATA=true CANTEEN_DEMO_PASSWORD=DemoPassword1234 java -jar backend/target/canteen-backend-0.1.0-SNAPSHOT.jar`
3. 复用 `demo-diner` 的密码散列创建 `load0001`~`load1000` 账号，写入历史订单（见 [scripts/load-test.mjs](../scripts/load-test.mjs) 顶部注释）。
4. 执行 `node scripts/load-test.mjs docs/performance-test-results.json`。

## 6. 对“菜单查询比订单查询慢 4 倍”的复核（11:35）

复核结论：**这不是菜单接口的固有性能差距，是那一轮测量的预热/测量顺序偏差**。

### 6.1 菜单查询的代码与 SQL

[CatalogController.java](../backend/src/main/java/cn/edu/nuist/canteen/catalog/CatalogController.java#L36-L43) 的 `GET /api/catalog/stalls/{stallId}/menu`：

```java
@GetMapping("/stalls/{stallId}/menu")
Menu menu(@PathVariable long stallId) {
    var stall = catalog.findStall(stallId);
    if (stall == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "窗口不存在");
    return new Menu(stall, catalog.findPublicDishes(stallId));
}
```

对应的两条 SQL（[CatalogMapper.java](../backend/src/main/java/cn/edu/nuist/canteen/catalog/CatalogMapper.java#L29-L40)）：

```sql
SELECT id, canteen_id, name, accepting_orders FROM stalls WHERE id = #{stallId};
SELECT id, name, price, sale_status FROM dishes
WHERE stall_id = #{stallId} AND sale_status <> 'OFF_SHELF' ORDER BY id;
```

- **没有 N+1**：固定 2 条 SQL，不是循环查分类/规格（代码里没有循环查询）。
- **没有缓存**：确实没加缓存；但当前数据量下它不是瓶颈。
- **返回体很小**：1000 并发下实测 menu 响应平均 269 字节，而订单查询平均 595 字节，不是 JSON 序列化造成的。
- `EXPLAIN ANALYZE`：菜单 SQL 实际 ~0.04 ms（走 `fk_dish_stall` 的 `stall_id` 索引），订单查询 SQL ~0.02 ms，数据库成本可忽略。

### 6.2 交替复测：预热后两者同量级

重启全新 JVM、重新登录 1000 个会话、只做 100 次菜单预热后，交替做 4 轮 1000 并发（每轮 1000 个独立会话同时请求）：

| 轮次 | 菜单 avg / P95 (ms) | 订单查询 avg / P95 (ms) |
| --- | ---: | ---: |
| 1 | 686 / 711 | 335 / 428 |
| 2 | 226 / 247 | 238 / 282 |
| 3 | 236 / 280 | 233 / 295 |
| 4 | 230 / 244 | 337 / 387 |

另一组同样模式：菜单 795 → 374 → 339 → 327 ms，订单查询 516 → 386 → 322 → 350 ms。
**从第 2 轮起菜单与订单查询进入同一量级（~230–300ms）**，第 1 轮偏高属于 JIT 编译/线程池/连接池的首次预热成本。
原压测脚本在 1000 并发前只做了 50 次菜单 + 20 次订单预热，且“菜单查询”恰好排在“订单查询”之前，故得到 875ms vs 222ms 的单次偏差；
不能据此得出“菜单比订单慢 4 倍”。正确做法是测前做 1000 级 warm-up，或交替多轮取稳定轮。

### 6.3 其他两点

- 提交订单的“长尾”：1000 并发下所有请求成功，avg 1.4s / P95 2.6s / max 2.8s，确实存在队列尾部；主要瓶颈是每次下单有 7 次 SQL（且事务内多表写入）+ 默认 Hikari 连接池（默认 10）排队，可考虑缩短事务/调大连接池。NFR-01 的 20 并发口径已通过。
- 数据一致性：1000 并发提交后 `meal_orders` 由 1980 → 3080，恰好新增 1000 条（status=PENDING），无丢失、无重复。
- 持续施压（1–3 分钟）尚未做；若需要可用 k6/Locust 补测。

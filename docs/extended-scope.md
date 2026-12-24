# 扩展业务需求与验收（实验二范围之外）

实验二的需求边界（见 `202413950014孙鹏飞软件工程实践2.docx` 1.2）之外的扩展。以下内容不计入原 FR-01~FR-10 的验收口径，属于后续增加的演示功能。

| 编号 | 扩展功能 | 说明 | 验收要点 |
| --- | --- | --- | --- |
| E-01 | 食堂楼层 | `stalls.floor_number`，食堂下按楼层展示商家（V6） | 选食堂后可切 1/2 楼，商家按楼层过滤；无楼层时商家默认 1 楼 |
| E-02 | 等餐人数 | 商家列表返回 `waitingDiners`：该商家 PENDING + PREPARING 订单的去重用户数，页面每 30 秒刷新（V5） | `GET /api/catalog/canteens/{id}/stalls` 返回数值；下单后数字变化 |
| E-03 | 菜品图片 | `dishes.photo_id` + `photo`（MEDIUMBLOB，V7）；商家可上传 ≤5MB 的 JPG/PNG，服务端缩到 960px 后回 JPEG；`GET /api/catalog/photos/{photoId}` | 上传成功后菜单有照片；公开仅可见在售菜品照片，下架菜品本商家可见；非法文件返回 400 |
| E-04 | 菜品库存 | `dishes.stock` 可空=不限量；下单在 `lockAvailableDishes ... FOR UPDATE` 后扣减并记 `order_items.stock_reserved`（V8） | 数量超库存返回 409；下单后剩余减少；CANCELLED、REJECTED、VOIDED、NO_SHOW 回补；COMPLETED 不回补 |
| E-05 | 商家工作台增强 | 图片上传/移除、库存编辑、上下架快捷切换（`PATCH /api/staff/dishes/{id}`）；库存更新带 `previousStock` 乐观锁 | 并发改库存时旧 `previousStock` 返回 409 |
| E-06 | 账号角色枚举 | 账号角色改用 Java enum；V4 原本允许未使用的 ADMIN，已在 V9 收回，只保留 DINER / STAFF | 登录角色仍为 DINER / STAFF；原权限隔离用例不变 |

## 不影响原需求

- 原 FR-01~FR-10、BR-01~BR-06 的行为不变（窗口/商家文案除外）。
- 扩展后数据集变大（3 食堂、12 商家、59 菜品），NFR-01 已按新数据集复测，见 `docs/performance-test-report.md`（V9 复测版）。

# 信大食堂订餐

课程项目使用 Java 21、Spring Boot、Maven、MyBatis、MySQL 8 和 Vue 3。后端位于 `backend`，前端位于 `frontend`。前端使用 TypeScript 和 Vite。

## 前端界面

前端使用 Element Plus 组件库，并参考 Dribbble 的点餐类界面做了校园食堂风格的视觉改版：暖白背景、酒红主色，食堂大图 hero、楼层与商家选择、菜品实拍图、餐篮侧栏、订单状态时间线和取餐码票券。页面截图在 [docs/screenshots](docs/screenshots/)：

- 顾客端：[菜单页](docs/screenshots/catalog-menu.png)、[我的订单](docs/screenshots/orders-diner.png)、[登录页](docs/screenshots/login.png)、[手机端菜单](docs/screenshots/mobile-catalog.png)
- 商家端：[店铺管理](docs/screenshots/staff-management.png)、[取餐核验](docs/screenshots/pickup-check.png)

## Windows 一键启动

启动本机 MySQL 并创建项目库后，在 IDEA 终端的项目根目录执行。

```powershell
.\start-dev.ps1
```

首次填写数据库连接，JDBC 地址可回车使用默认值。演示密码处直接回车会用 `CanteenDemo2026!` 创建演示账号，也可以自选至少 12 个字符的密码。已保存的启动配置里没有演示密码时，重启也会使用默认值初始化。数据库中已有的演示账号继续使用原密码。设置 `CANTEEN_DEMO_DATA=false` 可跳过初始化。启动配置保存在 Git 忽略的 `.env.canteen.local.xml` 中，填写的密码由当前 Windows 用户加密保存。后续直接运行同一条命令即可。更改启动配置时执行 `.\start-dev.ps1 -Configure`。

脚本会在缺少前端依赖时安装，启动后端和前端，并等到健康检查通过后显示页面地址。按 Ctrl+C 可以同时停止两端。启动日志在 `.dev-logs` 中。

## 在 IntelliJ IDEA 中打开

1. 打开项目根目录的 `pom.xml`，按 Maven 项目导入。
2. 将 Project SDK 和 Maven Runner 的 JRE 设为 Java 21。Maven home path 选择 Maven Wrapper。
3. 选择 **Spring Boot Backend** 运行配置。在 Environment variables 中填入数据库连接参数。
4. 在 IDEA Terminal 中进入 `frontend`，执行 `npm.cmd ci`。选择 **Vue Frontend** 运行配置，也可以在同一终端执行 `npm.cmd run dev`。

## MySQL

默认地址为 `127.0.0.1:3306`。用已有的 MySQL 管理账号为项目创建独立数据库，并给项目账号分配此库的权限。

```sql
CREATE DATABASE IF NOT EXISTS canteen_ordering
    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

后端启动时，Flyway 会在项目库中创建账号、食堂、商家和菜品表。开发账号需要有运行本项目迁移所需的建表权限。

| 环境变量 | 默认值 | 用途 |
| --- | --- | --- |
| `CANTEEN_DB_URL` | `jdbc:mysql://127.0.0.1:3306/canteen_ordering` | MySQL 地址和数据库名 |
| `CANTEEN_DB_USERNAME` | `canteen_app` | 有权访问项目库的 MySQL 账号 |
| `CANTEEN_DB_PASSWORD` | 空 | 该账号的密码 |
| `CANTEEN_API_PORT` | `8080` | 修改时同步设置后端与前端运行配置 |
| `CANTEEN_DEMO_DATA` | `false` | 在本地演示库中生成示例菜单和账号 |
| `CANTEEN_DEMO_PASSWORD` | 空 | 首次生成演示账号时使用的密码，至少 12 个字符，最多 72 个 UTF-8 字节 |

IDEA 的运行配置存放在 `.run`。数据库密码填在本机的环境变量里。可以在 **Run → Edit Configurations** 中复制一个取消勾选 **Store as project file** 的后端配置，再填写数据库凭据。

## 首次演示

使用上面的一键启动脚本即可初始化。若单独从 IDEA 启动后端，在运行配置里设置 `CANTEEN_DEMO_DATA=true`，并为 `CANTEEN_DEMO_PASSWORD` 填入自选密码。演示数据包含中苑老食堂、西苑老食堂和东苑新食堂，每个食堂两层，每层两家示例商家。启用演示数据并提供演示密码后，原来的第一食堂和第二食堂分别更名为中苑老食堂和西苑老食堂，并补充东苑新食堂。

| 账号 | 角色与可用操作 |
| --- | --- |
| `demo-diner` | 师生账号，浏览食堂与商家菜单 |
| `demo-staff` | 中苑老食堂 1 楼 · 家常快餐 |
| `demo-staff-2` | 中苑老食堂 1 楼 · 老街面馆 |
| `demo-staff-3` | 中苑老食堂 2 楼 · 金陵鸭腿饭 |
| `demo-staff-4` | 中苑老食堂 2 楼 · 西北特色面 |
| `demo-staff-5` | 西苑老食堂 1 楼 · 小碗菜自选快餐 |
| `demo-staff-6` | 西苑老食堂 1 楼 · 淮南牛肉汤 |
| `demo-staff-7` | 西苑老食堂 2 楼 · 山城小面 |
| `demo-staff-8` | 西苑老食堂 2 楼 · 广式煲仔饭 |
| `demo-staff-9` | 东苑新食堂 1 楼 · 台式卤肉饭 |
| `demo-staff-10` | 东苑新食堂 1 楼 · 苏式汤面 |
| `demo-staff-11` | 东苑新食堂 2 楼 · 农家小炒 |
| `demo-staff-12` | 东苑新食堂 2 楼 · 北方水饺 |

新建演示账号使用初始化时的演示密码，已有账号沿用原密码。浏览菜单可直接打开首页，商家账号登录后进入店铺管理页。菜品售罄时仍显示在菜单中，下架后从公开菜单隐藏。

### 校级管理

首次启用校级管理时，在项目根目录运行 `./start-dev.ps1 -InitializeAdmin`，按提示设置独立的管理员账号和密码。默认账号名为 `campus-admin`。密码至少 12 个字符，最多 72 个 UTF-8 字节。普通启动继续使用已建立的管理员账号。重复初始化会保留已有管理员的密码。

使用 IDEA 或独立运行后端时，可通过 `CANTEEN_ADMIN_USERNAME`（可省略）和 `CANTEEN_ADMIN_PASSWORD` 初始化管理员。管理员登录后直接进入「校级管理」。

- **食堂和商家**。新增或编辑食堂名称，配置商家的所属食堂、楼层和名称。调整后的归属会显示在公开菜单中。
- **账号**。为师生或商家开通账号，开通商家账号时绑定具体商家。停用后已有会话失效，恢复后可重新登录。

### 每日备菜

商家在「店铺管理 → 每日备菜」点「沿用昨日菜单」，会勾选昨天供应的菜品，并带入昨天的计划备菜量。首日可点「按默认备菜量」。确认前可勾选、取消勾选或修改份数，留空表示不限量，填 0 表示售罄。

营业日按北京时间计算。师生端展示本店当天已确认且上架的菜品。重复确认只补齐未确认的菜品，盘中追加份数请用「补货」。菜品档案保留默认备菜量，确认时按档案价格生成当天售价。跨天取消订单时，回补原营业日库存。

### 下单、备餐与取餐

1. 使用 `demo-diner` 登录，依次选择食堂、楼层、商家，再选菜品和数量。快餐可单独选米饭和多份配菜，每单限一家店。点击餐篮的「去结算」核对明细与金额，选择模拟线上支付或到店支付，再确认下单。模拟支付用于演示，订单会记录支付方式，实际扣款为零。可以在「我的订单」查看明细，也可以取消待接单的订单。
2. 使用该商家的工作人员账号进入「商家订单」，点击刷新后查看订单。接单后进入备餐中。拒单需要填写原因，师生可在订单明细查看。
3. 备餐中的订单可点击「备餐完成」，系统生成 6 位取餐码，师生刷新订单详情即可查看。商家人员在「取餐核验」输入取餐码可查看订单金额和支付方式。到店支付的订单现场结算后确认交付，模拟订单会注明「未实际扣款」。确认交付后，订单变为已取餐并记录交付时间。
4. 备餐中或待取餐的订单可填写原因作废。餐段结束后，商家人员确认餐品仍未领取，再标记未取餐。取餐码只在待取餐状态有效，同一商家内不重复，确认交付、作废或标记未取餐后失效。已结束订单可在订单明细查看操作记录（操作者、状态变化、原因与时间）。
5. 商家暂停、菜品不可售或价格变动时，提交会提示相应原因。网络异常时，可对原选择重试，或到「我的订单」核对提交结果。

### 个人资料

师生、食堂工作人员和校级管理员都可以从页头打开「个人资料」，填写显示姓名和选填的联系信息，保存后可以再次编辑。资料只对当前账号开放，登录账号和角色会显示在表单上。

### 菜品心愿

师生可以从菜单中的「本店心愿」进入，查看这家店的心愿，或发起新的菜品建议。同一家店已有相同的进行中心愿时，可以直接点「我也想吃」。发布时自动记上一票，每位师生对每条心愿最多支持一次，也可以取消支持。

菜名会显示在本店心愿墙。补充说明默认只给发布者和商家查看，发布时可选择公开。旧版提交的心愿保持原来的可见范围。在「我的心愿」可以查看自己提交或支持过的心愿进度和商家回复。

商家可以按支持人数或发布时间浏览本店心愿，也可以按处理状态筛选。心愿从「待查看」进入「评估中」，然后采纳或暂不考虑。采纳后可以标记「已上线」，每次更新可附一句回复。

Flyway V4–V9 增加账号角色约束校验、等餐人数索引、商家楼层（原有商家默认一楼）、菜品图片和菜品库存。商家继续使用 `stalls` 表与 `stallId`，保留原有账号绑定和订单关联。等餐人数按商家统计待接单和备餐中的去重用户，每 30 秒刷新。这些属于实验二范围外的扩展，需求与验收口径见 [docs/extended-scope.md](docs/extended-scope.md)。

## 联调与构建

前端地址是 [http://127.0.0.1:5173](http://127.0.0.1:5173)。Vite 将 `/api` 请求代理到后端。可访问 [健康检查](http://127.0.0.1:5173/api/health) 验证后端与 MySQL 连接。

后端和前端也可分别通过 IDEA Terminal 启动。

```powershell
# 项目根目录，先在当前终端设置数据库环境变量
.\mvnw.cmd -pl backend spring-boot:run
```

```powershell
# 另一个终端
Set-Location frontend
npm.cmd ci
npm.cmd run dev
```

后端构建在根目录执行 `.\mvnw.cmd verify`，前端构建在 `frontend` 执行 `npm.cmd run build`。

### MySQL 集成测试

在 MySQL 8 上创建独立的 `canteen_stock_test` 测试库，并给测试账号授予该库的读写和迁移权限。在项目根目录运行以下命令，替换为测试库的连接信息。

```powershell
$env:CANTEEN_TEST_DB_URL = 'jdbc:mysql://127.0.0.1:3306/canteen_stock_test'
$env:CANTEEN_TEST_DB_USERNAME = 'canteen_test'
$env:CANTEEN_TEST_DB_PASSWORD = '你的测试库密码'
.\mvnw.cmd -pl backend "-Dtest=OrderStockMySqlIT,WishWallMySqlIT,AccountProfileMySqlIT" test
```

测试启动真实后端，由 Flyway 迁移表结构，并为每个用例写入独立的测试数据。[GitHub Actions](.github/workflows/mysql-integration.yml) 在 push 和 pull request 时使用临时 MySQL 实例运行以下用例。

- 两个顾客同时争抢最后一份菜。一笔成功，一笔触发 409，库存归零，数据库中仅有一笔订单。
- 同一个顾客用相同的 `requestId`、菜品和模拟支付方式并发提交。两次都返回同一笔订单，数据库中只有一笔订单和一条预留明细，库存从 2 扣到 1。
- 昨日的计划量与余量独立；今天重复确认保留已扣库存，取消昨日订单只回补昨日库存。
- 心愿投票、防重复和处理状态，个人资料维护，校级管理权限及账号停用后的会话失效。

### 数据库升级

主线从 V11 升级时，Flyway 依次应用 V12 心愿墙、V13 个人资料、V14 校级管理员和 V15 每日备菜。数据库如果已从每日备菜预览分支应用 V15，Flyway 会补齐缺少的 V12–V14。已执行的 SQL 迁移保持原校验值。

## 性能测试

2026-12-24 在单机演示实例上完成 NFR-01 基准与 1000 并发压测（V9 数据模型下复测），详见 [性能测试报告](docs/performance-test-report.md)，
原始结果在 [performance-test-results.json](docs/performance-test-results.json)，压测脚本为
[scripts/load-test.mjs](scripts/load-test.mjs)。

- NFR-01（20 并发用户、1980 条历史订单、每类 100 次采样）：菜单查询 / 订单查询 / 下单全部成功，P95 分别为 144.4 / 270.7 / 173.6 ms，均 ≤ 2 s，通过。
- 1000 并发（1000 个独立登录会话同时请求）：菜单查询 / 订单查询 / 下单均 1000/1000 成功，P95 分别为 2146.5 / 554.8 / 2698.7 ms（同机回环，波动较大，详见报告）。

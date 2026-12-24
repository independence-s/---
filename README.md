# 信大食堂订餐

课程项目使用 Java 21、Spring Boot、Maven、MyBatis、MySQL 8 和 Vue 3。后端位于 `backend`，前端位于 `frontend`。前端使用 TypeScript 和 Vite。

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

| 环境变量 | 默认值 | 用途 |
| --- | --- | --- |
| `CANTEEN_DB_URL` | `jdbc:mysql://127.0.0.1:3306/canteen_ordering` | MySQL 地址和数据库名 |
| `CANTEEN_DB_USERNAME` | `canteen_app` | 有权访问项目库的 MySQL 账号 |
| `CANTEEN_DB_PASSWORD` | 空 | 该账号的密码 |
| `CANTEEN_API_PORT` | `8080` | 修改时同步设置后端与前端运行配置 |

IDEA 的运行配置存放在 `.run`。数据库密码填在本机的环境变量里。可以在 **Run → Edit Configurations** 中复制一个取消勾选 **Store as project file** 的后端配置，再填写数据库凭据。

## 联调与构建

前端地址是 [http://127.0.0.1:5173](http://127.0.0.1:5173)。Vite 将 `/api` 请求代理到后端。首页会访问 `GET /api/health`，由 Spring Boot 检查 MySQL 连接。
 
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

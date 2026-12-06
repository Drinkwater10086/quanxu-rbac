# 权序

1. 在项目根目录运行 `mvn clean verify`。构建使用 JDK 21。若终端找不到 `mvn`，也可在 IntelliJ IDEA 的 Maven 工具窗口运行 `clean` 和 `verify`，Maven Runner 的 JDK 设为 21。
2. 在 IDE 中打开 `pom.xml`，以项目根目录为运行目录，启动 `com.quanxu.rbac.App`。
3. 在空白 MySQL 8.4 开发库中执行 [sql/schema.sql](sql/schema.sql)。需要演示数据时，再执行一次 [sql/seed.sql](sql/seed.sql)。执行前用 `SELECT DATABASE();` 确认当前是可重建的开发库。
4. 将 `config/db.example.properties` 复制为 `config/db.local.properties`，填入开发库和应用账号。应用账号需要读取权限数据以及写入操作日志。

演示账号为 `demo_admin`、`demo_alice`、`demo_bob` 和 `demo_disabled`，仅供本地演示，初始口令均为 `QuanxuDemo-2026`。管理员能打开「权限验证 → 示范入口」，两个普通账号默认看不到该菜单，禁用账号无法登录。切换账号前退出登录。个人授权变化后可手动刷新菜单，打开入口时会重新检查当前权限。

> 命令行导入 SQL 时请带 `--default-character-set=utf8mb4`，否则中文 Windows 的 mysql 客户端会按 GBK 读取 UTF-8 文件，报 `Data too long for column 'name'`。例如：
>
> ```powershell
> mysql --default-character-set=utf8mb4 -h 127.0.0.1 -u root -p your_dev_schema < sql/schema.sql
> ```

## 已有库升级

已经跑过 PR #2（建表 + 种子）的开发库**不要**重跑 `sql/seed.sql`：它按固定主键插入，会报 `1062 Duplicate entry`。增量变更放在 `sql/migrations/`，按业务码匹配现有记录，可重复执行：

```powershell
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -u root -p your_dev_schema < sql/migrations/001_admin_permissions.sql
```

`001_admin_permissions.sql` 补齐 `USER_MANAGE`、`ROLE_MANAGE` 两个权限项、ADMIN 角色的授权，以及「系统管理」下的三个菜单。只新增行，不改不删已有数据；重复执行不会产生重复记录。全新的库仍然只跑 `sql/schema.sql` + `sql/seed.sql`，不需要这一步。

如果库里有**多个同名顶级「系统管理」菜单**（父项无法唯一确定），脚本会在写入前失败并报 `Check constraint 'system_menu_parent_must_be_unique' is violated`，事务整体回滚、不留半套数据。按下面两步处理后再重跑迁移。

**第 1 步：先看清楚有哪些父菜单、各自挂了什么子菜单，确认保留哪一个。**

```sql
SELECT p.id AS parent_id, p.label, c.id AS child_id, c.label AS child_label, c.route
FROM menu p
LEFT JOIN menu c ON c.parent_id = p.id
WHERE p.parent_id IS NULL AND p.route IS NULL AND p.label = '系统管理'
ORDER BY p.id, c.id;
```

**第 2 步：在事务里合并重复父菜单，再重跑 `001_admin_permissions.sql`。**

- 重复父菜单**下面没有子菜单**时，直接删除即可：

  ```sql
  DELETE FROM menu
  WHERE parent_id IS NULL AND route IS NULL AND label = '系统管理'
    AND id > (SELECT MIN(id) FROM (SELECT id FROM menu
                                   WHERE parent_id IS NULL AND route IS NULL
                                     AND label = '系统管理') t);
  ```

- 重复父菜单**下面还有子菜单**时，不能直接删：`menu.parent_id` 是自引用外键，会报 `1451 Cannot delete or update a parent row`。用 [sql/maintenance/merge_duplicate_system_menu.sql](sql/maintenance/merge_duplicate_system_menu.sql)，它在同一事务里先把子项改挂到保留的父菜单，再删除变空的重复父项：

  ```powershell
  mysql --default-character-set=utf8mb4 -h 127.0.0.1 -u root -p your_dev_schema < sql/maintenance/merge_duplicate_system_menu.sql
  ```

  脚本默认保留 `id` 最小的一条；想保留别的，把脚本里的 `SET @keep := (SELECT MIN(id) ...)` 改成具体 id。子菜单不会丢失，`route` 保持不变。

处理完再执行 `001_admin_permissions.sql`。

## 功能与权限码

| 菜单 | 路由 | 需要的权限码 | 说明 |
|---|---|---|---|
| 权限验证 → 示范入口 | `demo.access` | `DEMO_ACCESS` | 联调权限规则用 |
| 系统管理 → 用户管理 | `admin.users` | `USER_MANAGE` | 查询、新增、改名、启停账号 |
| 系统管理 → 角色与权限 | `admin.roles` | `ROLE_MANAGE` | 角色增删改、按组勾选权限项 |
| 系统管理 → 角色分配 | `admin.assign` | `ROLE_ASSIGN` | 给账号全量替换角色集合 |

内置角色为 `ADMIN`（系统管理员）和 `USER`（普通用户）。`ADMIN` 拥有上表全部权限码；`USER` 初始没有权限码，需要由管理员配置。

## 测试

`mvn test` 会跑 46 个用例，其中数据库集成测试连接真实 MySQL：先把 `config/db.example.properties` 复制为被忽略的 `config/db.test.properties`，指向**可重建的测试库**（测试会 `DROP TABLE` 后重建），账号需要建表权限。文件不存在时集成用例被跳过而不是失败。

界面用例不依赖桌面会话，会把三个面板渲染成 PNG 放到 `target/ui-render/`。

## 协作接口

- 用户模块用 `PasswordHasher.hash(char[])` 保存密码哈希。账号状态使用 `ACTIVE` 和 `DISABLED`。用户退出后，旧 `Session` 无法继续提供业务操作者 ID。
- 业务 Service 从可信 `Session` 取得操作者，在所属业务事务中先调用 `PermissionService.requirePermission(connection, session, permissionCode)`，再执行受保护操作。角色和个人授权以同一套规则计算。
- 审批与审计模块可在同一 JDBC 事务中调用 `AuditService.record`。授权对象从 `permission_request` 取得，时间列使用 UTC。登录失败无可信操作者，`audit_log.actor_id` 可空，能匹配的账号作为审计目标。
- 多语句写入统一走 `Transactions.run`：它在同一个 `Connection` 上提交或回滚，Service 只写业务语句。
- 新增权限码请同时补 `sql/seed.sql` 与 `menu` 行；菜单显示和业务校验共用同一个权限码，缺一条就会出现「看得到点不开」。
- 当前菜单路由 `demo.access`、`admin.users`、`admin.roles`、`admin.assign` 已接入界面；审批和审计查询的页面路由随对应模块接入。

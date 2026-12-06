# 权序

1. 在项目根目录运行 `mvn clean verify`。构建使用 JDK 21。若终端找不到 `mvn`，也可在 IntelliJ IDEA 的 Maven 工具窗口运行 `clean` 和 `verify`，Maven Runner 的 JDK 设为 21。
2. 在 IDE 中打开 `pom.xml`，以项目根目录为运行目录，启动 `com.quanxu.rbac.App`。
3. 在空白 MySQL 8.4 开发库中执行 [sql/schema.sql](sql/schema.sql)。需要演示数据时，再执行一次 [sql/seed.sql](sql/seed.sql)。执行前用 `SELECT DATABASE();` 确认当前是可重建的开发库。
4. 将 `config/db.example.properties` 复制为 `config/db.local.properties`，填入开发库和应用账号。应用账号需要读取权限数据以及写入操作日志。

演示账号为 `demo_admin`、`demo_alice`、`demo_bob` 和 `demo_disabled`，仅供本地演示，初始口令均为 `QuanxuDemo-2026`。管理员能打开「权限验证 → 示范入口」，两个普通账号默认看不到该菜单，禁用账号无法登录。切换账号前退出登录。个人授权变化后可手动刷新菜单，打开入口时会重新检查当前权限。

## 协作接口

- 用户模块用 `PasswordHasher.hash(char[])` 保存密码哈希。账号状态使用 `ACTIVE` 和 `DISABLED`。用户退出后，旧 `Session` 无法继续提供业务操作者 ID。
- 业务 Service 从可信 `Session` 取得操作者，在所属业务事务中先调用 `PermissionService.requirePermission(connection, session, permissionCode)`，再执行受保护操作。角色和个人授权以同一套规则计算。
- 审批与审计模块可在同一 JDBC 事务中调用 `AuditService.record`。授权对象从 `permission_request` 取得，时间列使用 UTC。登录失败无可信操作者，`audit_log.actor_id` 可空，能匹配的账号作为审计目标。
- 当前菜单路由 `demo.access` 用于联调权限规则。角色分配、审批和审计查询的页面路由随对应模块接入。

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

## 权限申请（第一阶段）

- 登录后点击主窗口的「权限申请」，选择权限项并填写理由，即可提交；下方表格显示本人的申请记录和状态。
- 提交时申请人取自可信 `Session`，界面不传用户 ID；权限项校验、写入 `permission_request` 和成功审计 `REQUEST_SUBMITTED` 在同一个 JDBC 事务内完成，失败整体回滚。
- 「我的申请」始终按当前会话的申请人过滤，因此同一角色的两个账号互相看不到对方的记录。
- 迁移脚本 `sql/migrations/001_permission_request_applicant_index.sql` 为按申请人查询补充索引，在已有开发库上单独执行一次。
- 暂定假设（待小组统一规则）：已通过角色或有效个人授权拥有的权限不出现在可申请列表；允许对同一权限重复提交待审批申请。审批、个人授权与授权到期/撤销属于后续阶段。
- 集成测试使用 `config/db.local.properties` 指向的开发库，需先执行 `sql/schema.sql` 和 `sql/seed.sql`；缺少配置或演示账号时自动跳过。运行 `mvn -B test` 即可。

## 权限审批（第二阶段）

- 拥有 `REQUEST_REVIEW` 权限的账号（种子数据中的 `demo_admin`）登录后点击「审批」，可查看全部待审批申请。
- 通过时可在「授权到期时间」填写 `yyyy-MM-dd HH:mm`（本机时区，留空表示永久有效）；时间必须晚于当前时刻。
- 通过操作在同一事务中完成：条件更新 `PENDING → APPROVED`、写入唯一个人授权、记录 `REQUEST_APPROVED` 成功审计。更新行数不为 1（已被处理或不存在）时整体回滚并提示。
- 拒绝只把状态推进为 `REJECTED` 并记录 `REQUEST_REJECTED`，不生成个人授权。
- 普通账号调用审批接口会得到权限拒绝，界面提示「当前账号没有此操作的权限」。

## 个人授权与到期（第三阶段）

- 管理员点击「个人授权」查看全部授权记录，状态按 `revoked_at`、`expires_at` 与当前时间显示为「有效 / 已过期 / 已撤销」。
- 撤销只更新 `personal_grant.revoked_at` 并记录 `GRANT_REVOKED` 成功审计；重复撤销会被拒绝。撤销或到期后，该个人来源不再提供权限；若角色仍授予同一权限，则权限继续有效。
- 数据库时间列统一存 UTC，界面按本机时区显示和录入。




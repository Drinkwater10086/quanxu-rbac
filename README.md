# 权序

## 当前 Python 桌面版

最新 Python 源码在 [python版](python版/) 目录。运行方式见 [Python 使用说明](python版/README.md)，最新职责见 [分工说明](python版/分工说明.md)。AI 处理前请阅读 [工作规则](python版/AGENTS.md)。

在 python版 目录安装 requirements.txt 中的依赖，按 db.example.ini 创建本机 db.ini，启动 MySQL 后运行 python app.py。个人数据库配置不得提交。

下面保留历史 Java 版本的运行说明。

1. 在项目根目录运行 `mvn clean verify`。构建使用 JDK 21。若终端找不到 `mvn`，也可在 IntelliJ IDEA 的 Maven 工具窗口运行 `clean` 和 `verify`，Maven Runner 的 JDK 设为 21。
2. 在 IDE 中打开 `pom.xml`，以项目根目录为运行目录，启动 `com.quanxu.rbac.App`。
3. 在空白 MySQL 8.4 开发库中执行 [sql/schema.sql](sql/schema.sql)。需要演示数据时，再执行一次 [sql/seed.sql](sql/seed.sql)。执行前用 `SELECT DATABASE();` 确认当前是可重建的开发库。
4. 将 `config/db.example.properties` 复制为 `config/db.local.properties`，填入开发库和应用账号。应用账号需要读取权限数据以及写入操作日志。

演示账号为 `admin`、`alice`、`bob` 和 `disabled`，仅供本地演示，初始口令均为 `123456`。管理员能打开「权限验证 → 示范入口」，两个普通账号默认看不到该菜单，禁用账号无法登录。切换账号前退出登录。个人授权变化后可手动刷新菜单，打开入口时会重新检查当前权限。

> 这 6 位口令只存在于 `sql/seed.sql` 预置的演示账号上，方便课设现场登录。通过「用户管理 → 新增用户」创建账号时，密码校验规则不变，仍要求至少 8 位。

> 这批账号只写在新空库的 `sql/seed.sql` 里。已经初始化的开发库保持原来的账号名不变（如 `demo_admin`），需要改名请自行执行 `UPDATE users SET username = ...`，没有随附的重命名迁移。

## Windows 命令行导入

在 PowerShell 切换到项目根目录，再启动 MySQL 客户端。将 `your_dev_schema` 换成实际的开发库名。若 `mysql.exe` 不在 PATH，用 `& 'C:/Program Files/MySQL/MySQL Server 8.4/bin/mysql.exe'` 代替命令开头。使用 `-p` 后在客户端提示符输入密码。

```powershell
mysql.exe --default-character-set=utf8mb4 -h 127.0.0.1 -u root -p your_dev_schema
```

在出现 `mysql>` 后执行以下命令。相对路径从启动客户端时所在的项目根目录解析，`utf8mb4` 用于正确读入脚本中的中文。

**新建空库**

```sql
SELECT DATABASE();
SOURCE sql/schema.sql;
SOURCE sql/seed.sql;
SOURCE sql/migrations/001_request_module.sql;
```

**已有开发库升级**

按下列顺序执行尚未应用的迁移。种子脚本使用固定主键，只用于初始化空库。

```sql
SELECT DATABASE();
SOURCE sql/migrations/001_admin_permissions.sql;
SOURCE sql/migrations/001_request_module.sql;
SOURCE sql/migrations/002_permission_catalog.sql;
```

`001_admin_permissions.sql` 补齐 `USER_MANAGE`、`ROLE_MANAGE`、ADMIN 角色的授权及三个「系统管理」菜单。`001_request_module.sql` 补齐申请权限、角色关联、四个菜单及申请人查询索引。`002_permission_catalog.sql` 补齐 `PERMISSION_MANAGE`、ADMIN 授权和「系统管理 → 权限目录」菜单。三份脚本按业务码匹配现有记录，可以重复执行。全新库通过种子脚本获得权限和菜单数据，再通过 `001_request_module.sql` 创建申请人和提交时间的复合索引，`002_permission_catalog.sql` 在全新库上为空操作。


如果库里有**多个同名顶级「系统管理」菜单**（父项无法唯一确定），脚本会报 `Check constraint 'system_menu_parent_must_be_unique' is violated`。`001_admin_permissions.sql` 与 `002_permission_catalog.sql` 都按「先校验、后写入」组织：校验不通过时父菜单、权限项、角色关联、子菜单一条都不会新增——即使交互式 `mysql> SOURCE` 在报错后继续执行到 `COMMIT` 也一样。按下面两步处理后再重跑迁移。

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

  ```sql
  SOURCE sql/maintenance/merge_duplicate_system_menu.sql;
  ```

  脚本默认保留 `id` 最小的一条；想保留别的，把脚本里的 `SET @keep := (SELECT MIN(id) ...)` 改成具体 id。子菜单不会丢失，`route` 保持不变。

处理完后，在 `mysql>` 执行 `SOURCE sql/migrations/001_admin_permissions.sql;`。

## 功能与权限码

| 菜单 | 路由 | 需要的权限码 | 说明 |
|---|---|---|---|
| 权限验证 → 示范入口 | `demo.access` | `DEMO_ACCESS` | 联调权限规则用 |
| 系统管理 → 用户管理 | `admin.users` | `USER_MANAGE` | 查询、新增、改名、启停账号 |
| 系统管理 → 角色与权限 | `admin.roles` | `ROLE_MANAGE` | 角色增删改、按组勾选权限项 |
| 系统管理 → 角色分配 | `admin.assign` | `ROLE_ASSIGN` | 给账号全量替换角色集合 |
| 系统管理 → 权限目录 | `admin.permissions` | `PERMISSION_MANAGE` | 维护权限组与权限项（新增、改名、调组、删除） |
| 权限管理 → 我的申请 | `request.mine` | `REQUEST_SUBMIT` | 提交权限申请、查看自己的申请记录 |
| 权限管理 → 权限审批 | `review.pending` | `REQUEST_REVIEW` | 查看待审批申请，通过或拒绝 |
| 权限管理 → 个人授权 | `grant.manage` | `REQUEST_REVIEW` | 查看授权状态，撤销个人授权 |
| 权限管理 → 操作审计 | `audit.view` | `AUDIT_VIEW` | 按操作者、动作、结果、时间组合查询 |

内置角色为 `ADMIN`（系统管理员）和 `USER`（普通用户）。`ADMIN` 拥有上表全部权限码；`USER` 初始只有 `REQUEST_SUBMIT`（可以提交申请），其余权限需要管理员配置或审批授予。

## 测试

`mvn test` 会跑 105 个用例，其中数据库集成测试连接真实 MySQL：先把 `config/db.example.properties` 复制为被忽略的 `config/db.test.properties`，指向**可重建的测试库**（测试会 `DROP TABLE` 后重建），账号需要建表权限。文件不存在时集成用例被跳过而不是失败。

界面用例不依赖桌面会话，会把八个面板渲染成 PNG 放到 `target/ui-render/`。

## 协作接口

- 用户模块用 `PasswordHasher.hash(char[])` 保存密码哈希。账号状态使用 `ACTIVE` 和 `DISABLED`。用户退出后，旧 `Session` 无法继续提供业务操作者 ID。
- 业务 Service 从可信 `Session` 取得操作者，在所属业务事务中先调用 `PermissionService.requirePermission(connection, session, permissionCode)`，再执行受保护操作。角色和个人授权以同一套规则计算。
- 审批与审计模块可在同一 JDBC 事务中调用 `AuditService.record`。授权对象从 `permission_request` 取得，时间列使用 UTC。登录失败无可信操作者，`audit_log.actor_id` 可空，能匹配的账号作为审计目标。
- 多语句写入统一走 `Transactions.run`：它在同一个 `Connection` 上提交或回滚，Service 只写业务语句。
- 新增权限码请同时补 `sql/seed.sql` 与 `menu` 行；菜单显示和业务校验共用同一个权限码，缺一条就会出现「看得到点不开」。
- 当前菜单路由 `demo.access`、`admin.users`、`admin.roles`、`admin.assign`、`admin.permissions`、`request.mine`、`review.pending`、`grant.manage`、`audit.view` 已接入界面。

## 权限目录维护

- 「系统管理 → 权限目录」维护权限组与权限项本身，与「角色与权限」只决定角色拥有哪些权限是两件事。操作统一由 `PERMISSION_MANAGE` 控制，Service 在事务内先校验权限再写库。
- **权限编码创建后不再修改**：`role_permission`、`menu`、`permission_request` 都按 `permission.id` 引用，改名和调组不影响已有授权、菜单绑定和历史申请；审批侧的可申请列表会按新分组返回同一条权限。
- 删除规则：权限项只要还被角色、菜单或权限申请引用就拒绝删除，并在提示中给出各类引用数量；权限组下仍有权限项时也拒绝。两种情况都不做级联删除，避免清掉已有的授权和历史记录。
- 新增权限项后，角色页面重新打开即可勾选（勾选流程未改动）；给角色配置后，相关账号刷新菜单即可看到新入口。
- 已有库执行 `sql/migrations/002_permission_catalog.sql`，脚本按权限码、角色码、菜单路由匹配，可重复执行。
- 该脚本定位「系统管理」父菜单的顺序是：先用 `admin.users` / `admin.roles` / `admin.assign` 反查父项，保证新菜单与现有管理页面挂在一起；没有管理路由可锚定时，才回退到「顶级 + 无路由 + 无权限保护 + 标签为系统管理」的菜单。遇到「管理路由分属不同父项」「父菜单被权限保护」「回退时存在多个同名父项」三种情况会报 `admin_routes_must_share_one_parent`、`system_menu_parent_must_not_require_permission`、`system_menu_parent_must_be_unique`。
- 交互式 `mysql> SOURCE` 遇到报错后**仍会继续执行后面的语句**，所以脚本不依赖客户端中止：校验先做完并汇总成 `@valid`，权限项、角色关联、菜单三类写入全部以 `@valid = 1` 为前提。即使客户端继续跑到 `COMMIT`，冲突场景下这三类记录也不会新增。

## 权限申请、审批、个人授权与审计

- 申请人取自可信 `Session`，界面不传用户 ID；候选权限、我的申请、提交三个入口统一校验 `REQUEST_SUBMIT`，提交的校验在写入事务内。账号停用或权限收回后，旧会话的操作会被拒绝。
- 「我的申请」始终按当前会话的申请人过滤；两个同角色账号互相看不到对方记录。
- 重复申请策略：同一账号与同一权限同时最多一条待审批申请，且最多一份有效个人授权。审批事务内先锁定申请行、再锁定账号行，并用当前读校验，覆盖顺序与并发审批。
- 审批通过时在同一事务内条件更新 `PENDING → APPROVED`、写入唯一 `personal_grant`、记录 `REQUEST_APPROVED`；更新行数不为 1 时回滚。拒绝只推进状态并记录 `REQUEST_REJECTED`。
- 授权到期时间按本机时区录入、以 UTC 存储；到期或撤销后只移除个人来源，角色仍授予同一权限时继续有效。撤销记录 `GRANT_REVOKED`。
- 审计查询按操作者、动作、结果和时间范围（左闭右开）组合过滤，最多返回 500 条，不记录密码或连接凭据。
- 已有库升级执行 `sql/migrations/001_request_module.sql`：补充 `REQUEST_SUBMIT` 权限码、角色关联、四个菜单和申请人查询索引。新增行由数据库分配主键，按权限码、角色码、菜单路由查找实际 ID（父级分组按「顶级 + 无路由 + 标签」查找），不覆盖既有记录，可重复执行。
- 暂定假设（待小组统一）：已通过角色或有效个人授权拥有的权限不出现在可申请列表；审批与授权管理共用 `REQUEST_REVIEW`；失败操作暂不写失败审计。

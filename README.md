# 权序

1. 在项目根目录运行 `mvn clean verify`。构建使用 JDK 21。若终端找不到 `mvn`，也可在 IntelliJ IDEA 的 Maven 工具窗口运行 `clean` 和 `verify`，Maven Runner 的 JDK 设为 21。
2. 在 IDE 中打开 `pom.xml`，以项目根目录为运行目录，启动 `com.quanxu.rbac.App`。
3. 要检查 MySQL 8.4 连接，将 `config/db.example.properties` 复制为 `config/db.local.properties`，填入已有的开发库和应用账号，再点窗口中的「检查数据库连接」。主窗口可以在未配置数据库时启动。

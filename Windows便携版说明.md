# Windows 便携版

完整解压压缩包，双击 Quanxu.exe。随包运行环境已包含 Python 和依赖，无需另行安装 Python。

MySQL 8.4 需要提前安装并启动。复制 db.example.ini 为 db.ini，填写地址、端口、数据库名、MySQL 账号和密码。db.ini 和 sql 文件夹放在 exe 同一目录。第一次连接本机空库将自动初始化。已有库保留原账号和数据。

新库演示账号 admin、alice、bob，口令均为 123456。已有库请使用原账号密码。配置错误可在登录窗口点“检查连接 / 初始化”重试。

不要把 db.ini 中的个人密码提交到仓库。此包是 Windows x64 文件夹便携版，exe 与 _internal 文件夹都要保留。

测试入口为 Quanxu.exe --self-test，需要本机 MySQL 8.4 的 mysqld.exe。测试使用随机端口的临时数据库，不读取 db.ini。

"""从当前源码提取章景鸿负责的函数，生成十次阅读笔记。"""
import ast
from pathlib import Path
from textwrap import dedent

base = Path(__file__).resolve().parent
lessons = [
("配置和连接","1 · 大改","database:Database.__init__ Database.connect","为什么能读取密码里的 %？","config 是读配置文件的工具。interpolation=None 让它照原文读百分号。utf-8-sig 能跳过一些编辑器在开头加的隐藏标记 BOM，第一行 [mysql] 就能被认出来。"),
("第一次启动","1 · 拆分","database:Database.initialize Database.acquire_lock Database.select_database Database.has_existing_data Database.import_scripts","第二次启动会覆盖账号吗？","只要库里已有表，就先查十张表名和 users 里有没有人。通过就直接结束，缺表或没人就提示检查。只有本机空库才运行三个脚本。它不会检查每个字段。"),
("一次操作怎样保存","1 · 拆分","database:rows Database.transaction","登录记录写入失败会怎样？","执行 with 里面的代码时发生错误，会跳到 rollback，撤回未提交的修改。登录也不会走到创建身份那一步。MySQL 建表可能自动提交，已建好的表不能靠 rollback 删除。"),
("保存与核对密码","3、4 · 基本没动","passwords:password_hash matches","为什么登录时要取回原来的盐？","盐是保存密码时随机生成的一段数据。同一个密码换一份盐，算出的结果通常就不同。核对时复用原盐，才能比较两次结果。"),
("登录、记住身份、退出","2、8、9 · 大改","authorized:Session Services.login Services.logout","假设查到 (2, 'alice', '校验串', 'ACTIVE')，哪些值会留在会话里？","只有编号 2 和用户名 alice。输错密码会记录 DENIED，并返回 None。窗口收到 None 就留在登录页。退出时清除服务里的身份，原来的对象随即失效。"),
("查出现在能做什么","5 · 基本没动","authorized:get_user_permissions","Alice 和 Bob 同角色，为什么只有 Alice 能进示范入口？","假设角色只给 REQUEST_SUBMIT，Alice 另有有效的 DEMO_ACCESS。两段 SQL 分别查角色和个人，再用 UNION 合并去重。Bob 的编号查不到 Alice 的个人授权。"),
("整理多级菜单","6、7 · 大改","menus:menu_tree flatten","为什么先建树，之后又展开？","窗口要显示「权限验证 → 示范入口」两层。点击时只需查页面名 demo.access 对应的编号，例如 2。没有可见子项的空分类会消失。"),
("打开前重新检查","10、11 · 基本没动","authorized:Services.checked Services.menus","权限刚被撤销，旧按钮还能用吗？","点击时重新查权限。若角色也没有给这项权限，菜单中找不到对应编号，于是拒绝访问。若角色仍给这项权限，仍可打开。"),
("登录页与主菜单","13～17 · 大改","app:App.show_login App.setup App.login App.refresh App.draw_menu App.open","点登录后按什么顺序执行？","App.login 读输入 → 第 5 次的 Services.login 核对账号 → entered 收到身份 → refresh 重新取菜单 → draw_menu 显示。点击页面后再走第 8 次检查。"),
("等待数据库时保持窗口响应","12、18 · 拆分","background:BackgroundTasks.task","输入错误密码和数据库断开有什么区别？","输错密码时，后台正常返回 None，entered 显示登录失败。数据库断开时，future.result() 报错，窗口按错误编号提示检查连接，entered 不执行。")
]
notes = """
config =|创建配置读取工具，密码里的 % 按原样读取
if not config.read|找不到文件或缺少 [mysql] 时，下面会提示补配置
database_config =|取出 [mysql] 下面的所有设置
self.name =|记住项目的数据库名，后面用它选择库
if not re.fullmatch|只接受 1 到 64 个字母、数字或下划线，还要排除下面四个系统库
self.options =|收好连接 MySQL 所需的设置，下次连接时一起传入
port=int|配置读出来是文字，把 3306 转成数字
return mysql.connector|首次建库时只连服务器，普通登录时直接选中项目库
local =|只有这两个本机地址允许自动建库
with self.transaction|在同一条连接上完成下面所有步骤
self.acquire_lock|同一个库一次只允许一个窗口初始化
self.select_database|选中目标库，必要时先创建
if self.has_existing_data|已有数据就直接结束，跳过导入
if not local|远程空库需要事先准备，程序不自动写入
self.import_scripts|本机空库才走到这里
cursor.execute("SELECT GET_LOCK|用库名生成锁名，最多等 5 秒
(lock_result,)|取出 MySQL 返回的唯一一个值
if lock_result|只有 1 表示成功拿到锁
quoted =|用反引号把库名括起来
cursor.execute(f"USE|接下来的 SQL 都在这个库里执行
if e.errno|1049 表示库不存在，其他错误或远程连接都停止建库
cursor.execute(f"CREATE|新建支持中文的数据库
tables =|把 SHOW TABLES 每一行的第一列取出来，得到已有表名
if not required|检查有没有缺表，再尝试取一条用户记录
for file in|依次建表、写入示例数据、补充申请模块
script = (BASE|从程序旁边的 sql 目录读文件
line for line|跳过以两个短横线开头的整行说明
for statement|按随包脚本的行末分号把多条命令分开
cursor.execute(statement)|执行刚拆出的一条命令
cursor.execute(sql, params)|SQL 和实际参数分开传给 MySQL
return cursor.fetchall|把查到的全部记录带回来
with self.connect|connection 负责连接，cursor 负责发送 SQL 并读取结果
connection.autocommit|先不自动保存每一条修改
cursor.execute("SET|其他人还没保存的修改对本次普通查询不可见
yield cursor,|检查通过，后面的业务代码可以使用查询工具、权限和菜单
yield cursor|先执行使用这个工具的那段代码，成功后再回到下一行
connection.commit|正式保存本次修改
connection.rollback|撤回这次尚未保存的修改
salt = salt|新密码用随机的 16 字节，验证时复用旧值
digest =|用密码和盐计算 60 万轮，得到 32 字节校验结果
return "pbkdf2|把算法、次数、盐和结果用 $ 分开，Base64 将字节转为便于存储的文字
algorithm, rounds|按 $ 拆成四段，最后一段稍后随整串一起比较
salt = base64|把第三段文字还原成盐
and hmac|用输入密码重新算一遍，与数据库里的整串比较
return False|保存格式损坏时也不能登录
user_id:|用户表里的编号，用它查询当前权限
username:|窗口上显示的登录名
self.session = None|清除之前的身份，防止继续用旧账号操作
with self.db.transaction|在同一次数据库操作里完成查询和记录
"SELECT id,username|按用户名找账号，返回四列，顺序与下面拆出的四个名字一致
(username.strip()|去掉账号两端空格，把用户名填入 SQL 的 %s
account =|只取一条账号记录，找不到就得到 None
if account is None|没有这个用户名，跳过密码核对
audit(cursor, None|记录登录失败，不能把尝试登录的人当成已验证的用户
user_id, username, saved_password|按查询顺序分别取出编号、名字、密码校验串和状态
if status !=|账号停用或者密码不匹配，任意一项出现都拒绝登录
audit(cursor, user_id, "LOGIN"|记录哪个账号成功登录
self.session = Session|只保存编号和用户名，后续查权限使用这个身份
return self.session|窗口收到这次登录的身份后才进入主菜单
sql =|从用户表出发，最后只取权限码这一列
JOIN user_role|按用户编号找出他有哪些角色
JOIN role_permission|按每个角色编号找它能使用的权限编号
JOIN permission p ON p.id=rp|把权限编号换成程序能识别的权限码
WHERE u.id=%s AND u.status='ACTIVE' AND|只算这个启用账号已经获批的申请
WHERE u.id=|只看正在查询的启用账号
UNION|将上下两份权限合起来，重复的只留一份
SELECT p.code|接下来查单独授予这个人的权限
JOIN permission_request|用申请人编号找本人的申请
JOIN personal_grant|用申请编号找到实际发出的授权
JOIN permission p ON p.id=r.|读取申请对应的权限码
AND g.revoked|还没撤销，而且已到生效时间
AND (g.expires|没有截止时间或还没到期才有效
for (code,)|两个 %s 都填当前用户编号，每行只有一个权限码
user_permissions.add|把这一项放入用户能做的事情清单
children =|按父菜单编号分组，顶层的父编号为 None
FROM menu m|保留没有单独权限的分类，按显示顺序排列
children.setdefault|把本条菜单放到所属分类下，第一次遇见这个分类就建空列表
for menu_id, label, route, code|只看当前分类的直接下级
if code and|缺少该菜单要求的权限，连同下级一起跳过
child_menus =|再用同一个函数检查下级，直到没有下一层
if route and|页面名必须存在，数据库和程序规定的权限也要相同
if route or|保留可打开的页面和还有内容的分类
return build|先从最上面一层开始
pages[route]|例如把 demo.access 与菜单编号 2 对应起来
pages.update|把更深层页面的编号也加入对照表
if not session or|退出前保存的身份即使编号相同也不能再使用
user_id = session|从当前登录身份中取出用户编号
cursor, "SELECT id FROM users|确认账号仍启用，操作完成前锁住这条用户记录
user_permissions = get|重新查当前权限，避免沿用上次显示的结果
visible_menus =|按刚查出的权限重新筛选菜单
menu_id =|在可见菜单中找目标页面，找不到会得到 None
if menu_id is|页面不可见或缺少规定权限时拒绝访问
if opening|只有打开页面才写访问记录，刷新列表时跳过
audit(cursor, user_id, "MENU|记录用户编号、打开菜单的动作和菜单编号
with self.checked|只刷新导航时不指定目标页面，取回最新权限和菜单
self.reset()|移除上一个界面的控件
self.service.logout|让服务忘记上一个用户
self.password.bind|按回车和点击登录按钮效果相同
self.setup()|登录框显示后开始准备数据库
db.initialize|执行第 2 次的数据库检查
return Manager|检查成功后才创建处理登录等操作的对象
self.task(prepare|先在后台准备，再由 ready 告诉窗口可以登录
if self.busy|上次操作还没结束，忽略这次重复点击
if not self.service|连接还没准备好就先不查账号
username, password =|先把两个输入框的文字取出来
self.password.delete|清空屏幕上的密码框，刚取出的密码仍能用于本次核对
if not session|核对失败，停留在登录页
self.session = session|窗口记住服务返回的同一个身份
self.refresh()|登录成功后开始加载菜单
self.task(partial(self.service.login|把用户名和密码交给后台核对，结果交给 entered
self.task(partial(self.service.menus|取得最新菜单后交给 draw_menu 显示
codes, tree|分别拿到权限码和可见菜单
menu.add_cascade|创建能展开的分类
fill(child|把下级菜单放进刚创建的分类
menu.add_command|记住这一项对应的页面名，等点击时再打开
button.configure|让这个按钮展开对应的下拉菜单
partial(self.service.page|点击后先检查权限并读取数据
partial(self.render|读取成功才显示对应页面
future =|把慢操作交给后台，future 用来查看进度和结果
if not future|还没结束就先让窗口响应其他事件
self.root.after|约 25 毫秒后再看一次，不会重新执行查询
self.busy = False|允许开始下一项任务
done(future.result|取结果交给窗口，出错就跳到下面对应的提示
self.error(msg)|根据 MySQL 错误编号显示对应中文提示
poll()|第一次检查后台任务是否完成
"""
rules = [line.split("|",1) for line in notes.strip().splitlines()]

def extract(file, name):
    source = (base / (file + ".py")).read_text(encoding="utf-8")
    node = ast.parse(source)
    for part in name.split("."):
        node = next(item for item in node.body if getattr(item,"name",None)==part)
    first = min([node.lineno] + [d.lineno for d in node.decorator_list])
    lines = dedent("\n".join(source.splitlines()[first-1:node.end_lineno])).splitlines()
    inside = False
    for line in lines:
        if line.count('"""') % 2:
            inside = not inside
        for prefix, meaning in rules:
            if line.strip().startswith(prefix):
                if name == "Database.has_existing_data" and prefix == "return False":
                    meaning = "库中没有表，回到 initialize 判断是否允许导入"
                line += ("  -- " if inside else "  # ") + meaning
                break
        yield line

out = ["# 章景鸿 · 权序 Python 学习笔记 · 2.1", "",
"只讲我负责的数据库准备、登录、权限判断和窗口衔接。代码取自当前版本，方法按阅读顺序摘录。", "",
"第一次读可以从第 5 次登录开始。看懂用户是谁，再读第 6～8 次，理解他能做什么。", "",
"窗口负责收集输入和显示结果。服务负责判断能否操作。数据库负责保存和查询记录。partial 会先记住函数和参数，等点击按钮或后台开始工作时才执行。", ""]
for i,(title,*_) in enumerate(lessons,1):
    out.append(f"- [第 {i} 次 · {title}](#part-{i})")
for i,(title,old,selection,question,answer) in enumerate(lessons,1):
    file,names = selection.split(":")
    out.extend(["",f'<a id="part-{i}"></a>',f"## 第 {i} 次 · {title}","",f"对应原 18 次笔记中的第 {old}。源码在 `{file}.py`。","",f"**带着问题读**　{question}",""])
    for name in names.split():
        out.extend([f"### {name}","","~~~python",*extract(file,name),"~~~",""])
    out.append("**核对答案**　"+answer)
(base/"章景鸿负责部分学习笔记.md").write_text("\n".join(out)+"\n",encoding="utf-8")

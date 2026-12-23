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

# 负责人 章景鸿（个人文档工具）。按最新分工标注。
def extract(file, name):
    source = (base / (file + ".py")).read_text(encoding="utf-8")
    node = ast.parse(source)
    for part in name.split("."):
        node = next(item for item in node.body if getattr(item,"name",None)==part)
    first = min([node.lineno] + [d.lineno for d in node.decorator_list])
    lines = dedent("\n".join(source.splitlines()[first-1:node.end_lineno])).splitlines()
    if name == "Manager.page":
        # 只摘录本人文件分支，省略其他业务页面的查询。
        lines = lines[:next(i for i,line in enumerate(lines) if "query = LIST" in line)]
        start = next(i for i,line in enumerate(lines) if "if key == DEMO" in line)
        end = next(i for i,line in enumerate(lines) if 'if key == "files.read"' in line)
        lines = lines[:start] + lines[end:]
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

lessons.extend([
("安装文件权限与菜单","无 · 新加的","database:Database.prepare_files","为什么每次启动不会重新分配权限？","菜单 files.read 已存在就直接结束。首次安装补 FILE_READ、FILE_WRITE 和管理员权限关联，普通用户仍需角色分配或个人授权。这个检查仅以菜单是否存在判断，不能修复被手动破坏的安装。"),
("打开与保存文件前检查","无 · 新加的","management:Manager.page Manager.save_notice","只读用户能否绕过按钮直接保存？","page 中 files.read 分支通过统一检查后读取文件。save_notice 再次检查当前身份、查看权限和 FILE_WRITE。隐藏保存按钮只是界面效果，真正阻止修改的是服务中的检查。page 还包含其他人的页面数据代码，本节只读 files.read 分支。"),
("读取与替换公告","无 · 新加的","file_demo:notice_path read_notice write_notice","为什么保存时要带上原文？","原文用于发现打开后其他人已经改过文件的情况。内容不同就拒绝覆盖。但这不是文件锁，两个窗口恰好同时检查仍可能相互覆盖。先写临时文件再替换，能减少写到一半留下半份公告的风险。"),
("文件窗口怎样衔接","无 · 新加的","app:App.draw_notice","撤销修改权限时为什么旧编辑框仍可输入？","界面记录的是上次打开时的权限。用户点击保存，服务会重新查询权限并拒绝。重新读取后，界面才变为只读。")
])
rules = [
("if rows(cursor, \"SELECT id FROM menu", "已安装文件菜单时跳过，保留管理员后续的权限分配"),
("if \"FILE_WRITE\" not in", "每次保存重新核对修改权限，缺少就拒绝"),
("write_notice(original", "核对文件是否变化，再把输入内容写入公告"),
("target = BASE", "固定操作程序目录下的公告，不接受界面传入任意路径"),
("if target.resolve()", "拒绝路径指向别处或具有多个硬链接的文件，文件不存在时也会报错"),
("return notice_path()", "找到固定公告并读取文字，兼容 UTF-8 开头的 BOM"),
("if read_notice()", "当前磁盘内容与打开时不同就停止，提醒用户重读"),
("with NamedTemporaryFile", "先在同目录建立临时文件，退出 with 时关闭它"),
("temp.write", "把新内容先完整写入临时文件"),
("Path(temp.name).replace", "用完整的新文件替换原公告"),
("Path(temp.name).unlink", "如果替换失败仍有临时文件，就清理它"),
("editor.insert", "将查询得到的公告放进文本框"),
("editor.configure(state", "只读账号不能在文本框里输入"),
("content = editor.get", "取出输入的全部文字，跳过 Tk 自动附加的最后一个换行"),
("self.task(partial(self.service.save_notice", "后台重新检查权限并保存，成功后运行 saved 重读公告"),
('if key == "files.read"', "下面这个分支对应自己的文件页面，其他分支属于其他业务"),
("content = read_notice", "权限检查通过后才读取公告"),
("return content,", "把公告内容和是否可修改两个结果交给窗口"),
] + rules
# 个人范围内的界面语句按实际作用解释。
rules = [
("self.filters = ()", "清除上次审计页面的筛选条件，避免换用户后沿用"),
("box = ttk.Frame", "建立放置账号框、密码框和按钮的区域"),
("box.pack", "让登录区域在窗口空余位置居中"),
("self.user = ttk.Entry", "创建账号输入框，后面通过 get 取出文字"),
("self.password = ttk.Entry", "创建密码框，用星号遮住显示内容"),
("self.user.focus_set", "让光标起初位于账号框"),
('ttk.Button(box, text="登录"', "按钮点击时调用本窗口的 login"),
('ttk.Button(box, text="检查连接', "按钮调用孔国涛维护的 setup 重新准备数据库"),
("if self.session:", "回登录页前如果仍有登录身份，就先通知服务退出"),
("self.button(top,", "建立退出或刷新按钮，并绑定对应的方法"),
("self.nav = ttk.Frame", "建立上方菜单区域"),
("self.content = ttk.Frame", "建立显示具体业务页面的区域"),
("for _, label, route, child_menus", "取显示文字、页面名和下级菜单，当前显示过程不使用编号"),
("child = tk.Menu", "创建当前分类的下拉菜单容器"),
("fill(menu, child_menus)", "把这个分类下的可见项目填进下拉菜单"),
("if child_menus:", "还有可见下级时，创建可展开的分类"),
("if route:", "当前项有页面名时，建立可以点击打开页面的项目"),
("return None", "这次登录没有通过，把 None 交给界面处理"),
] + rules
# 新分工下，个人笔记只保留登录、会话、权限、菜单和窗口衔接。
lessons = [
("登录与退出","2、8、9 · 保留","authorized:Session Services.login Services.logout","登录成功后记住什么？","保存用户编号和用户名。查不到账号、账号停用或密码不匹配就返回 None。密码算法和数据库事务由孔国涛维护，我调用这些工具。"),
("登录界面","14、15 · 保留","app:App.show_login App.login","输错密码会进入主界面吗？","不会。后台返回 None 时显示失败，只有拿到 Session 才执行 refresh。后台任务工具由肖航维护。"),
("显示已筛选的菜单","16、17、18 · 保留界面部分","app:App.refresh App.draw_menu App.open","我需要自己计算用户权限吗？","孔国涛计算有效权限，肖航筛选菜单并维护访问检查。我接收菜单树并显示，点击页面时调用统一服务。递归显示只需理解当前分类和下级菜单。")
]
out = ["# 章景鸿 · 权序 Python 学习笔记 · 2.2", "",
"按最新分工，只讲我保留的登录、会话、退出和菜单显示。数据库、密码工具、权限 SQL 由孔国涛负责，菜单筛选、统一检查、后台任务和文件读写由肖航负责。代码取自当前版本，方法按阅读顺序摘录。文件操作在应用内检查权限，文件资源管理器按 Windows 自身权限访问。", "",
"按四次阅读理解登录、菜单显示、错误提示和选中记录。复杂工具只需理解输入输出。", "",
"窗口负责收集输入和显示结果。服务负责判断能否操作。数据库负责保存和查询记录。partial 会先记住函数和参数，等点击按钮或后台开始工作时才执行。", ""]
out += """
## 项目树与最新分工

本表表示后续维护、学习与答辩责任。历史提交作者保持原记录。

```text
python版/
├── authorized.py          【章景鸿、孔国涛、肖航】依次负责登录会话、权限 SQL、checked 与 menus
├── menus.py               【肖航】菜单筛选、页面与权限对应
├── passwords.py           【孔国涛】密码计算与核对工具，章景鸿调用
├── database.py            【孔国涛】连接、事务、初始化、安装文件权限
├── db.example.ini         【孔国涛】数据库配置模板
├── update_demo_accounts.py【孔国涛】演示账号维护
├── management.py          【孔国涛、肖航】管理业务，以及文件和申请审计分支
├── approval.py            【肖航】申请、审批、撤销
├── audit.py               【肖航】日志接口
├── file_demo.py           【肖航】文件读取、路径检查和保存
├── app.py                 【章景鸿、孔国涛、肖航】登录菜单、管理、申请审计文件界面
├── queries.py             【孔国涛、肖航】管理列表与申请审计列表
├── dialogs.py             【孔国涛、肖航】各自业务的输入表单与多选窗口
├── background.py          【肖航】后台任务
├── core.py                【章景鸿、孔国涛、肖航】修改各自接口对应的兼容导入
├── test_isolated.py       【章景鸿、孔国涛、肖航】各自维护所属业务测试
├── requirements.txt       【章景鸿、孔国涛、肖航】新增依赖者更新，章景鸿审核
├── .gitignore             【章景鸿、孔国涛、肖航】新增本地文件者补充，章景鸿审核
├── db.ini                 【各自本机】数据库连接信息
├── 示例文件夹/
│   └── 公告.txt           【肖航】读写演示资源
└── sql/                   【孔国涛、肖航】孔国涛协调基础表和初始数据，肖航负责申请授权审计脚本
```

| 负责人 | app.py 与共同服务文件内的范围 |
|---|---|
| 章景鸿 | show_login、login、refresh、draw_menu、open 及登录后的身份衔接 |
| 孔国涛 | setup，用户角色权限管理界面，management.py 的 save、delete、assign、relation、guard 和对应列表 |
| 肖航 | draw_notice、render 文件分支、save_notice、page 文件分支，以及申请、审批、撤销和审计界面 |
| 章景鸿、孔国涛、肖航 | 公共布局和控件按所改业务配合联调，后台任务实现由肖航维护 |

孔国涛接手数据库连接、初始化、事务、密码工具和 get_user_permissions 多表查询。肖航接手 menu_tree、flatten、checked、menus、background.py 和文件读写。章景鸿保留 Services.login、logout、Session 及登录和菜单显示界面，继续审核合并。集成和测试由三人共同完成。

## 新增的界面分工

缩减后的新增分工为章景鸿仅负责 app.py 的 error、reset、selected、change 四个方法。button、draw_toolbar、draw_table 及其内部函数，以及 dialogs.py 的 Form、Picker 全部方法，由孔国涛和肖航按各自管理、申请审计业务维护。

## 分次阅读目录
""".strip().splitlines() + [""]
lessons.append(("错误提示与列表操作","新增接手","app:App.error App.reset App.selected App.change","没选记录会怎样？","selected 读取选中记录，没选时提示。error 显示错误，reset 清理旧控件，change 在操作成功后刷新页面。"))
for i,(title,*_) in enumerate(lessons,1):
    out.append(f"- [第 {i} 次 · {title}](#part-{i})")
for i,(title,old,selection,question,answer) in enumerate(lessons,1):
    file,names = selection.split(":")
    out.extend(["",f'<a id="part-{i}"></a>',f"## 第 {i} 次 · {title}","",f"对应原 18 次笔记中的第 {old}。源码在 `{file}.py`。","",f"**带着问题读**　{question}",""])
    for name in names.split():
        out.extend([f"### {name}","","~~~python",*extract(file,name),"~~~",""])
    out.append("**核对答案**　"+answer)
out.extend("""

## 用一次实际登录串起来

假设账号框输入 alice，密码框输入 123456。

| 步骤 | 数据或结果 | 对应代码 |
|---|---|---|
| 1 | 从两个框取出文字 | App.login |
| 2 | 后台查询账号，可能得到 (2, 'alice', '校验串', 'ACTIVE') | Services.login |
| 3 | 将四列分别放进 user_id、username、saved_password、status | 元组拆分 |
| 4 | 账号启用且 matches 返回 True | 登录条件通过 |
| 5 | 写成功日志并创建 Session(2, 'alice') | 服务记住身份 |
| 6 | entered 收到同一个 Session | 窗口记住身份 |
| 7 | refresh 请求当前菜单，draw_menu 显示结果 | 菜单界面 |
| 8 | 点击某项，把页面名和身份交给服务 | App.open |
| 9 | 退出时服务和窗口都设为 None | logout、show_login |

密码错误时第 4 步不能通过，返回 None。entered 显示错误，本次不会执行 refresh。

## 我调用的接口

| 接口 | 我传入什么 | 收到什么或产生什么结果 | 实现负责人 |
|---|---|---|---|
| transaction | 通过 with 使用 | 取得查询工具，结束时保存或撤回 | 孔国涛 |
| matches | 输入密码、保存的校验串 | True 或 False | 孔国涛 |
| audit | 操作者、动作、对象和结果 | 写日志 | 肖航 |
| task | 要执行的函数、完成后处理函数 | 把成功结果交给完成函数，出错时提示 | 肖航 |
| menus | 当前 Session | 权限码集合、已筛选菜单树 | 肖航，权限查询由孔国涛提供 |
| page | Session、页面名、筛选条件、是否记录打开 | 通过检查后返回页面数据 | 相应业务负责人 |

## 菜单显示例子

假设服务返回一条顶层分类，结构为 (1, '权限验证', None, [(2, '示范入口', 'demo.access', [])])。

顶层项目没有页面名，但有一个孩子，因此创建下拉分类。孩子的页面名是 demo.access，下级列表为空，因此创建点击项。partial(self.open, route) 在创建点击项时记住该页面名，点击时再调用 open。

这里的循环负责把已筛选的数据变成界面。哪些用户能得到这条数据由另外两位维护的权限与菜单服务决定。

## 四次阅读后的自查

1. 为什么有 App.login 和 Services.login 两个同名方法？前者取输入并处理界面，后者核对账号并返回身份。
2. 为什么有两处 self.session？一个属于窗口对象，一个属于服务对象。成功登录时它们引用同一个 Session，退出要分别清除。
3. frozen=True 有什么作用？创建 Session 后不能直接重新赋值它的字段，但它本身不完成数据库权限检查。
4. 开页面一定成功吗？服务仍可能因权限变化或数据库错误拒绝，成功取得数据后才显示页面。
5. 源码行尾注释会改变程序吗？本笔记的代码是阅读摘录，实际运行使用 .py 文件。

## 第四次的调用例子

error 会把错误文字写入状态栏并弹出提示。reset 遍历旧页面的控件并销毁，让下一页重新布置内容。

selected 先从表格取出选中项目的界面编号，再用 self.records 查回对应的数据库记录。例如界面编号是 I003，records['I003'] 保存 (2, 'alice', 'ACTIVE')，方法返回整行记录，业务调用者再取用户编号 2。

没有选中时抛出 ValueError，外面的按钮工具捕获后调用 error 显示中文提示。selected 本身不执行数据库查询。

change 接收页面名 key 和一个待执行的工作 work。task 在后台运行 work，成功后把结果传入 lambda 的下划线参数。这里不使用保存结果，只调用 open(key, False) 重新查询并显示页面。False 表示刷新时不重复记录打开页面的日志。

这些方法都是界面协助代码。表格数据如何查询、实际怎样保存或删除，由调用的业务服务负责。
""".strip().splitlines())
(base/"章景鸿负责部分学习笔记.md").write_text("\n".join(out)+"\n",encoding="utf-8")

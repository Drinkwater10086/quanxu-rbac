"""根据当前源码生成个人分块学习笔记。"""
import ast
from pathlib import Path

base=Path(__file__).resolve().parent
plan=[
('core.py','Database','连接、事务和初始化','db.ini 决定连接目标。transaction 统一提交回滚。initialize 的锁持有到连接关闭，已有库不重复导入。'),
('core.py','Session','保存登录身份','不可变对象保存编号和用户名，checked 还会检查是否仍是当前会话。'),
('core.py','password_hash','密码存储','保存算法参数、随机盐和计算结果，用于后续核对。'),
('core.py','matches','密码核对','使用原盐重新计算并比较，不需要恢复明文。'),
('core.py','permissions','查询有效权限','上半段查询角色，下半段查询有效个人授权，UNION 合并去重。'),
('core.py','menu_tree','按权限生成菜单树','先按父编号分组，再递归筛选。无入口且没有可见子项的分类被隐藏。'),
('core.py','flatten','查找可访问路由','将嵌套树展开成页面标识和菜单编号，供 checked 查找。'),
('core.py','Services.login','登录认证','启用且密码正确才创建 Session，成功失败都记录日志。'),
('core.py','Services.logout','结束会话','服务和窗口都清除会话，旧对象不能再用于操作。'),
('core.py','Services.checked','统一检查与审计','业务入口都经过检查。账号、当前权限、菜单绑定必须符合要求。成功打开记录 MENU_OPEN。'),
('core.py','Services.menus','获取当前菜单','刷新重新读取权限，界面不会永久缓存授权。'),
('app.py','App.task','后台执行和界面响应','工作线程运行数据库代码，after 在界面线程轮询完成结果。'),
('app.py','App.setup','启动初始化','连接成功才创建 Manager 并允许登录。'),
('app.py','App.login','收集登录输入','提交后立即清空密码框，成功保存会话并刷新菜单。'),
('app.py','App.show_login','登录和退出界面','已有会话先退出，重新准备登录输入框。'),
('app.py','App.refresh','刷新菜单界面','重新取得服务返回的菜单树和权限集合。'),
('app.py','App.draw_menu','树形菜单显示','父节点生成分类，下级路由绑定打开回调。'),
('app.py','App.open','打开页面前检查','业务服务检查访问资格并记录成功访问，然后才渲染页面。'),
]
def comment(t):
    if 'cursor' in t and 'with ' in t:return '连接和查询资源在退出代码块时自动关闭。'
    if 'GET_LOCK' in t:return '申请同库初始化锁，防止两个窗口同时建表。'
    if 'rollback' in t:return '任一步失败，撤销这笔事务内的数据修改。'
    if '.commit' in t:return '业务和审计全部成功后一起提交。'
    if 'FOR UPDATE' in t:return '锁定检查的用户记录，事务结束释放。'
    if 'yield ' in t:return '把已检查的连接和结果交给具体业务，返回后提交。'
    if 'raise ' in t:return '拒绝当前情况，交给窗口显示原因；事务会回滚。'
    if 'audit(' in t:return '写入与本次操作对应的审计记录。'
    if 'return ' in t:return '向调用方交回本行计算结果。'
    if 'submit(work)' in t:return '交给后台执行，保持窗口响应。'
    if '.after(' in t:return '稍后在界面线程继续检查任务结果。'
    if 'self.session = None' in t:return '清除当前登录身份。'
    if 'execute(' in t:return '发送参数化 SQL，数据值单独传递。'
    if 'rows(' in t:return '查询数据库，读取本次业务需要的数据。'
    if 'if ' in t:return '按本行条件选择处理分支。'
    if 'self.' in t:return '使用当前对象保存的依赖或更新当前界面状态。'
    return None
out=['# 章景鸿 · Python 分块学习笔记','',
     '只覆盖连接初始化、登录、会话、有效权限、菜单、统一检查、后台执行及界面衔接。申请审批等业务不属于本笔记范围。代码来自当前文件，阅读副本中的注释不修改程序。','',
     '每次只读一节。先看职责，再读代码。注释重点说明数据处理和业务作用，基础语法可略读。','']
for i,(_,_,title,_) in enumerate(plan,1):
    out.append(f'- [第 {i} 次 · {title}](#part-{i})')
for i,(file,name,title,why) in enumerate(plan,1):
    text=(base/file).read_text(encoding='utf-8')
    tree=ast.parse(text)
    nodes=tree.body
    node=None
    for bit in name.split('.'):
        node=next(n for n in nodes if getattr(n,'name',None)==bit)
        nodes=getattr(node,'body',[])
    first=min([node.lineno]+[d.lineno for d in getattr(node,'decorator_list',[])])
    lines=text.splitlines()[first-1:node.end_lineno]
    out += ['',f'<a id="part-{i}"></a>',f'## 第 {i} 次 · {title}','',why,'',f'源码 {file} 中的 {name}。','', '~~~python']
    inside=False
    for line in lines:
        t=line.strip()
        if '"""' in t:
            inside=not inside if t.count('"""')==1 else inside
            out.append(line)
            continue
        note=comment(t) if t and not inside and not t.startswith(('#','def ','class ','@')) else None
        out.append(line+('  # '+note if note and '#' not in line else ''))
    out+=['~~~','','**读完核对** '+why]
out += ['', '## 贯穿实验','',
        'Alice 和 Bob 初始只有角色提供的申请权限。Alice 获批后，permissions 的个人路径多出 DEMO_ACCESS，menu_tree 保留示范入口。撤销后点击旧菜单，checked 重新查询并拒绝。若角色仍提供同项权限，则用户依然有资格。','',
        '菜单定义的 label 给用户看，route 选择页面，权限码判断资格。菜单显示和实际业务调用都检查当前权限。后台线程只做工作，窗口更新交给主线程。']
(base/'章景鸿负责部分学习笔记.md').write_text('\n'.join(out),encoding='utf-8')

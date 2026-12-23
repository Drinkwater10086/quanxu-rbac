"""权序桌面应用。窗口只负责收集输入和展示结果。"""

import tkinter as tk
from functools import partial
from background import BackgroundTasks
from dialogs import Form, Picker
from tkinter import ttk, messagebox, simpledialog
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime

from database import Database
from menus import ROUTES, USERS, ROLES, ASSIGN, PERMISSIONS, REQUESTS, REVIEW, GRANTS, AUDIT, DEMO

from management import Manager, LIST, GROUP


# 负责人 肖航。按最新分工标注。
def date(text):
    if not text.strip():
        return None
    try:
        return datetime.strptime(text.strip(), "%Y-%m-%d %H:%M:%S")
    except ValueError:
        raise ValueError("时间格式应为 2026-12-31 18:00:00（UTC）")


# 负责人 章景鸿、孔国涛、肖航（公共界面衔接）。按最新分工标注。
class App(BackgroundTasks):
    # 负责人 章景鸿、孔国涛、肖航（公共界面衔接）。按最新分工标注。
    def __init__(self, db=None):
        self.root = tk.Tk()
        self.root.title("权序 · 用户角色权限管理系统")
        self.root.geometry("1060x650")
        self.root.minsize(850, 500)
        self.pool = ThreadPoolExecutor(max_workers=1)
        self.busy = False
        self.session = None
        self.db = db
        self.status = tk.StringVar()
        ttk.Label(self.root, textvariable=self.status, padding=9).pack(side="bottom", fill="x")
        self.body = ttk.Frame(self.root, padding=16)
        self.body.pack(fill="both", expand=True)
        self.show_login()

    # 负责人 章景鸿、孔国涛、肖航（公共界面衔接）。按最新分工标注。
    def error(self, msg):
        self.status.set(msg)
        messagebox.showerror("操作未完成", msg, parent=self.root)

    # 负责人 章景鸿、孔国涛、肖航（公共界面衔接）。按最新分工标注。
    def reset(self):
        for widget in self.body.winfo_children():
            widget.destroy()

    # 负责人 章景鸿、孔国涛、肖航（公共界面衔接）。按最新分工标注。
    def button(self, parent, text, command):
        # 负责人 章景鸿、孔国涛、肖航（公共界面衔接）。按最新分工标注。
        def call():
            if self.busy:
                return
            try:
                command()
            except ValueError as e:
                self.error(str(e))

        b = ttk.Button(parent, text=text, command=call)
        b.pack(side="left", padx=3)
        return b

    # 负责人 章景鸿。按最新分工标注。
    def show_login(self):
        self.reset()
        self.filters = ()
        if self.session:
            self.service.logout()
        self.session = None
        box = ttk.Frame(self.body)
        box.pack(expand=True)
        ttk.Label(box, text="权序   /   登录", font=("微软雅黑", 20, "bold")).pack(pady=20)
        self.user = ttk.Entry(box, width=34)
        self.password = ttk.Entry(box, width=34, show="*")
        for label, w in [("账号", self.user), ("密码", self.password)]:
            ttk.Label(box, text=label).pack(anchor="w")
            w.pack(pady=6, ipady=4)
        self.user.focus_set()
        self.password.bind("<Return>", self.login)
        ttk.Button(box, text="登录", command=self.login).pack(fill="x", pady=10)
        ttk.Button(box, text="检查连接 / 初始化", command=self.setup).pack(fill="x")
        self.setup()

    # 负责人 孔国涛。按最新分工标注。
    def setup(self):
        # 负责人 孔国涛。按最新分工标注。
        def prepare():
            db = self.db or Database()
            db.initialize()
            return Manager(db)

        # 负责人 孔国涛。按最新分工标注。
        def ready(service):
            self.service = service
            self.status.set("数据库就绪，请输入系统账号")

        self.service = None
        self.task(prepare, ready)

    # 负责人 章景鸿。按最新分工标注。
    def login(self, event=None):
        if self.busy:
            return
        if not self.service:
            return self.error("请先检查连接并完成初始化")
        username, password = self.user.get(), self.password.get()
        self.password.delete(0, "end")

        # 负责人 章景鸿。按最新分工标注。
        def entered(session):
            if not session:
                return self.error("账号、密码或账号状态不正确")
            self.session = session
            self.refresh()

        self.task(partial(self.service.login, username, password), entered)

    # 负责人 章景鸿。按最新分工标注。
    def refresh(self):
        self.reset()
        top = ttk.Frame(self.body)
        top.pack(fill="x")
        ttk.Label(top, text="权序   /   " + self.session.username, font=("微软雅黑", 14)).pack(
            side="left", padx=10
        )
        self.button(top, "退出登录", self.show_login)
        self.button(top, "刷新菜单", self.refresh)
        self.nav = ttk.Frame(self.body, padding=(0, 12))
        self.nav.pack(fill="x")
        self.content = ttk.Frame(self.body)
        self.content.pack(fill="both", expand=True)
        self.task(partial(self.service.menus, self.session), self.draw_menu)

    # 负责人 章景鸿。按最新分工标注。
    def draw_menu(self, result):
        codes, tree = result

        # 负责人 章景鸿。按最新分工标注。
        def fill(menu, nodes):
            for _, label, route, child_menus in nodes:
                if child_menus:
                    child = tk.Menu(menu, tearoff=False)
                    menu.add_cascade(label=label, menu=child)
                    fill(child, child_menus)
                if route:
                    menu.add_command(label=label, command=partial(self.open, route))

        for _, label, route, child_menus in tree:
            if child_menus:
                button = ttk.Menubutton(self.nav, text=label + " ▾")
                menu = tk.Menu(button, tearoff=False)
                button.configure(menu=menu)
                fill(menu, child_menus)
                button.pack(side="left", padx=4)
            if route:
                self.button(self.nav, label, partial(self.open, route))
        ttk.Label(
            self.content,
            text="请从上方菜单选择功能" if tree else "当前没有可用菜单",
            font=("微软雅黑", 16),
        ).pack(pady=50)
        ttk.Label(self.content, text="有效权限  " + ", ".join(sorted(codes)), wraplength=750).pack()

    # 负责人 章景鸿。按最新分工标注。
    def open(self, key, opening=True):
        self.task(
            partial(self.service.page, self.session, key, self.filters, opening),
            partial(self.render, key),
        )

    # 负责人 章景鸿、孔国涛、肖航（公共界面衔接）。按最新分工标注。
    def render(self, key, data):
        for w in self.content.winfo_children():
            w.destroy()
        if key == "files.read":
            self.draw_notice(*data)
            return
        if key == DEMO:
            ttk.Label(
                self.content, text=f"{self.session.username} 已通过权限校验", font=("微软雅黑", 20)
            ).pack(pady=60)
            return
        self.draw_toolbar(key)
        self.draw_table(key, data)

    # 负责人 肖航。按最新分工标注。
    def draw_notice(self, original, writable):
        mode = "可编辑" if writable else "只读"
        ttk.Label(self.content, text=f"示例文件夹 / 公告.txt    ·    {mode}").pack(anchor="w")
        editor = tk.Text(self.content, height=12, wrap="word", font=("微软雅黑", 12))
        editor.pack(fill="both", expand=True, pady=10)
        editor.insert("1.0", original)
        if not writable:
            editor.configure(state="disabled")

        # 负责人 肖航。按最新分工标注。
        def save():
            content = editor.get("1.0", "end-1c")
            self.task(partial(self.service.save_notice, self.session, original, content), saved)

        # 负责人 肖航。按最新分工标注。
        def saved(_):
            self.open("files.read", False)

        bar = ttk.Frame(self.content)
        bar.pack(fill="x")
        if writable:
            self.button(bar, "保存公告", save)
        self.button(bar, "重新读取", partial(self.open, "files.read", False))

    # 负责人 孔国涛、肖航（按管理、申请审计及文件业务分支）。按最新分工标注。
    def draw_toolbar(self, key):
        bar = ttk.Frame(self.content)
        bar.pack(fill="x", pady=8)
        ttk.Label(
            bar,
            text={
                USERS: "用户管理",
                ASSIGN: "角色分配",
                ROLES: "角色与权限",
                PERMISSIONS: "权限项",
                GROUP: "权限组",
                REQUESTS: "我的申请",
                REVIEW: "权限审批",
                GRANTS: "个人授权",
                AUDIT: "操作审计",
            }[key],
            font=("微软雅黑", 13),
        ).pack(side="left", padx=8)
        self.button(bar, "刷新", partial(self.open, key, False))
        if key in (USERS, ROLES, PERMISSIONS, GROUP):
            self.button(bar, "新增", partial(self.edit, key))
            self.button(bar, "编辑", lambda: self.edit(key, self.selected()))
            self.button(bar, "删除", partial(self.remove, key))
        if key in (PERMISSIONS, GROUP):
            self.button(
                bar,
                "切换到权限组" if key == PERMISSIONS else "切换到权限项",
                partial(self.open, GROUP if key == PERMISSIONS else PERMISSIONS),
            )
        if key in (ASSIGN, ROLES):
            self.button(bar, "分配角色" if key == ASSIGN else "配置权限", partial(self.assign, key))
        if key == REQUESTS:
            self.button(bar, "提交申请", partial(self.edit, REQUESTS))
        if key == REVIEW:
            self.button(bar, "通过", partial(self.review, True))
            self.button(bar, "拒绝", partial(self.review, False))
        if key == GRANTS:
            self.button(bar, "撤销授权", self.revoke)
        if key == AUDIT:
            self.button(bar, "筛选", self.filter)
            self.button(bar, "清空条件", partial(self.filter, True))
            ttk.Label(bar, text="最多显示最近 200 条").pack(side="right")

    # 负责人 孔国涛、肖航（按管理、申请审计及文件业务分支）。按最新分工标注。
    def draw_table(self, key, data):
        search = tk.StringVar()
        field = ttk.Entry(self.content, textvariable=search)
        ttk.Label(self.content, text="在当前列表中搜索").pack(anchor="w")
        field.pack(fill="x", pady=4)
        box = ttk.Frame(self.content)
        box.pack(fill="both", expand=True)
        headings = LIST[key][0].split()
        table = self.table = ttk.Treeview(box, columns=headings, show="headings", selectmode="browse")
        for h in headings:
            table.heading(h, text=h)
            table.column(h, width=65 if h == "编号" else 175)
        for axis in "xy":
            scroll = ttk.Scrollbar(
                box,
                orient="horizontal" if axis == "x" else "vertical",
                command=getattr(table, axis + "view"),
            )
            scroll.pack(side="bottom" if axis == "x" else "right", fill=axis)
            table.configure(**{axis + "scrollcommand": scroll.set})
        table.pack(fill="both", expand=True)

        # 负责人 孔国涛、肖航（按管理、申请审计及文件业务分支）。按最新分工标注。
        def populate(*_):
            table.delete(*table.get_children())
            self.records = {}
            for row in data:
                if search.get().casefold() in " ".join(map(str, row)).casefold():
                    iid = table.insert("", "end", values=["" if v is None else v for v in row])
                    self.records[iid] = row
            self.status.set(f"共 {len(self.records)} 条 · 操作前请选中一行")

        search.trace_add("write", populate)
        populate()

    # 负责人 孔国涛、肖航（按管理、申请审计及文件业务分支）。按最新分工标注。
    def selected(self):
        selection = self.table.selection()
        if not selection:
            raise ValueError("请先选择一条记录")
        return self.records[selection[0]]

    # 负责人 孔国涛、肖航（按管理、申请审计及文件业务分支）。按最新分工标注。
    def change(self, key, work):
        self.task(work, lambda _: self.open(key, False))

    # 负责人 孔国涛、肖航（按管理、申请审计及文件业务分支）。按最新分工标注。
    def edit(self, key, row=None):
        record_id = row[0] if row else None

        # 负责人 孔国涛、肖航（按管理、申请审计及文件业务分支）。按最新分工标注。
        def show(result):
            options, selected = result
            labels = {f"{i} · {name}": i for i, name in options}
            if key in (PERMISSIONS, REQUESTS) and not labels:
                return self.error("请先建立权限组" if key == PERMISSIONS else "没有可申请的权限")
            if key == REQUESTS:
                fields = [("权限", "", list(labels)), ("理由", "", None)]
            elif key == USERS:
                fields = [
                    ("用户名", row[1] if row else "", None),
                    ("状态", row[2] if row else "", ["ACTIVE", "DISABLED"]),
                    ("新密码（编辑留空保留）", "", None),
                ]
            else:
                fields = [
                    ("编码", row[1] if row else "", [] if row else None),
                    ("名称", row[2] if row else "", None),
                ]
                if key == PERMISSIONS:
                    fields.append(
                        (
                            "权限组",
                            next((n for n, i in labels.items() if i in selected), ""),
                            list(labels),
                        )
                    )
            values = Form(self.root, "编辑" if row else "新增", fields).result
            if values is None:
                return
            if key == REQUESTS:
                self.change(
                    key, partial(self.service.submit, self.session, labels[values[0]], values[1])
                )
            else:
                if key == PERMISSIONS:
                    values[2] = labels[values[2]]
                self.change(key, partial(self.service.save, self.session, key, record_id, *values))

        if key in (PERMISSIONS, REQUESTS):
            self.task(partial(self.service.choices, self.session, key, record_id), show)
        else:
            show(([], set()))

    # 负责人 孔国涛。按最新分工标注。
    def remove(self, key):
        row = self.selected()
        if messagebox.askyesno("确认删除", f"删除 {row[1]}？", parent=self.root):
            self.change(key, partial(self.service.delete, self.session, key, row[0]))

    # 负责人 孔国涛。按最新分工标注。
    def assign(self, key):
        row = self.selected()

        # 负责人 孔国涛。按最新分工标注。
        def show(result):
            selected = Picker(self.root, "分配给 " + str(row[1]), *result).result
            if selected is not None:
                self.change(key, partial(self.service.assign, self.session, key, row[0], selected))

        self.task(partial(self.service.choices, self.session, key, row[0]), show)

    # 负责人 肖航。按最新分工标注。
    def review(self, approve):
        row = self.selected()
        if row[3] != "PENDING":
            raise ValueError("请选择待审批记录")
        expiry = None
        if approve:
            text = simpledialog.askstring(
                "审批通过",
                f"{row[1]} · {row[2]}\n到期 UTC 时间 YYYY-MM-DD HH:MM:SS，留空永久",
                parent=self.root,
            )
            if text is None:
                return
            expiry = date(text)
        elif not messagebox.askyesno("拒绝申请", f"拒绝 {row[1]} 的 {row[2]} 申请？", parent=self.root):
            return
        self.change(REVIEW, partial(self.service.review, self.session, row[0], approve, expiry))

    # 负责人 肖航。按最新分工标注。
    def revoke(self):
        row = self.selected()
        if messagebox.askyesno("确认撤销", f"撤销 {row[1]} 的 {row[2]} 授权？", parent=self.root):
            self.change(GRANTS, partial(self.service.revoke, self.session, row[0]))

    # 负责人 肖航。按最新分工标注。
    def filter(self, clear=False):
        if clear:
            self.filters = ()
        else:
            labels = [
                "账号",
                "操作",
                "对象类型",
                "对象编号",
                "结果",
                "起始 UTC（含）",
                "截止 UTC（不含）",
            ]
            values = Form(
                self.root,
                "筛选 · 时间 YYYY-MM-DD HH:MM:SS",
                [(k, v, None) for k, v in zip(labels, self.filters or [""] * 7)],
            ).result
            if values is None:
                return
            for v in values[-2:]:
                date(v)
            self.filters = tuple(v.strip() for v in values)
        self.open(AUDIT, False)

    # 负责人 章景鸿、孔国涛、肖航（公共界面衔接）。按最新分工标注。
    def run(self):
        try:
            self.root.mainloop()
        finally:
            self.pool.shutdown()


if __name__ == "__main__":
    import sys

    if "--self-test" in sys.argv:
        import test_isolated

        test_isolated.main()
    else:
        App().run()

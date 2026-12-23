"""Windows 集成测试。使用临时 MySQL 实例，不读取 db.ini。"""

import socket, subprocess, tempfile, time, os, unittest
from pathlib import Path
from datetime import datetime, timedelta, timezone
from concurrent.futures import ThreadPoolExecutor
from unittest.mock import patch
import app
from management import Manager, GROUP
from core import Database, rows, ROUTES, U, R, A, P, Q, V, G, L, D, flatten
import mysql.connector


# 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
def now():
    return datetime.now(timezone.utc).replace(tzinfo=None)


# 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
class Checks(unittest.TestCase):
    # 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
    def setUp(self):
        self.s = Manager(db)
        self.admin = self.s.login("admin", "123456")
        self.a = Manager(db)
        self.alice = self.a.login("alice", "123456")
        self.assertTrue(self.admin and self.alice)

    # 负责人 孔国涛。按最新分工标注。
    def test_existing_database(self):
        from authorized import Session

        db.initialize()
        self.assertTrue(self.s.menus(self.admin))
        with self.assertRaises(PermissionError):
            self.s.menus(Session(self.admin.user_id, self.admin.username))
        with db.transaction() as cursor:
            self.assertEqual(rows(cursor, "SELECT COUNT(*) FROM users WHERE username='admin'")[0][0], 1)

    # 负责人 孔国涛。按最新分工标注。
    def test_config(self):
        with tempfile.TemporaryDirectory() as folder:
            config = Path(folder) / "example.ini"
            config.write_text(
                "[mysql]\nhost=localhost\nport=3306\nuser=test\npassword=abc%xyz\ndatabase=qx_example",
                encoding="utf-8-sig",
            )
            self.assertEqual(Database(config).options["password"], "abc%xyz")
            config.write_text("[mysql]\ndatabase=mysql", encoding="utf-8")
            with self.assertRaises(ValueError):
                Database(config)

    # 负责人 章景鸿。按最新分工标注。
    def test_auth(self):
        for name, p in [("admin", "bad"), ("disabled", "123456"), ("unknown", "123456")]:
            self.assertIsNone(self.a.login(name, p))
        self.assertTrue(self.s.page(self.admin, L, ("", "LOGIN", "", "", "DENIED")))
        self.s.logout()
        with self.assertRaises(PermissionError):
            self.s.menus(self.admin)

    # 负责人 孔国涛。按最新分工标注。
    def test_catalog(self):
        s, u = self.s, self.admin
        group = s.save(u, GROUP, None, "TEST", "分组")
        s.save(u, GROUP, group, "TEST", "新分组")
        pid = s.save(u, P, None, "TEST_READ", "查", group)
        s.save(u, P, pid, "TEST_READ", "查看", group)
        rid = s.save(u, R, None, "READER", "读者")
        s.save(u, R, rid, "READER", "阅读者")
        uid = s.save(u, U, None, "reader", "ACTIVE", "mypassword")
        s.assign(u, R, rid, {pid, 5})
        s.assign(u, A, uid, {rid})
        t = Manager(db)
        who = t.login("reader", "mypassword")
        self.assertEqual(t.menus(who)[0], {"TEST_READ", "USER_MANAGE"})
        self.assertNotIn(V, dict(flatten(t.menus(who)[1])))
        with self.assertRaises(PermissionError):
            t.page(who, V)
        with self.assertRaises(PermissionError):
            t.review(who, 1, True)
        self.assertEqual(s.choices(u, A, uid)[1], {rid})
        self.assertEqual(s.choices(u, R, rid)[1], {pid, 5})
        self.assertEqual(s.choices(u, P, pid)[1], {group})
        s.save(u, U, uid, "changed", "DISABLED", "password2")
        with self.assertRaises(PermissionError):
            t.menus(who)
        s.assign(u, A, uid, set())
        s.assign(u, R, rid, set())
        s.delete(u, R, rid)
        s.delete(u, P, pid)
        s.delete(u, GROUP, group)
        unused = s.save(u, U, None, "unused", "ACTIVE", "password1")
        s.delete(u, U, unused)
        with self.assertRaises(ValueError):
            s.save(u, U, u.user_id, "admin", "DISABLED")
        with self.assertRaises(ValueError):
            s.assign(u, R, 1, set())

    # 负责人 肖航。按最新分工标注。
    def test_files(self):
        with tempfile.TemporaryDirectory() as folder, patch("file_demo.BASE", Path(folder).resolve()):
            path = Path(folder)/"示例文件夹"/"公告.txt"
            path.parent.mkdir()
            path.write_text("原文",encoding="utf-8")
            admin, alice = self.admin, self.alice
            with self.assertRaises(PermissionError):
                self.a.page(alice,"files.read")
            choices = self.a.choices(alice,Q)[0]
            for code in ("FILE_READ","FILE_WRITE"):
                pid = next(i for i,label in choices if label.endswith(code))
                request = self.a.submit(alice,pid,"演示")
                self.s.review(admin,request,True)
                if code == "FILE_READ":
                    self.assertEqual(self.a.page(alice,"files.read"),("原文",False))
                    with self.assertRaises(PermissionError):
                        self.a.save_notice(alice,"原文","越权")
            self.assertEqual(self.a.page(alice,"files.read"),("原文",True))
            self.a.save_notice(alice,"原文","新版")
            self.assertTrue(self.s.page(admin,L,("alice","FILE_WRITE")))
            self.s.revoke(admin,self.s.page(admin,G)[0][0])
            with self.assertRaises(PermissionError):
                self.a.save_notice(alice,"新版","撤销后")
            self.assertEqual(path.read_text(encoding="utf-8"),"新版")
            self.s.revoke(admin,self.s.page(admin,G)[1][0])

    # 负责人 肖航。按最新分工标注。
    def test_flow(self):
        s, u, a, v = self.s, self.admin, self.a, self.alice
        self.assertNotIn(D, dict(flatten(a.menus(v)[1])))
        self.assertIn(1, dict(a.choices(v, Q)[0]))
        with self.assertRaises(ValueError):
            a.submit(v, 1, " ")
        with ThreadPoolExecutor(2) as pool:
            jobs = [pool.submit(a.submit, v, 1, "测试") for i in range(2)]
        self.assertEqual(sum(isinstance(j.exception(), ValueError) for j in jobs), 1)
        rid = next(j.result() for j in jobs if not j.exception())
        s.review(u, rid, False)
        with self.assertRaises(ValueError):
            s.review(u, rid, True)
        with db.transaction() as x:
            self.assertFalse(rows(x, "SELECT id FROM personal_grant WHERE request_id=%s", (rid,)))
        rid = a.submit(v, 1, "测试授权")
        with self.assertRaises(ValueError):
            s.review(u, rid, True, now() - timedelta(hours=1))
        with db.transaction() as x:
            x.execute(
                "CREATE TRIGGER fail_grant BEFORE INSERT ON personal_grant FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='intentional'"
            )
        with self.assertRaises(mysql.connector.Error):
            s.review(u, rid, True)
        with db.transaction() as x:
            x.execute("DROP TRIGGER fail_grant")
            self.assertEqual(
                rows(x, "SELECT status FROM permission_request WHERE id=%s", (rid,))[0][0], "PENDING"
            )
        with ThreadPoolExecutor(2) as pool:
            jobs = [pool.submit(s.review, u, rid, True, now() + timedelta(hours=1)) for i in range(2)]
        self.assertEqual(sum(isinstance(j.exception(), ValueError) for j in jobs), 1)
        with self.assertRaises(ValueError):
            s.review(u, rid, True)
        a.page(v, D, opening=True)
        b = Manager(db)
        self.assertNotIn("DEMO_ACCESS", b.menus(b.login("bob", "123456"))[0])
        grant = s.page(u, G)[0]
        self.assertEqual(grant[3], "有效")
        s.revoke(u, grant[0])
        with self.assertRaises(PermissionError):
            a.page(v, D)
        with self.assertRaises(ValueError):
            s.revoke(u, grant[0])
        self.assertTrue(
            s.page(u, L, ("alice", "MENU_OPEN", "MENU", "2", "SUCCESS", "2000-01-01", "2099-01-01"))
        )
        rid = a.submit(v, 1, "过期")
        s.review(u, rid, True, now() + timedelta(hours=1))
        with db.transaction() as x:
            x.execute(
                "UPDATE personal_grant SET expires_at=UTC_TIMESTAMP(6) WHERE request_id=%s", (rid,)
            )
        self.assertNotIn("DEMO_ACCESS", a.menus(v)[0])
        self.assertEqual(s.page(u, G)[0][3], "已过期")
        with self.assertRaises(PermissionError):
            a.page(v, L)
        with self.assertRaises(PermissionError):
            a.review(v, rid, True)
        db.initialize()
        self.assertTrue(a.page(v, Q))

    # 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
    def test_gui(self):
        gui = app.App(db)
        gui.root.withdraw()
        errors = []
        gui.root.report_callback_exception = lambda *exc: errors.append(str(exc[1]))
        gui.error = errors.append

        # 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
        def wait():
            end = time.time() + 10
            while gui.busy and time.time() < end:
                gui.root.update()
                time.sleep(0.01)
            self.assertFalse(gui.busy)
            self.assertFalse(errors, errors)

        # 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
        def click(label):
            # 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
            def visit(w):
                for c in w.winfo_children():
                    yield c
                    yield from visit(c)

            next(
                w for w in visit(gui.body) if isinstance(w, app.ttk.Button) and w["text"] == label
            ).invoke()
            wait()

        try:
            wait()
            click("检查连接 / 初始化")
            gui.user.insert(0, "admin")
            gui.password.insert(0, "123456")
            click("登录")
            self.assertEqual(set(dict(flatten(gui.service.menus(gui.session)[1]))), set(ROUTES))
            with tempfile.TemporaryDirectory() as folder, patch("file_demo.BASE", Path(folder).resolve()):
                path = Path(folder) / "示例文件夹" / "公告.txt"
                path.parent.mkdir()
                path.write_text("原文", encoding="utf-8")
                click("示例文件夹")
                editor = next(w for w in gui.content.winfo_children() if isinstance(w, app.tk.Text))
                editor.insert("end", "修改")
                click("保存公告")
                self.assertEqual(path.read_text(encoding="utf-8"), "原文修改")
                click("重新读取")
                editor = next(w for w in gui.content.winfo_children() if isinstance(w, app.tk.Text))
                self.assertEqual(editor.get("1.0","end-1c"), "原文修改")
            for key in [*ROUTES, GROUP]:
                gui.open(key)
                wait()
            with patch("app.Form") as form, patch("app.messagebox.askyesno", return_value=True):
                form.return_value.result = ["UI_TEST", "界面新增"]
                click("新增")
                gui.table.selection_set(gui.table.get_children()[-1])
                self.assertEqual(gui.selected()[1], "UI_TEST")
                form.return_value.result = ["UI_TEST", "界面修改"]
                click("编辑")
                gui.table.selection_set(gui.table.get_children()[-1])
                self.assertEqual(gui.selected()[2], "界面修改")
                click("删除")
            click("切换到权限项")
            click("切换到权限组")
            click("刷新")
            gui.open(L)
            wait()
            with patch("app.Form") as form:
                form.return_value.result = ["admin","LOGIN","","","SUCCESS","",""]
                click("筛选")
                self.assertTrue(gui.records)
                self.assertTrue(all(row[1:3]==("admin","LOGIN") for row in gui.records.values()))
            click("清空条件")
            self.assertFalse(gui.filters)
            gui.open(U)
            wait()
            search = next(w for w in gui.content.winfo_children() if isinstance(w,app.ttk.Entry))
            search.insert(0,"ALICE")
            self.assertEqual([r[1] for r in gui.records.values()],["alice"])
            search.delete(0,"end")
            self.assertGreater(len(gui.records),1)
            for key, label in [(A,"分配角色"),(R,"配置权限")]:
                gui.open(key)
                wait()
                gui.table.selection_set(gui.table.get_children()[1])
                record_id = gui.selected()[0]
                previous = gui.service.choices(gui.session,key,record_id)[1]
                with patch("app.Picker") as picker:
                    picker.return_value.result = previous
                    click(label)
                self.assertEqual(gui.service.choices(gui.session,key,record_id)[1], previous)

            # 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
            def switch(name):
                click("退出登录")
                gui.user.insert(0, name)
                gui.password.insert(0, "123456")
                click("登录")

            # 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
            def select_first(key):
                gui.open(key)
                wait()
                gui.table.selection_set(gui.table.get_children()[0])

            switch("bob")
            gui.open(Q)
            wait()
            with patch("app.Form") as form:
                form.return_value.result = ["1 · 示范入口 · DEMO_ACCESS", "窗口测试"]
                click("提交申请")
            self.assertEqual(gui.table.item(gui.table.get_children()[0], "values")[2], "PENDING")
            switch("admin")
            select_first(V)
            with patch("app.messagebox.askyesno",return_value=True):
                click("拒绝")
            switch("bob")
            gui.open(Q)
            wait()
            self.assertEqual(gui.table.item(gui.table.get_children()[0],"values")[2],"REJECTED")
            with patch("app.Form") as form:
                form.return_value.result = ["1 · 示范入口 · DEMO_ACCESS", "重新申请"]
                click("提交申请")
            switch("admin")
            select_first(V)
            with patch("app.simpledialog.askstring", return_value=""):
                click("通过")
            switch("bob")
            self.assertIn(D, dict(flatten(gui.service.menus(gui.session)[1])))
            gui.open(D)
            wait()
            switch("admin")
            select_first(G)
            self.assertEqual(gui.selected()[1], "bob")
            with patch("app.messagebox.askyesno", return_value=True):
                click("撤销授权")
            self.assertEqual(gui.table.item(gui.table.get_children()[0], "values")[3], "已撤销")
            switch("bob")
            self.assertNotIn(D, dict(flatten(gui.service.menus(gui.session)[1])))
            click("刷新菜单")
            click("退出登录")
            self.assertIsNone(gui.session)
        finally:
            gui.pool.shutdown()
            gui.root.destroy()

    # 负责人 肖航。按最新分工标注。
    def test_stale_review_and_partial_database(self):
        from copy import copy

        other = copy(db)
        other.name = "qx_partial"
        with db.transaction() as x:
            x.execute("CREATE DATABASE qx_partial")
            x.execute("CREATE TABLE qx_partial.preserve_me(id INT)")
        with self.assertRaises(ValueError):
            other.initialize()
        with other.transaction() as x:
            self.assertEqual(rows(x, "SHOW TABLES"), [("preserve_me",)])
        s, u = self.s, self.admin
        rid = s.save(u, R, None, "REVIEWER", "审批员")
        uid = s.save(u, U, None, "reviewer", "ACTIVE", "reviewpassword")
        s.assign(u, R, rid, {3, 7})
        s.assign(u, A, uid, {rid})
        reviewer = Manager(db)
        who = reviewer.login("reviewer", "reviewpassword")
        req = reviewer.submit(who, 1, "本人申请")
        with self.assertRaises(PermissionError):
            reviewer.review(who, req, True)
        reviewer.page(who, V)
        s.assign(u, R, rid, set())
        with self.assertRaises(PermissionError):
            reviewer.review(who, req, True)
        with self.assertRaises(PermissionError):
            reviewer.submit(who, 4, "旧窗口")
        s.review(u, req, False)


# 负责人 章景鸿、孔国涛、肖航（按对应功能验收）。按最新分工标注。
def main():
    global db
    exe = os.environ.get("QX_MYSQLD", "C:/Program Files/MySQL/MySQL Server 8.4/bin/mysqld.exe")
    with tempfile.TemporaryDirectory(prefix="qx_isolated_") as folder:
        args = [exe, "--no-defaults", "--datadir=" + folder]
        subprocess.run(args + ["--initialize-insecure"], check=True)
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        db = Database.__new__(Database)
        db.options = dict(host="127.0.0.1", port=port, user="root", password="", connection_timeout=3)
        db.name = "qx_test"
        server = subprocess.Popen(
            args + ["--mysqlx=OFF", "--bind-address=127.0.0.1", "--port=" + str(port)],
            creationflags=subprocess.CREATE_NO_WINDOW,
        )
        try:
            for retry in range(60):
                try:
                    with db.connect(True) as c:
                        with c.cursor() as x:
                            assert Path(rows(x, "SELECT @@datadir")[0][0]).samefile(folder)
                    break
                except mysql.connector.Error:
                    time.sleep(0.2)
            else:
                raise RuntimeError("临时实例未启动")
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda _: db.initialize(), range(2)))
            unittest.main(module=__name__, argv=["quanxu-tests"], verbosity=2)
        finally:
            if server.poll() is None:
                try:
                    with db.connect(True) as c:
                        with c.cursor() as x:
                            if Path(rows(x, "SELECT @@datadir")[0][0]).samefile(folder):
                                x.execute("SHUTDOWN")
                    server.wait(timeout=12)
                finally:
                    if server.poll() is None:
                        server.terminate()
                        server.wait()


if __name__ == "__main__":
    main()

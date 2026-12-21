"""Windows 集成测试。使用临时 MySQL 实例，不读取 db.ini。"""
import socket, subprocess, tempfile, time, os, unittest
from pathlib import Path
from datetime import datetime, timedelta, timezone
from concurrent.futures import ThreadPoolExecutor
from unittest.mock import patch
import app
from management import Manager,GROUP
from core import Database,rows,ROUTES,U,R,A,P,Q,V,G,L,D,flatten
import mysql.connector

def now():
    return datetime.now(timezone.utc).replace(tzinfo=None)

class Checks(unittest.TestCase):
    def setUp(self):
        self.s=Manager(db)
        self.admin=self.s.login('admin','123456')
        self.a=Manager(db)
        self.alice=self.a.login('alice','123456')
        self.assertTrue(self.admin and self.alice)

    def test_auth(self):
        for name,p in [('admin','bad'),('disabled','123456'),('unknown','123456')]:
            self.assertIsNone(self.a.login(name,p))
        self.assertTrue(self.s.page(self.admin,L,('','LOGIN','','','DENIED')))
        self.s.logout()
        with self.assertRaises(PermissionError):
            self.s.menus(self.admin)

    def test_catalog(self):
        s,u=self.s,self.admin
        group=s.save(u,GROUP,None,'TEST','分组')
        s.save(u,GROUP,group,'TEST','新分组')
        pid=s.save(u,P,None,'TEST_READ','查',group)
        s.save(u,P,pid,'TEST_READ','查看',group)
        rid=s.save(u,R,None,'READER','读者')
        s.save(u,R,rid,'READER','阅读者')
        uid=s.save(u,U,None,'reader','ACTIVE','mypassword')
        s.assign(u,R,rid,{pid,5})
        s.assign(u,A,uid,{rid})
        t=Manager(db)
        who=t.login('reader','mypassword')
        self.assertEqual(t.menus(who)[0],{'TEST_READ','USER_MANAGE'})
        self.assertNotIn(V,dict(flatten(t.menus(who)[1])))
        with self.assertRaises(PermissionError): t.page(who,V)
        with self.assertRaises(PermissionError): t.review(who,1,True)
        self.assertEqual(s.choices(u,A,uid)[1],{rid})
        self.assertEqual(s.choices(u,R,rid)[1],{pid,5})
        self.assertEqual(s.choices(u,P,pid)[1],{group})
        s.save(u,U,uid,'changed','DISABLED','password2')
        with self.assertRaises(PermissionError): t.menus(who)
        s.assign(u,A,uid,set())
        s.assign(u,R,rid,set())
        s.delete(u,R,rid)
        s.delete(u,P,pid)
        s.delete(u,GROUP,group)
        unused=s.save(u,U,None,'unused','ACTIVE','password1')
        s.delete(u,U,unused)
        with self.assertRaises(ValueError): s.save(u,U,u.user_id,'admin','DISABLED')
        with self.assertRaises(ValueError): s.assign(u,R,1,set())

    def test_flow(self):
        s,u,a,v=self.s,self.admin,self.a,self.alice
        self.assertNotIn(D,dict(flatten(a.menus(v)[1])))
        self.assertIn(1,dict(a.choices(v,Q)[0]))
        with self.assertRaises(ValueError):a.submit(v,1,' ')
        with ThreadPoolExecutor(2) as pool:
            jobs=[pool.submit(a.submit,v,1,'测试') for i in range(2)]
        self.assertEqual(sum(isinstance(j.exception(),ValueError) for j in jobs),1)
        rid=next(j.result() for j in jobs if not j.exception())
        s.review(u,rid,False)
        with self.assertRaises(ValueError):s.review(u,rid,True)
        with db.transaction() as x:
            self.assertFalse(rows(x,'SELECT id FROM personal_grant WHERE request_id=%s',(rid,)))
        rid=a.submit(v,1,'测试授权')
        with self.assertRaises(ValueError):s.review(u,rid,True,now()-timedelta(hours=1))
        with db.transaction() as x:
            x.execute("CREATE TRIGGER fail_grant BEFORE INSERT ON personal_grant FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='intentional'")
        with self.assertRaises(mysql.connector.Error):s.review(u,rid,True)
        with db.transaction() as x:
            x.execute('DROP TRIGGER fail_grant')
            self.assertEqual(rows(x,'SELECT status FROM permission_request WHERE id=%s',(rid,))[0][0],'PENDING')
        with ThreadPoolExecutor(2) as pool:
            jobs=[pool.submit(s.review,u,rid,True,now()+timedelta(hours=1)) for i in range(2)]
        self.assertEqual(sum(isinstance(j.exception(),ValueError) for j in jobs),1)
        with self.assertRaises(ValueError):s.review(u,rid,True)
        a.page(v,D,opening=True)
        b=Manager(db)
        self.assertNotIn('DEMO_ACCESS',b.menus(b.login('bob','123456'))[0])
        grant=s.page(u,G)[0]
        self.assertEqual(grant[3],'有效')
        s.revoke(u,grant[0])
        with self.assertRaises(PermissionError):a.page(v,D)
        with self.assertRaises(ValueError):s.revoke(u,grant[0])
        self.assertTrue(s.page(u,L,('alice','MENU_OPEN','MENU','2','SUCCESS','2000-01-01','2099-01-01')))
        rid=a.submit(v,1,'过期')
        s.review(u,rid,True,now()+timedelta(hours=1))
        with db.transaction() as x:
            x.execute('UPDATE personal_grant SET expires_at=UTC_TIMESTAMP(6) WHERE request_id=%s',(rid,))
        self.assertNotIn('DEMO_ACCESS',a.menus(v)[0])
        self.assertEqual(s.page(u,G)[0][3],'已过期')
        with self.assertRaises(PermissionError):a.page(v,L)
        with self.assertRaises(PermissionError):a.review(v,rid,True)
        db.initialize()
        self.assertTrue(a.page(v,Q))

    def test_gui(self):
        gui=app.App(db)
        gui.root.withdraw()
        errors=[]
        gui.root.report_callback_exception=lambda *exc:errors.append(str(exc[1]))
        gui.error=errors.append
        def wait():
            end=time.time()+10
            while gui.busy and time.time()<end:
                gui.root.update()
                time.sleep(.01)
            self.assertFalse(gui.busy)
            self.assertFalse(errors,errors)
        def click(label):
            def visit(w):
                for c in w.winfo_children():
                    yield c
                    yield from visit(c)
            next(w for w in visit(gui.body) if isinstance(w,app.ttk.Button) and w['text']==label).invoke()
            wait()
        try:
            wait()
            gui.user.insert(0,'admin')
            gui.password.insert(0,'123456')
            click('登录')
            self.assertEqual(set(dict(flatten(gui.svc.menus(gui.session)[1]))),set(ROUTES))
            for key in [*ROUTES,GROUP]:
                gui.open(key)
                wait()
            with patch('app.Form') as form,patch('app.messagebox.askyesno',return_value=True):
                form.return_value.result=['UI_TEST','界面新增']
                click('新增')
                gui.table.selection_set(gui.table.get_children()[-1])
                self.assertEqual(gui.selected()[1],'UI_TEST')
                click('删除')
            def switch(name):
                click('退出登录')
                gui.user.insert(0,name)
                gui.password.insert(0,'123456')
                click('登录')
            def select_first(key):
                gui.open(key)
                wait()
                gui.table.selection_set(gui.table.get_children()[0])
            switch('bob')
            gui.open(Q)
            wait()
            with patch('app.Form') as form:
                form.return_value.result=['1 · 示范入口 · DEMO_ACCESS','窗口测试']
                click('提交申请')
            self.assertEqual(gui.table.item(gui.table.get_children()[0],'values')[2],'PENDING')
            switch('admin')
            select_first(V)
            with patch('app.simpledialog.askstring',return_value=''):
                click('通过')
            switch('bob')
            self.assertIn(D,dict(flatten(gui.svc.menus(gui.session)[1])))
            gui.open(D)
            wait()
            switch('admin')
            select_first(G)
            self.assertEqual(gui.selected()[1],'bob')
            with patch('app.messagebox.askyesno',return_value=True):
                click('撤销授权')
            self.assertEqual(gui.table.item(gui.table.get_children()[0],'values')[3],'已撤销')
            switch('bob')
            self.assertNotIn(D,dict(flatten(gui.svc.menus(gui.session)[1])))
            click('刷新菜单')
            click('退出登录')
            self.assertIsNone(gui.session)
        finally:
            gui.pool.shutdown()
            gui.root.destroy()

    def test_stale_review_and_partial_database(self):
        from copy import copy
        other=copy(db)
        other.name='qx_partial'
        with db.transaction() as x:
            x.execute('CREATE DATABASE qx_partial')
            x.execute('CREATE TABLE qx_partial.preserve_me(id INT)')
        with self.assertRaises(ValueError):
            other.initialize()
        with other.transaction() as x:
            self.assertEqual(rows(x,'SHOW TABLES'),[('preserve_me',)])
        s,u=self.s,self.admin
        rid=s.save(u,R,None,'REVIEWER','审批员')
        uid=s.save(u,U,None,'reviewer','ACTIVE','reviewpassword')
        s.assign(u,R,rid,{3,7})
        s.assign(u,A,uid,{rid})
        reviewer=Manager(db)
        who=reviewer.login('reviewer','reviewpassword')
        req=reviewer.submit(who,1,'本人申请')
        with self.assertRaises(PermissionError):
            reviewer.review(who,req,True)
        reviewer.page(who,V)
        s.assign(u,R,rid,set())
        with self.assertRaises(PermissionError):
            reviewer.review(who,req,True)
        with self.assertRaises(PermissionError):
            reviewer.submit(who,4,'旧窗口')
        s.review(u,req,False)

def main():
    global db
    exe=os.environ.get('QX_MYSQLD','C:/Program Files/MySQL/MySQL Server 8.4/bin/mysqld.exe')
    with tempfile.TemporaryDirectory(prefix='qx_isolated_') as folder:
        args=[exe,'--no-defaults','--datadir='+folder]
        subprocess.run(args+['--initialize-insecure'],check=True)
        with socket.socket() as sock:
            sock.bind(('127.0.0.1',0))
            port=sock.getsockname()[1]
        db=Database.__new__(Database)
        db.options=dict(host='127.0.0.1',port=port,user='root',password='',connection_timeout=3)
        db.name='qx_test'
        server=subprocess.Popen(args+['--mysqlx=OFF','--bind-address=127.0.0.1','--port='+str(port)],creationflags=subprocess.CREATE_NO_WINDOW)
        try:
            for retry in range(60):
                try:
                    with db.connect(True) as c:
                        with c.cursor() as x:
                            assert Path(rows(x,'SELECT @@datadir')[0][0]).samefile(folder)
                    break
                except mysql.connector.Error:
                    time.sleep(.2)
            else:raise RuntimeError('临时实例未启动')
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(lambda _:db.initialize(),range(2)))
            unittest.main(module=__name__,argv=['quanxu-tests'],verbosity=2)
        finally:
            if server.poll() is None:
                try:
                    with db.connect(True) as c:
                        with c.cursor() as x:
                            if Path(rows(x,'SELECT @@datadir')[0][0]).samefile(folder):
                                x.execute('SHUTDOWN')
                    server.wait(timeout=12)
                finally:
                    if server.poll() is None:
                        server.terminate()
                        server.wait()

if __name__=='__main__':
    main()

"""权序桌面应用。窗口只负责收集输入和展示结果。"""
import tkinter as tk
import configparser
from tkinter import ttk, messagebox, simpledialog
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime

import mysql.connector
from core import Database, U,R,A,P,Q,V,G,L,D
from management import Manager, LIST, GROUP


def date(text):
    if not text.strip():
        return None
    try:
        return datetime.strptime(text.strip(),'%Y-%m-%d %H:%M:%S')
    except ValueError:
        raise ValueError('时间格式应为 2026-12-31 18:00:00（UTC）')


class Form(simpledialog.Dialog):
    def __init__(self,parent,title,fields):
        self.fields=fields
        super().__init__(parent,title)

    def body(self,frame):
        self.inputs=[]
        for i,(label,value,options) in enumerate(self.fields):
            ttk.Label(frame,text=label).grid(row=i,column=0,sticky='w',padx=8,pady=6)
            if options:
                w=ttk.Combobox(frame,width=34,state='readonly',values=options)
                w.set(value or options[0])
            else:
                w=ttk.Entry(frame,width=37,show='*' if '密码' in label else '')
                w.insert(0,value)
                if options==[]:
                    w.config(state='readonly')
            w.grid(row=i,column=1,padx=8)
            self.inputs.append(w)
        return self.inputs[0]

    def apply(self):
        self.result=[w.get() for w in self.inputs]


class Picker(simpledialog.Dialog):
    def __init__(self,parent,title,options,selected):
        self.options,self.selected=options,selected
        super().__init__(parent,title)

    def body(self,frame):
        ttk.Label(frame,text='点击可多选，取消全部将清空分配').pack()
        self.box=tk.Listbox(frame,selectmode='multiple',width=54,height=16,exportselection=False)
        self.box.pack()
        for i,(ident,name) in enumerate(self.options):
            self.box.insert('end',name)
            if ident in self.selected:
                self.box.selection_set(i)
        return self.box

    def apply(self):
        self.result={self.options[i][0] for i in self.box.curselection()}


class App:
    def __init__(self,db=None):
        self.root=tk.Tk()
        self.root.title('权序 · 用户角色权限管理系统')
        self.root.geometry('1060x650')
        self.root.minsize(850,500)
        self.pool=ThreadPoolExecutor(max_workers=1)
        self.busy=False
        self.session=None
        self.db=db
        self.status=tk.StringVar()
        ttk.Label(self.root,textvariable=self.status,padding=9).pack(side='bottom',fill='x')
        self.body=ttk.Frame(self.root,padding=16)
        self.body.pack(fill='both',expand=True)
        self.show_login()

    def task(self,work,done):
        if self.busy:
            return
        self.busy=True
        self.status.set('正在处理…')
        future=self.pool.submit(work)
        def poll():
            if not future.done():
                self.root.after(25,poll)
                return
            self.busy=False
            self.status.set('就绪')
            try:
                done(future.result())
            except mysql.connector.Error as e:
                msg={1062:'记录重复，请检查账号或编码',1451:'仍有关联数据，请先解除引用或禁用账号',
                     1452:'关联数据已变化，请刷新',1045:'请检查 db.ini 中的 MySQL 用户与密码',
                     2003:'无法连接 MySQL，请检查服务与端口',1213:'并发操作冲突，请刷新后重试'}.get(e.errno,f'数据库错误 {e.errno}，请检查配置及表结构')
                self.error(msg)
            except configparser.Error:
                self.error('db.ini 格式错误，请参考 db.example.ini')
            except (ValueError,PermissionError,OSError,KeyError) as e:
                self.error(str(e))
        poll()

    def error(self,msg):
        self.status.set(msg)
        messagebox.showerror('操作未完成',msg,parent=self.root)

    def reset(self):
        for widget in self.body.winfo_children():
            widget.destroy()

    def button(self,parent,text,cmd):
        def call():
            if self.busy:
                return
            try:
                cmd()
            except ValueError as e:
                self.error(str(e))
        b=ttk.Button(parent,text=text,command=call)
        b.pack(side='left',padx=3)
        return b

    def show_login(self):
        self.reset()
        self.filters=()
        if self.session:
            self.svc.logout()
        self.session=None
        box=ttk.Frame(self.body)
        box.pack(expand=True)
        ttk.Label(box,text='权序   /   登录',font=('微软雅黑',20,'bold')).pack(pady=20)
        self.user=ttk.Entry(box,width=34)
        self.password=ttk.Entry(box,width=34,show='*')
        for label,w in [('账号',self.user),('密码',self.password)]:
            ttk.Label(box,text=label).pack(anchor='w')
            w.pack(pady=6,ipady=4)
        self.user.focus_set()
        self.password.bind('<Return>',lambda e:self.login())
        ttk.Button(box,text='登录',command=self.login).pack(fill='x',pady=10)
        ttk.Button(box,text='检查连接 / 初始化',command=self.setup).pack(fill='x')
        self.setup()

    def setup(self):
        def prepare():
            db=self.db or Database()
            db.initialize()
            return Manager(db)
        def ready(svc):
            self.svc=svc
            self.status.set('数据库就绪，请输入系统账号')
        self.svc=None
        self.task(prepare,ready)

    def login(self):
        if self.busy:
            return
        if not self.svc:
            return self.error('请先检查连接并完成初始化')
        u,p=self.user.get(),self.password.get()
        self.password.delete(0,'end')
        def entered(session):
            if not session:
                return self.error('账号、密码或账号状态不正确')
            self.session=session
            self.refresh()
        self.task(lambda:self.svc.login(u,p),entered)

    def refresh(self):
        self.reset()
        top=ttk.Frame(self.body)
        top.pack(fill='x')
        ttk.Label(top,text='权序   /   '+self.session.username,font=('微软雅黑',14)).pack(side='left',padx=10)
        self.button(top,'退出登录',self.show_login)
        self.button(top,'刷新菜单',self.refresh)
        self.nav=ttk.Frame(self.body,padding=(0,12))
        self.nav.pack(fill='x')
        self.content=ttk.Frame(self.body)
        self.content.pack(fill='both',expand=True)
        self.task(lambda:self.svc.menus(self.session),self.draw_menu)

    def draw_menu(self,result):
        codes,tree=result
        def fill(menu,nodes):
            for _,label,route,sub in nodes:
                if sub:
                    child=tk.Menu(menu,tearoff=False)
                    menu.add_cascade(label=label,menu=child)
                    fill(child,sub)
                if route:
                    menu.add_command(label=label,command=lambda k=route:self.open(k))
        for _,label,route,sub in tree:
            if sub:
                btn=ttk.Menubutton(self.nav,text=label+' ▾')
                menu=tk.Menu(btn,tearoff=False)
                btn.configure(menu=menu)
                fill(menu,sub)
                btn.pack(side='left',padx=4)
            if route:
                self.button(self.nav,label,lambda k=route:self.open(k))
        ttk.Label(self.content,text='请从上方菜单选择功能' if tree else '当前没有可用菜单',font=('微软雅黑',16)).pack(pady=50)
        ttk.Label(self.content,text='有效权限  '+', '.join(sorted(codes)),wraplength=750).pack()

    def open(self,key,opening=True):
        self.task(lambda:self.svc.page(self.session,key,self.filters,opening),lambda data:self.render(key,data))

    def render(self,key,data):
        for w in self.content.winfo_children():
            w.destroy()
        if key==D:
            ttk.Label(self.content,text=f'{self.session.username} 已通过权限校验',font=('微软雅黑',20)).pack(pady=60)
            return
        bar=ttk.Frame(self.content)
        bar.pack(fill='x',pady=8)
        ttk.Label(bar,text={U:'用户管理',A:'角色分配',R:'角色与权限',P:'权限项',GROUP:'权限组',Q:'我的申请',V:'权限审批',G:'个人授权',L:'操作审计'}[key],font=('微软雅黑',13)).pack(side='left',padx=8)
        self.button(bar,'刷新',lambda:self.open(key,False))
        if key in (U,R,P,GROUP):
            self.button(bar,'新增',lambda:self.edit(key))
            self.button(bar,'编辑',lambda:self.edit(key,self.selected()))
            self.button(bar,'删除',lambda:self.remove(key))
        if key in (P,GROUP):
            self.button(bar,'切换到权限组' if key==P else '切换到权限项',lambda:self.open(GROUP if key==P else P))
        if key in (A,R):
            self.button(bar,'分配角色' if key==A else '配置权限',lambda:self.assign(key))
        if key==Q:
            self.button(bar,'提交申请',lambda:self.edit(Q))
        if key==V:
            self.button(bar,'通过',lambda:self.review(True))
            self.button(bar,'拒绝',lambda:self.review(False))
        if key==G:
            self.button(bar,'撤销授权',self.revoke)
        if key==L:
            self.button(bar,'筛选',self.filter)
            self.button(bar,'清空条件',lambda:self.filter(True))
            ttk.Label(bar,text='最多显示最近 200 条').pack(side='right')
        search=tk.StringVar()
        field=ttk.Entry(self.content,textvariable=search)
        ttk.Label(self.content,text='在当前列表中搜索').pack(anchor='w')
        field.pack(fill='x',pady=4)
        box=ttk.Frame(self.content)
        box.pack(fill='both',expand=True)
        heads=LIST[key][0].split()
        t=self.table=ttk.Treeview(box,columns=heads,show='headings',selectmode='browse')
        for h in heads:
            t.heading(h,text=h)
            t.column(h,width=65 if h=='编号' else 175)
        for axis in 'xy':
            scroll=ttk.Scrollbar(box,orient='horizontal' if axis=='x' else 'vertical',command=getattr(t,axis+'view'))
            scroll.pack(side='bottom' if axis=='x' else 'right',fill=axis)
            t.configure(**{axis+'scrollcommand':scroll.set})
        t.pack(fill='both',expand=True)
        def populate(*_):
            t.delete(*t.get_children())
            self.records={}
            for row in data:
                if search.get().casefold() in ' '.join(map(str,row)).casefold():
                    iid=t.insert('','end',values=['' if v is None else v for v in row])
                    self.records[iid]=row
            self.status.set(f'共 {len(self.records)} 条 · 操作前请选中一行')
        search.trace_add('write',populate)
        populate()

    def selected(self):
        sel=self.table.selection()
        if not sel:
            raise ValueError('请先选择一条记录')
        return self.records[sel[0]]

    def change(self,key,work):
        self.task(work,lambda _:self.open(key,False))

    def edit(self,key,row=None):
        ident=row[0] if row else None
        def show(result):
            options,selected=result
            labels={f'{i} · {name}':i for i,name in options}
            if key in (P,Q) and not labels:
                return self.error('请先建立权限组' if key==P else '没有可申请的权限')
            if key==Q:
                fields=[('权限','',list(labels)),('理由','',None)]
            elif key==U:
                fields=[('用户名',row[1] if row else '',None),('状态',row[2] if row else '', ['ACTIVE','DISABLED']),
                        ('新密码（编辑留空保留）','',None)]
            else:
                fields=[('编码',row[1] if row else '',[] if row else None),('名称',row[2] if row else '',None)]
                if key==P:
                    fields.append(('权限组',next((n for n,i in labels.items() if i in selected),''),list(labels)))
            values=Form(self.root,'编辑' if row else '新增',fields).result
            if values is None:
                return
            if key==Q:
                self.change(key,lambda:self.svc.submit(self.session,labels[values[0]],values[1]))
            else:
                if key==P:
                    values[2]=labels[values[2]]
                self.change(key,lambda:self.svc.save(self.session,key,ident,*values))
        if key in (P,Q):
            self.task(lambda:self.svc.choices(self.session,key,ident),show)
        else:
            show(([],set()))

    def remove(self,key):
        row=self.selected()
        if messagebox.askyesno('确认删除',f'删除 {row[1]}？',parent=self.root):
            self.change(key,lambda:self.svc.delete(self.session,key,row[0]))

    def assign(self,key):
        row=self.selected()
        def show(result):
            selected=Picker(self.root,'分配给 '+str(row[1]),*result).result
            if selected is not None:
                self.change(key,lambda:self.svc.assign(self.session,key,row[0],selected))
        self.task(lambda:self.svc.choices(self.session,key,row[0]),show)

    def review(self,approve):
        row=self.selected()
        if row[3]!='PENDING':
            raise ValueError('请选择待审批记录')
        expiry=None
        if approve:
            text=simpledialog.askstring('审批通过',f'{row[1]} · {row[2]}\n到期 UTC 时间 YYYY-MM-DD HH:MM:SS，留空永久',parent=self.root)
            if text is None:
                return
            expiry=date(text)
        elif not messagebox.askyesno('拒绝申请',f'拒绝 {row[1]} 的 {row[2]} 申请？',parent=self.root):
            return
        self.change(V,lambda:self.svc.review(self.session,row[0],approve,expiry))

    def revoke(self):
        row=self.selected()
        if messagebox.askyesno('确认撤销',f'撤销 {row[1]} 的 {row[2]} 授权？',parent=self.root):
            self.change(G,lambda:self.svc.revoke(self.session,row[0]))

    def filter(self,clear=False):
        if clear:
            self.filters=()
        else:
            labels=['账号','操作','对象类型','对象编号','结果','起始 UTC（含）','截止 UTC（不含）']
            values=Form(self.root,'筛选 · 时间 YYYY-MM-DD HH:MM:SS',[(k,v,None) for k,v in zip(labels,self.filters or ['']*7)]).result
            if values is None:
                return
            for v in values[-2:]:
                date(v)
            self.filters=tuple(v.strip() for v in values)
        self.open(L,False)

    def run(self):
        try:
            self.root.mainloop()
        finally:
            self.pool.shutdown()


if __name__=='__main__':
    import sys
    if '--self-test' in sys.argv:
        import test_isolated
        test_isolated.main()
    else:
        App().run()

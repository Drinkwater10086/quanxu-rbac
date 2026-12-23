import tkinter as tk
from tkinter import ttk, simpledialog


# 负责人 孔国涛、肖航（各自业务的表单与多选窗口）。按最新分工标注。
class Form(simpledialog.Dialog):
    # 负责人 孔国涛、肖航（按所属业务维护表单与多选窗口）。按最新分工标注。
    def __init__(self, parent, title, fields):
        self.fields = fields
        super().__init__(parent, title)

    # 负责人 孔国涛、肖航（按所属业务维护表单与多选窗口）。按最新分工标注。
    def body(self, frame):
        self.inputs = []
        for i, (label, value, options) in enumerate(self.fields):
            ttk.Label(frame, text=label).grid(row=i, column=0, sticky="w", padx=8, pady=6)
            if options:
                widget = ttk.Combobox(frame, width=34, state="readonly", values=options)
                widget.set(value or options[0])
            else:
                widget = ttk.Entry(frame, width=37, show="*" if "密码" in label else "")
                widget.insert(0, value)
                if options == []:
                    widget.config(state="readonly")
            widget.grid(row=i, column=1, padx=8)
            self.inputs.append(widget)
        return self.inputs[0]

    # 负责人 孔国涛、肖航（按所属业务维护表单与多选窗口）。按最新分工标注。
    def apply(self):
        self.result = [widget.get() for widget in self.inputs]


# 负责人 孔国涛、肖航（各自业务的表单与多选窗口）。按最新分工标注。
class Picker(simpledialog.Dialog):
    # 负责人 孔国涛、肖航（按所属业务维护表单与多选窗口）。按最新分工标注。
    def __init__(self, parent, title, options, selected):
        self.options, self.selected = options, selected
        super().__init__(parent, title)

    # 负责人 孔国涛、肖航（按所属业务维护表单与多选窗口）。按最新分工标注。
    def body(self, frame):
        ttk.Label(frame, text="点击可多选，取消全部将清空分配").pack()
        self.box = tk.Listbox(frame, selectmode="multiple", width=54, height=16, exportselection=False)
        self.box.pack()
        for i, (record_id, name) in enumerate(self.options):
            self.box.insert("end", name)
            if record_id in self.selected:
                self.box.selection_set(i)
        return self.box

    # 负责人 孔国涛、肖航（按所属业务维护表单与多选窗口）。按最新分工标注。
    def apply(self):
        self.result = {self.options[i][0] for i in self.box.curselection()}

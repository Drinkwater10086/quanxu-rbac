import configparser
import mysql.connector


# 负责人 肖航。按最新分工标注。
class BackgroundTasks:
    # 负责人 肖航。按最新分工标注。
    def task(self, work, done):
        if self.busy:
            return
        self.busy = True
        self.status.set("正在处理…")
        future = self.pool.submit(work)

        # 负责人 肖航。按最新分工标注。
        def poll():
            if not future.done():
                self.root.after(25, poll)
                return
            self.busy = False
            self.status.set("就绪")
            try:
                done(future.result())
            except mysql.connector.Error as e:
                msg = {
                    1062: "记录重复，请检查账号或编码",
                    1451: "仍有关联数据，请先解除引用或禁用账号",
                    1452: "关联数据已变化，请刷新",
                    1045: "请检查 db.ini 中的 MySQL 用户与密码",
                    2003: "无法连接 MySQL，请检查服务与端口",
                    1213: "并发操作冲突，请刷新后重试",
                }.get(e.errno, f"数据库错误 {e.errno}，请检查配置及表结构")
                self.error(msg)
            except configparser.Error:
                self.error("db.ini 格式错误，请参考 db.example.ini")
            except (ValueError, PermissionError, OSError, KeyError) as e:
                self.error(str(e))

        poll()

import configparser
import re
import sys
from contextlib import contextmanager

from pathlib import Path

import mysql.connector

BASE = (
    Path(sys.executable).resolve().parent
    if getattr(sys, "frozen", False)
    else Path(__file__).resolve().parent
)


def rows(cursor, sql, params=()):
    cursor.execute(sql, params)
    return cursor.fetchall()


class Database:
    def __init__(self, path=BASE / "db.ini"):
        config = configparser.ConfigParser(interpolation=None)
        if not config.read(path, encoding="utf-8-sig") or "mysql" not in config:
            raise ValueError("请先按 db.example.ini 填写 db.ini")
        database_config = config["mysql"]
        self.name = database_config["database"]
        if not re.fullmatch(r"[A-Za-z0-9_]{1,64}", self.name) or self.name.lower() in {
            "mysql",
            "sys",
            "performance_schema",
            "information_schema",
        }:
            raise ValueError("请指定独立业务库，库名仅用字母、数字和下划线")
        self.options = dict(
            host=database_config["host"],
            port=int(database_config["port"]),
            user=database_config["user"],
            password=database_config["password"],
            connection_timeout=5,
            charset="utf8mb4",
        )

    def connect(self, server=False):
        return mysql.connector.connect(**self.options, database=None if server else self.name)

    @contextmanager
    def transaction(self, server=False):
        with self.connect(server) as connection, connection.cursor(buffered=True) as cursor:
            try:
                connection.autocommit = False
                cursor.execute("SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED")
                yield cursor
                connection.commit()
            except Exception:
                connection.rollback()
                raise

    def initialize(self):
        """两个窗口同时启动时，先取得锁的窗口负责准备数据库。"""
        local = self.options["host"] in ("localhost", "127.0.0.1")
        with self.transaction(server=True) as cursor:
            self.acquire_lock(cursor)
            self.select_database(cursor, local)
            if self.has_existing_data(cursor):
                return
            if not local:
                raise ValueError("只自动初始化本机空库")
            self.import_scripts(cursor)

    def acquire_lock(self, cursor):
        # 只锁当前库的初始化流程。连接关闭时 MySQL 自动释放锁。
        cursor.execute("SELECT GET_LOCK(SHA2(CONCAT('quanxu:',%s),256), 5)", (self.name,))
        (lock_result,) = cursor.fetchone()
        if lock_result != 1:
            raise ValueError("另一窗口正在初始化，请稍后重试")

    def select_database(self, cursor, local):
        quoted = f"`{self.name}`"
        try:
            cursor.execute(f"USE {quoted}")
        except mysql.connector.Error as e:
            if e.errno != 1049 or not local:
                raise
            cursor.execute(f"CREATE DATABASE {quoted} CHARACTER SET utf8mb4")
            cursor.execute(f"USE {quoted}")

    def has_existing_data(self, cursor):
        tables = {r[0] for r in rows(cursor, "SHOW TABLES")}
        required = set(
            "users role user_role permission_group permission role_permission menu permission_request personal_grant audit_log".split()
        )
        if tables:
            if not required <= tables or not rows(cursor, "SELECT 1 FROM users LIMIT 1"):
                raise ValueError("已有库缺少必要表或用户，请检查库名，已停止自动导入")
            return True
        return False

    def import_scripts(self, cursor):
        for file in ["schema.sql", "seed.sql", "migrations/001_request_module.sql"]:
            script = (BASE / "sql" / file).read_text(encoding="utf-8-sig")
            script = "\n".join(
                line for line in script.splitlines() if not line.lstrip().startswith("--")
            )
            for statement in re.split(r";[ \t]*(?:\n|$)", script):
                if statement.strip():
                    cursor.execute(statement)

"""只允许操作程序目录下的固定示例公告。"""
from database import BASE
from tempfile import NamedTemporaryFile
from pathlib import Path


# 负责人 肖航。按最新分工标注。
def notice_path():
    target = BASE / "示例文件夹" / "公告.txt"
    if target.resolve() != target or target.stat().st_nlink != 1 or not target.is_file():
        raise ValueError("请使用示例文件夹中的原始普通文件")
    return target


# 负责人 肖航。按最新分工标注。
def read_notice():
    return notice_path().read_text(encoding="utf-8-sig")


# 负责人 肖航。按最新分工标注。
def write_notice(original, content):
    target = notice_path()
    if read_notice() != original:
        raise ValueError("公告已变化，请重新打开后再编辑")
    with NamedTemporaryFile(dir=target.parent, delete=False, mode="w", encoding="utf-8") as temp:
        temp.write(content)
    try:
        Path(temp.name).replace(target)
    finally:
        Path(temp.name).unlink(missing_ok=True)

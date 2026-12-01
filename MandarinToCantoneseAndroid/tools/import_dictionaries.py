#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 Windows 输入法词库 + 笔画码表编译成 Android 输入法使用的 SQLite 文件。

用法：
    python tools/import_dictionaries.py

输出：
    app/src/main/assets/m2c_dict.db
    app/src/main/assets/dict_version.txt

数据来源：
    ../dicts/m2c_dict.db                         Windows 版词库（普通话 source=0 / 粤语 source=1）
    G:/Libraries/单手笔顺输入法（码表）/单字_笔顺码_20988个.txt
        UTF-8，每行：汉字<TAB>笔画码(1-5)<TAB>权重

笔画码与拼音词库放在同一个数据库的不同表里，因此两种输入模式共享词库；
t9_index 是九宫格数字串到全拼编码的预建索引。
"""

import argparse
import sqlite3
from pathlib import Path

HERE = Path(__file__).resolve().parent
PROJECT = HERE.parent
WINDOWS_ROOT = PROJECT.parent

DEFAULT_WIN_DB = WINDOWS_ROOT / "dicts" / "m2c_dict.db"
DEFAULT_STROKE_TXT = Path(r"G:\Libraries\单手笔顺输入法（码表）\单字_笔顺码_20988个.txt")
DEFAULT_OUT = PROJECT / "app" / "src" / "main" / "assets"

T9 = {chr(ord("a") + i): str(2 + i // 3) for i in range(26)}
T9.update({
    "w": "9", "x": "9", "y": "9", "z": "9",
    "a": "2", "b": "2", "c": "2",
    "d": "3", "e": "3", "f": "3",
    "g": "4", "h": "4", "i": "4",
    "j": "5", "k": "5", "l": "5",
    "m": "6", "n": "6", "o": "6",
    "p": "7", "q": "7", "r": "7", "s": "7",
    "t": "8", "u": "8", "v": "8",
})


def digit_code(pinyin: str) -> str:
    return "".join(T9.get(ch, "") for ch in pinyin if ch.isalpha())


def import_stroke(db: sqlite3.Connection, txt_path: Path) -> int:
    db.execute("DROP TABLE IF EXISTS stroke_char")
    db.execute(
        "CREATE TABLE stroke_char (code TEXT NOT NULL, ch TEXT NOT NULL, weight INTEGER NOT NULL DEFAULT 0)"
    )
    db.execute("CREATE INDEX stroke_char_code_idx ON stroke_char(code)")

    rows = []
    with txt_path.open("r", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\r\n").split("\t")
            if len(parts) < 2:
                continue
            ch, code = parts[0].strip(), parts[1].strip()
            if not ch or not code or not code.isdigit():
                continue
            weight = int(parts[2]) if len(parts) > 2 and parts[2].strip().lstrip("-").isdigit() else 0
            rows.append((code, ch, weight))
    db.executemany("INSERT INTO stroke_char(code, ch, weight) VALUES(?,?,?)", rows)
    return len(rows)


def import_t9_index(db: sqlite3.Connection) -> int:
    db.execute("DROP TABLE IF EXISTS t9_index")
    db.execute("CREATE TABLE t9_index (digits TEXT NOT NULL, code TEXT NOT NULL)")
    codes = [row[0] for row in db.execute("SELECT DISTINCT pinyin FROM entries WHERE pinyin <> ''")]
    rows = [(digit_code(code), code) for code in codes if digit_code(code)]
    # 去重：同一个数字串往往对应大量拼音，查询时按长度和字母序取前若干条。
    rows = sorted(set(rows))
    db.executemany("INSERT INTO t9_index(digits, code) VALUES(?,?)", rows)
    db.execute("CREATE INDEX t9_index_digits_idx ON t9_index(digits)")
    return len(rows)


def ensure_columns(db: sqlite3.Connection) -> None:
    columns = {row[1] for row in db.execute("PRAGMA table_info(entries)")}
    if "word_trad" not in columns:
        db.execute("ALTER TABLE entries ADD COLUMN word_trad TEXT NOT NULL DEFAULT ''")
    if "library_id" not in columns:
        db.execute("ALTER TABLE entries ADD COLUMN library_id INTEGER")
    if "pin_modes" not in columns:
        db.execute("ALTER TABLE entries ADD COLUMN pin_modes INTEGER NOT NULL DEFAULT 0")
    # 旧词库可能尚未建立 libraries 表，按来源分配默认词库。
    tables = {row[0] for row in db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    if "libraries" not in tables:
        db.execute(
            "CREATE TABLE libraries (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, "
            "type INTEGER NOT NULL, sort_order INTEGER NOT NULL DEFAULT 0)"
        )
    if db.execute("SELECT COUNT(*) FROM libraries").fetchone()[0] == 0:
        db.execute("INSERT INTO libraries(name,type,sort_order) VALUES('默认普通话词库',0,0)")
        db.execute("INSERT INTO libraries(name,type,sort_order) VALUES('默认粤语词库',1,0)")
    mandarin = db.execute("SELECT id FROM libraries WHERE type=0 ORDER BY sort_order,id LIMIT 1").fetchone()[0]
    cantonese = db.execute("SELECT id FROM libraries WHERE type=1 ORDER BY sort_order,id LIMIT 1").fetchone()[0]
    db.execute("UPDATE entries SET library_id=? WHERE library_id IS NULL AND source=0", (mandarin,))
    db.execute("UPDATE entries SET library_id=? WHERE library_id IS NULL AND source=1", (cantonese,))
    db.execute("CREATE INDEX IF NOT EXISTS entries_library_idx ON entries(library_id)")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--windows-db", type=Path, default=DEFAULT_WIN_DB)
    parser.add_argument("--stroke-txt", type=Path, default=DEFAULT_STROKE_TXT)
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--version", type=int, default=1)
    args = parser.parse_args()

    args.out_dir.mkdir(parents=True, exist_ok=True)
    out_db = args.out_dir / "m2c_dict.db"
    out_db.unlink(missing_ok=True)

    src = sqlite3.connect(f"file:{args.windows_db.as_posix()}?mode=ro", uri=True)
    dst = sqlite3.connect(out_db)
    src.backup(dst)  # 完整复制 Windows 词库（含用户词与词库管理数据）
    src.close()

    ensure_columns(dst)
    stroke_count = import_stroke(dst, args.stroke_txt)
    t9_count = import_t9_index(dst)
    entries = dst.execute("SELECT COUNT(*) FROM entries").fetchone()[0]
    dst.commit()
    dst.close()

    (args.out_dir / "dict_version.txt").write_text(str(args.version), encoding="utf-8")
    print(f"entries={entries} stroke={stroke_count} t9={t9_count} -> {out_db}")


if __name__ == "__main__":
    main()

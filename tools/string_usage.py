"""Quét mã Kotlin: liệt kê khóa R.string/R.plurals và số tham số định dạng ở từng chỗ gọi trực tiếp.

Dùng bởi gen_strings.py để kiểm tra: mỗi chuỗi không được có nhiều placeholder hơn số tham số nhỏ nhất
được truyền ở chỗ gọi (thiếu tham số → MissingFormatArgumentException lúc chạy).
"""
import os
import re
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "java")
KEY = re.compile(r"R\.(string|plurals)\.(\w+)")
CALLS = ("stringResource(", "pluralStringResource(", "getString(", "getQuantityString(")


def split_args(text, start):
    """text[start] là ký tự ngay sau '(' ; trả về (danh sách đối số, vị trí sau ')')."""
    depth, i, args, cur, in_str, esc = 0, start, [], [], None, False
    while i < len(text):
        ch = text[i]
        if in_str:
            cur.append(ch)
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == in_str:
                in_str = None
        elif ch in "\"'":
            in_str = ch
            cur.append(ch)
        elif ch in "([{":
            depth += 1
            cur.append(ch)
        elif ch in ")]}":
            if depth == 0:
                args.append("".join(cur).strip())
                return args, i + 1
            depth -= 1
            cur.append(ch)
        elif ch == "," and depth == 0:
            args.append("".join(cur).strip())
            cur = []
        else:
            cur.append(ch)
        i += 1
    return args, i


def scan(root=ROOT):
    """→ dict[(kind,key)] = {"direct": [số tham số...], "indirect": [vị trí...]}"""
    usage = {}
    for dirpath, _, files in os.walk(root):
        for f in files:
            if not f.endswith(".kt"):
                continue
            path = os.path.join(dirpath, f)
            text = open(path, encoding="utf-8").read()
            for m in KEY.finditer(text):
                kind, key = m.group(1), m.group(2)
                entry = usage.setdefault((kind, key), {"direct": [], "indirect": []})
                before = text[max(0, m.start() - 40):m.start()]
                call = next((c for c in CALLS if before.rstrip().endswith(c)), None)
                if call:
                    args, _ = split_args(text, m.end())
                    # args[0] là phần còn lại sau khóa (rỗng); tham số định dạng là các phần sau
                    fmt_args = len(args) - 1
                    if call.startswith("plural") or call.startswith("getQuantity"):
                        fmt_args -= 1  # đối số đầu là số lượng (quantity)
                    entry["direct"].append(max(fmt_args, 0))
                else:
                    line = text.count("\n", 0, m.start()) + 1
                    entry["indirect"].append(f"{os.path.relpath(path, root)}:{line}")
    return usage


if __name__ == "__main__":
    u = scan()
    for (kind, key), e in sorted(u.items()):
        d = e["direct"]
        print(f"{kind}.{key} direct={min(d) if d else '-'}..{max(d) if d else '-'} indirect={len(e['indirect'])}")
    print(len(u), "keys", file=sys.stderr)

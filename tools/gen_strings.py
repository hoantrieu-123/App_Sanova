"""Sinh res/values/strings.xml (EN, mặc định) và res/values-vi/strings.xml (VI) từ strings_catalog.txt.

Kiểm tra trước khi ghi (thoát mã 1 nếu sai):
  * mọi khóa R.string / R.plurals dùng trong mã đều có bản dịch;
  * số placeholder %N$s giống nhau giữa VI và EN;
  * số placeholder không vượt số tham số nhỏ nhất ở chỗ gọi trực tiếp (thiếu tham số → crash lúc chạy);
  * khóa chỉ dùng gián tiếp (truyền ID) không có placeholder, trừ các khóa phản hồi quét (nhận đúng 1 tham số).

Chạy:  python android/tools/gen_strings.py
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import string_usage  # noqa: E402

RES = os.path.join(HERE, "..", "app", "src", "main", "res")
PLACEHOLDER = re.compile(r"%(\d+)\$[sd]")

# Khóa dùng gián tiếp nhưng được định dạng với 1 tham số (ScanFeedback → stringResource(f.message, f.arg/detail)).
INDIRECT_ONE_ARG = {
    "scan_box_ok", "scan_duplicate", "scan_in_other_pending", "scan_label_conflict", "scan_location_ok", "scan_new_box_exists",
    "scan_new_box_ok", "scan_not_in_cache", "scan_not_on_shelf", "scan_prefix_unknown", "scan_product_ok", "scan_return_box_ok",
}

PLURALS = {
    "unit_boxes": {"vi": {"other": "%1$s box"}, "en": {"one": "%1$s box", "other": "%1$s boxes"}},
    "scan_skipped": {"vi": {"other": "%1$s mã quét bị bỏ qua"}, "en": {"one": "%1$s scanned code skipped", "other": "%1$s scanned codes skipped"}},
}


def load_catalog():
    entries = {}
    with open(os.path.join(HERE, "strings_catalog.txt"), encoding="utf-8") as f:
        for n, raw in enumerate(f, 1):
            line = raw.rstrip("\n")
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            parts = line.split("|")
            if len(parts) != 3:
                sys.exit(f"strings_catalog.txt:{n}: cần đúng 3 cột key|vi|en")
            key, vi, en = (p.strip() for p in parts)
            if key in entries:
                sys.exit(f"strings_catalog.txt:{n}: khóa trùng {key}")
            entries[key] = {"vi": vi, "en": en}
    return entries


def count_placeholders(s):
    nums = [int(m) for m in PLACEHOLDER.findall(s)]
    return max(nums) if nums else 0


def escape(s):
    s = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    s = s.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"')
    if s.startswith("@") or s.startswith("?"):
        s = "\\" + s
    return s


def main():
    catalog = load_catalog()
    usage = string_usage.scan()
    errors = []
    for (kind, key), e in sorted(usage.items()):
        if kind == "plurals":
            if key not in PLURALS:
                errors.append(f"thiếu plurals: {key}")
            continue
        if key not in catalog:
            errors.append(f"thiếu chuỗi: {key}")
            continue
        vi_n, en_n = count_placeholders(catalog[key]["vi"]), count_placeholders(catalog[key]["en"])
        if vi_n != en_n:
            errors.append(f"{key}: VI có {vi_n} placeholder, EN có {en_n}")
        n = max(vi_n, en_n)
        if e["direct"] and n > min(e["direct"]):
            errors.append(f"{key}: {n} placeholder nhưng có chỗ gọi chỉ truyền {min(e['direct'])} tham số")
        if not e["direct"] and e["indirect"]:
            allowed = 1 if key in INDIRECT_ONE_ARG else 0
            if n > allowed:
                errors.append(f"{key}: dùng gián tiếp, cho phép tối đa {allowed} placeholder, đang có {n}")
    used = {k for (kind, k) in usage if kind == "string"}
    unused = sorted(set(catalog) - used - {"app_name"})
    if errors:
        print("\n".join(errors), file=sys.stderr)
        sys.exit(1)

    for lang, folder in (("en", "values"), ("vi", "values-vi")):
        out = ['<?xml version="1.0" encoding="utf-8"?>',
               "<!-- Sinh tự động bởi android/tools/gen_strings.py từ strings_catalog.txt — không sửa tay. -->",
               "<resources>"]
        for key in sorted(catalog):
            out.append(f'    <string name="{key}">{escape(catalog[key][lang])}</string>')
        for key in sorted(PLURALS):
            out.append(f'    <plurals name="{key}">')
            for q, text in PLURALS[key][lang].items():
                out.append(f'        <item quantity="{q}">{escape(text)}</item>')
            out.append("    </plurals>")
        out.append("</resources>")
        path = os.path.join(RES, folder, "strings.xml")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(out) + "\n")
    print(f"OK: {len(catalog)} chuỗi, {len(PLURALS)} plurals → values/, values-vi/")
    if unused:
        print("Chuỗi chưa dùng (giữ lại): " + ", ".join(unused))


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""
common.py — 验证脚本共享基础设施（跨平台，纯 Python）

被 lab/verification/ 下各案例验证脚本调用。

提供:
  load_csv(path)           解析 COMSOL Data 导出 CSV → (headers, rows)
  numeric_checks(h, rows)  数值健康检查（空数据/NaN/Inf/列范围）
  emit_report(...)         输出 health.json + health.md，返回退出码
  REQUIREMENTS_MARKER      调度器识别每个案例验证脚本的标记
"""

import csv
import json
import math
import os


def _looks_like_header(line):
    """判断一行是否为表头。

    表头特征: 去掉前导 % 后首字段为坐标名 x/y/z/r/t（大小写不敏感），或行内含 '@ t='。
    轴对称 2D 导出把坐标命名为 r,z，平面 2D 导出用 x,y，3D 用 x,y,z。
    """
    first = line[0].strip().lstrip("%").strip().lower()
    return first in (
        "x",
        "y",
        "z",
        "r",
        "t",
        "x (m)",
        "y (m)",
        "z (m)",
        "r (m)",
    ) or any("@ t=" in cell for cell in line)


def load_csv(path):
    """解析 COMSOL Data 导出 CSV, 返回 (headers, rows)。

    表头是第一条形如表头的 % 注释行, 没有时取第一条非注释行。之后每条数据行必须正好
    有 len(headers) 列且可以全部解析为浮点数; 任何不符都带行号抛 ValueError, 不静默
    丢弃数据行或截断多出的列。
    """
    headers = None
    rows = []
    with open(path, newline="", encoding="utf-8-sig") as f:
        for lineno, line in enumerate(csv.reader(f), 1):
            if not line:
                continue
            if line[0].startswith("%"):
                if headers is None and _looks_like_header(line):
                    headers = [h.strip() for h in line]
                continue
            if headers is None:
                headers = [h.strip() for h in line]
                continue
            if len(line) != len(headers):
                raise ValueError(
                    f"{path}:{lineno}: {len(line)} columns, expected {len(headers)}"
                )
            try:
                rows.append([float(v) for v in line])
            except ValueError:
                raise ValueError(f"{path}:{lineno}: non-numeric value") from None
    return headers, rows


def numeric_checks(headers, rows):
    """数值健康检查。返回 dict。"""
    n = len(rows)
    nan_inf = sum(1 for row in rows for v in row if math.isnan(v) or math.isinf(v))
    cols = []
    if headers and rows:
        for c in range(len(headers)):
            col = [r[c] for r in rows if c < len(r)]
            cols.append(
                {
                    "name": headers[c],
                    "min": float(min(col)),
                    "max": float(max(col)),
                    "mean": float(sum(col) / len(col)) if col else None,
                }
            )
    return {"num_rows": n, "nan_inf": nan_inf, "empty": n == 0, "columns": cols}


def emit_report(case_key, csv_path, checks, json_out, md_out, evidence=None):
    """输出 health.json + health.md，返回进程退出码（PASS=0/FAIL=1）。

    checks: list[dict]，每项含 name/ok/value/threshold/unit（value 需 JSON 可序列化）。
    evidence: 可选 dict，附加到报告。
    """
    if os.path.exists(csv_path):
        numeric = numeric_checks(*load_csv(csv_path))
    else:
        numeric = {"num_rows": 0, "nan_inf": 0, "empty": True, "columns": []}
    all_ok = (
        (not numeric["empty"])
        and numeric["nan_inf"] == 0
        and all(c["ok"] for c in checks)
    )
    status = "PASS" if all_ok else "FAIL"

    health = {
        "experiment": case_key,
        "overall_status": status,
        "csv": csv_path,
        "numeric": numeric,
        "checks": checks,
        "evidence": evidence or {},
    }
    with open(json_out, "w", encoding="utf-8") as f:
        json.dump(health, f, indent=2, ensure_ascii=False)

    with open(md_out, "w", encoding="utf-8") as f:
        f.write(f"# Health Check: {case_key}\n\n**Overall: {status}**\n\n")
        f.write(f"- CSV rows: {numeric['num_rows']}\n")
        f.write(f"- NaN/Inf: {numeric['nan_inf']}\n\n## Checks\n\n")
        f.writelines(
            f"- **{c['name']}**: {'PASS' if c['ok'] else 'FAIL'} "
            f"(value={c.get('value')}, threshold={c['threshold']}, "
            f"unit={c.get('unit')})\n"
            for c in checks
        )
        if evidence:
            f.write("\n## Evidence\n\n")
            f.writelines(f"- {k}: {v}\n" for k, v in evidence.items())
    print(f"health status={status}")
    return 0 if status == "PASS" else 1


def check(name, ok, value, threshold, unit=""):
    """构造一个检查项 dict。"""
    return {
        "name": name,
        "ok": bool(ok),
        "value": value,
        "threshold": threshold,
        "unit": unit,
    }


if __name__ == "__main__":
    print("common.py: shared verification helpers (import, don't run)")

#!/usr/bin/env python3
"""
ec_tsm_cube_transient.py — 实验 EcTSmCubeTransient: 3D 立方体瞬态电→热→力耦合 验证

案例: EcTSmCubeTransient (autocomsol/references/examples/analytic/EcTSmCubeTransient.java)。
物理: ConductiveMedia(ec) + HeatTransfer(ht) + SolidMechanics(solid)
      + ElectromagneticHeating (焦耳热→热) + ThermalExpansion 耦合 (热→力)。
几何: 3D 立方体 L=0.2m (x,y,z∈[-0.1,0.1]), 单材料。
电:   x=+0.1 Terminal V0=0.02V, x=-0.1 Ground → 均匀 E_x=V0/L, J=σE, Q=σ(V0/L)²=1e4 W/m³。
热:   x=±0.1 两面对流 h=200 → T∞=293K, 其余面绝热, 初温 T∞, 瞬态 0..6000s。
力:   两端 Roller (u_x=0), 侧向自由, RigidMotionSuppression 抑制刚体模态。

解析解 (1D slab, 温度仅依赖 x, 关于 x=0 对称):
  稳态: T_s(x)=T∞+Q·a/h+Q·(a²-x²)/(2k),  a=L/2
  瞬态: T(x,t)=T_s(x)+Σ c_n·e^{-αλ_n²t}·cos(λ_n x)
        λ_n 满足 Robin: k·λ·tan(λ·a)=h (仅偶/余弦模态)
        c_n=∫(T∞-T_s)cos(λx)dx/∫cos²(λx)dx
  力学 (单轴固定杆, 侧向自由 → σ_y=σ_z=0):
        σ_x(t)=-E·α·(⟨T⟩_x(t)-Tref) 空间均匀, ⟨T⟩_x=杆平均温度
        u_x(±a)=0 (两端固定)

CSV 列 (瞬态): % x,y,z,V (V) @ t=...,T (K) @ t=...,solid.sx (N/m^2) @ t=...,...
每节点一行。averages.csv 为同一运行写出的原生体平均 (每时间步一行)。

检查:
  - time_coverage: field.csv 的时间步与 Java 声明的 tlist 一致, 无重复无缺失
  - native_averages: averages.csv 覆盖同一组时间步, 数值有限, 标准差非负
  - T_volume_average: 原生体平均 T ≈ 解析体平均 T
  - V_linear: 所有时刻 V=V0·(x+a)/L
  - T_steady_profile: 末时刻 (t=6000 s) 中平面沿 x 对稳态解析解, 即求解确实到达稳态
  - T_transient_profile: 中平面 (x,t) 对傅里叶余弦级数解
  - sigma_x_uniform: 原生体标准差 σ_x < 5% |σ_x|
  - sigma_yz_zero: 原生体平均 σ_y, σ_z ≈ 0
  - sigma_x_analytic: 原生体平均 σ_x ≈ -E·α·(解析体平均 T-Tref)
    端部固定 u_x(±a)=0 由该解析解隐含验证 (解依赖此边界条件)。

用法:
    python ec_tsm_cube_transient.py <csv-path> <json-out> <md-out>
"""

import csv
import math
import os
import re
import sys

import numpy as np
from scipy.optimize import brentq

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import check, emit_report, load_csv

CASE_KEY = "EcTSmCubeTransient"

# ---- 物理参数 (与 EcTSmCubeTransient.java 一致) ----
L = 0.2
A = L / 2  # 0.1
V0 = 0.02
SIGMA = 1.0e6
K = 50.0
TINF = 293.0
H = 200.0
RHO = 7850.0
CP = 500.0
ALPHA_T = 1.2e-5
E = 200.0e9
TREF = 293.0

Q = SIGMA * (V0 / L) ** 2  # 均匀体积焦耳热 W/m^3
THALF = K / (RHO * CP)  # 热扩散系数 α (thermal diffusivity)

# Java 里 `std1` 的 tlist 展开结果。两处必须一致: 少了时间步说明求解没有覆盖
# 声明的区间, 多了或重复说明 tlist 有重叠段或导出多写了列。
STUDY_TIMES = (0.0, 100.0, 200.0, 300.0, 400.0, 500.0, 1000.0, 2000.0, 4000.0, 6000.0)
AVERAGE_COLUMNS = ["time_s", "Tavg_K", "sxavg_Pa", "syavg_Pa", "szavg_Pa", "sxstd_Pa"]


# ---- 1D slab 解析解 ----
def T_steady(x):
    """稳态: T_s(x)=T∞+Q·a/h+Q·(a²-x²)/(2k)"""
    x = np.asarray(x, float)
    return TINF + Q * A / H + Q * (A * A - x * x) / (2 * K)


def robin_residual(lam):
    """k·λ·tan(λ·a) = h → 对称模态 (cos) 的 Robin 条件。"""
    return K * lam * math.tan(lam * A) - H


def eigen_roots(n_roots=60):
    """λ_n: k·λ·tan(λ·a) = h (对称 cos 模态)。

    每个 tan 分支区间 I_n = (n·π/a, (n+1/2)·π/a) 内, 残余函数
    f(λ)=k·λ·tan(λa)-h 从 -h (λ→nπ/a⁺) 单调升到 +∞ (λ→(n+1/2)π/a⁻),
    恰好穿过 h 一次 → 每个分支 1 个根。首根在 n=0 区间 (0, π/(2a))。
    在每个分支内用 brentq(f, left, right) 求唯一根, 避免 tan 奇点造成伪根。
    """
    roots = []
    n = 0
    while len(roots) < n_roots:
        left = n * math.pi / A + 1e-9
        right = (n + 0.5) * math.pi / A - 1e-9
        # 左端 f≈-h (负), 右端 f→+∞ (正) → 必有跨零
        roots.append(brentq(robin_residual, left, right))
        n += 1
    return np.array(roots[:n_roots])


def mode_coeffs(lambdas, npts=8001):
    xx = np.linspace(-A, A, npts)
    w0 = TINF - T_steady(xx)
    coeffs = []
    for lam in lambdas:
        un = np.cos(lam * xx)
        num = np.trapezoid(w0 * un, xx)
        den = np.trapezoid(un * un, xx)
        coeffs.append(num / den)
    return np.array(coeffs)


def T_analytic(x, t):
    """1D slab 瞬态温度。x 可数组。"""
    x = np.asarray(x, float)
    if t == 0:
        return np.full_like(x, TINF)
    lam, c = _ensure_cache()
    ts = T_steady(x)
    acc = np.zeros_like(x)
    for lamn, cn in zip(lam, c, strict=True):
        acc += cn * math.exp(-THALF * lamn**2 * t) * np.cos(lamn * x)
    return ts + acc


def T_mean_analytic(t):
    """体平均温度: 稳态抛物线的均值加余弦级数的均值。"""
    steady = TINF + Q * A / H + Q * A * A / (3 * K)
    if t == 0:
        return TINF
    lam, c = _ensure_cache()
    modes = zip(lam, c, strict=True)
    return steady + sum(
        cn * math.exp(-THALF * lamn**2 * t) * math.sin(lamn * A) / (lamn * A)
        for lamn, cn in modes
    )


_LAM = _C = None


def _ensure_cache(n_roots=60):
    global _LAM, _C
    if _LAM is None:
        _LAM = eigen_roots(n_roots=n_roots)
        _C = mode_coeffs(_LAM)
    return _LAM, _C


# ---- CSV 解析 (瞬态) ----
def read_time_axis(headers):
    """解析列头的时间轴, 返回 (times, problems)。

    times: [(t, cols)], 按导出顺序, 重复的时刻保留为独立条目; cols 把表达式名映射到
    列号。problems 为空表示时间轴正好是声明的 tlist: 多出的时刻 (tlist 重叠段) 或
    缺失的时刻都会让列表不相等。
    """
    times = []
    for i, h in enumerate(headers):
        m = re.search(r"@ t=([0-9.eE+-]+)", h)
        if not m:
            continue
        t = round(float(m.group(1)), 3)
        name = h.split(" (")[0].strip().replace("solid.", "")
        if times and times[-1][0] == t and name not in times[-1][1]:
            times[-1][1][name] = i
        else:
            times.append((t, {name: i}))
    times = [(t, cols) for t, cols in times if all(k in cols for k in ("V", "T", "sx"))]
    steps = [t for t, _ in times]
    problems = (
        []
        if steps == list(STUDY_TIMES)
        else [f"steps {steps} != declared {list(STUDY_TIMES)}"]
    )
    return times, problems


def load_native_averages(path):
    """读取 averages.csv, 返回 (values, problems)。

    values 以声明的 study 时间为键, problems 记录第一处结构问题: 文件缺失或为空、
    表头不符、形状不对、非有限值、时间与声明的 tlist 不一致、标准差为负。结构校验只
    在这里做一次, 后面的物理检查直接按时间取值。
    """
    try:
        with open(path, newline="", encoding="utf-8-sig") as f:
            rows = [row for row in csv.reader(f) if row]
    except OSError:
        return {}, ["averages.csv not written"]
    if not rows:
        return {}, ["averages.csv is empty"]
    if [cell.strip() for cell in rows[0]] != AVERAGE_COLUMNS:
        return {}, [f"header {rows[0]} is not {AVERAGE_COLUMNS}"]
    try:
        table = np.array([[float(v) for v in row] for row in rows[1:]])
    except ValueError as exc:
        return {}, [f"non-numeric value: {exc}"]
    shape = (len(STUDY_TIMES), len(AVERAGE_COLUMNS))
    if table.shape != shape:
        return {}, [f"averages.csv shape {table.shape}, expected {shape}"]
    if not np.isfinite(table).all():
        return {}, ["non-finite value in averages.csv"]
    steps = [round(t, 3) for t in table[:, 0]]
    if steps != list(STUDY_TIMES):
        return {}, [f"averages steps {steps} != declared {list(STUDY_TIMES)}"]
    if (table[:, 5] < 0).any():
        return {}, [f"negative sx std at t={steps[table[:, 5].argmin()]:g}"]
    return {t: row.tolist() for t, row in zip(steps, table, strict=True)}, []


def main():
    if len(sys.argv) < 4:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    csv_path, json_out, md_out = sys.argv[1], sys.argv[2], sys.argv[3]

    headers, rows = load_csv(csv_path)
    checks = []
    if len(rows) == 0:
        checks.append(check("data_present", False, None, "non-empty CSV", "rows"))
        return emit_report(CASE_KEY, csv_path, checks, json_out, md_out)

    # ---- time_coverage: 导出的时间步必须正好是声明的 tlist ----
    # 两个文件都缺少后期时间步时, 只比较"已有时间步"会通过, 所以先对声明本身设卡。
    times, problems = read_time_axis(headers)
    checks.append(
        check(
            "time_coverage",
            not problems,
            len(times),
            f"{len(STUDY_TIMES)} declared steps, none repeated",
            "steps",
        )
    )
    if problems:
        return emit_report(
            CASE_KEY,
            csv_path,
            checks,
            json_out,
            md_out,
            evidence={"time_problems": problems},
        )
    print(f"detected {len(times)} time steps: {[t for t, _ in times]}")

    # ---- V_linear: 所有时刻 V=V0·(x+a)/L ----
    vdevs = []
    for _t, cols in times:
        for row in rows:
            vdevs.append(abs(row[cols["V"]] - V0 * (row[0] + A) / L))
    vmax = max(vdevs)
    checks.append(
        check(
            "V_linear", vmax < 1e-4, vmax, "max|V-V0(x+a)/L| < 1e-4 V (all times)", "V"
        )
    )

    # 中轴节点 (y,z≈0 且避开端面): 1D 解只沿 x 变化, 两个 profile 检查共用。
    mids = [
        row
        for row in rows
        if abs(row[1]) < 0.02 and abs(row[2]) < 0.02 and A - abs(row[0]) > 0.02
    ]
    if not mids:
        checks.append(check("T_steady_profile", False, None, "no mid-axis nodes", "K"))
        return emit_report(CASE_KEY, csv_path, checks, json_out, md_out)

    # ---- T_steady_profile: 末时刻中平面对稳态解析解 ----
    # 对稳态解而不是对 t=6000 s 的瞬态解: 500 s 级的时间常数要求求解真的走完全程。
    last_t = STUDY_TIMES[-1]
    last_cols = times[-1][1]
    tmax = max(abs(row[last_cols["T"]] - T_steady(row[0])) for row in mids)
    checks.append(
        check(
            "T_steady_profile",
            tmax < 3.0,
            tmax,
            f"max|T(x,t={last_t:.0f})-steady| < 3 K (mid-axis)",
            "K",
        )
    )

    # ---- T_transient_profile: 中平面 (x,t) 对傅里叶余弦级数 ----
    worst_by_t = {
        t: max(abs(row[cols["T"]] - T_analytic(row[0], t)) for row in mids)
        for t, cols in times
        if t not in (0.0, last_t)
    }
    if not worst_by_t:
        checks.append(
            check("T_transient_profile", False, None, "no intermediate steps", "K")
        )
        return emit_report(CASE_KEY, csv_path, checks, json_out, md_out)
    worst_t = max(worst_by_t, key=worst_by_t.get)
    checks.append(
        check(
            "T_transient_profile",
            worst_by_t[worst_t] < 3.0,
            worst_by_t[worst_t],
            "max|T(x,t)-analytic| < 3 K (mid-axis, transient)",
            "K",
        )
    )
    checks[-1]["worst_at_t"] = worst_t

    # ---- 全局量: 用 COMSOL 原生体平均 (Average 耦合 + EvalGlobal) ----
    # 节点算术平均不是体平均: 非均匀网格上二者一阶不同。averages.csv 由
    # EcTSmCubeTransient.java 写入, 每行一个时间步, 列为原生体平均。
    avg_path = os.path.join(os.path.dirname(os.path.abspath(csv_path)), "averages.csv")
    averages, avg_problems = load_native_averages(avg_path)
    checks.append(
        check(
            "native_averages",
            not avg_problems,
            len(averages),
            f"{len(STUDY_TIMES)} finite rows on the declared steps",
            "rows",
        )
    )
    if avg_problems:
        return emit_report(
            CASE_KEY,
            csv_path,
            checks,
            json_out,
            md_out,
            evidence={"average_problems": avg_problems},
        )

    sx_avg = {t: row[2] for t, row in averages.items()}
    sy_avg = {t: row[3] for t, row in averages.items()}
    sz_avg = {t: row[4] for t, row in averages.items()}
    sx_std = {t: row[5] for t, row in averages.items()}
    t_avg = {t: row[1] for t, row in averages.items()}

    # σ_x 量级参考 (末时刻), 用于无量纲化
    ref_sigma = max(1.0, abs(sx_avg[last_t]))

    # ---- sigma_x_uniform: 原生体标准差 < 5% |σ_x| ----
    worst_std_t = max(sx_std, key=sx_std.get)
    checks.append(
        check(
            "sigma_x_uniform",
            sx_std[worst_std_t] < 0.05 * ref_sigma,
            sx_std[worst_std_t],
            "max volume std of σ_x < 5% of |mean σ_x| (final step)",
            "Pa",
        )
    )
    checks[-1]["worst_at_t"] = worst_std_t

    # ---- sigma_yz_zero: 原生体平均 σ_y, σ_z ≈ 0 ----
    syz_max = max(max(abs(sy_avg[t]), abs(sz_avg[t])) for t in sx_avg)
    checks.append(
        check(
            "sigma_yz_zero",
            syz_max < 0.1 * ref_sigma,
            syz_max,
            "max |volume mean σ_y|,|volume mean σ_z| < 10% of |mean σ_x|",
            "Pa",
        )
    )

    # ---- T_volume_average: 原生体平均 T 对解析体平均 ----
    # 解析均值同时是下面应力检查的参考值, 因此这里失败必然让应力检查失去意义。
    t_devs = {t: abs(t_avg[t] - T_mean_analytic(t)) for t in t_avg}
    t_worst_t = max(t_devs, key=t_devs.get)
    checks.append(
        check(
            "T_volume_average",
            t_devs[t_worst_t] < 0.2,
            t_devs[t_worst_t],
            "max|native volume mean T - analytic mean T| < 0.2 K",
            "K",
        )
    )
    checks[-1]["worst_at_t"] = t_worst_t

    # ---- sigma_x_analytic: 原生体平均 σ_x = -E·α·(解析体平均 T-Tref) ----
    # 1D 杆理论: σ_x 全局均值精确 = -Eα⟨ΔT⟩ (等温横截面 + 端部固定)。
    # 参考温度来自解析解, 两个原生量 (T, σ_x) 因此互相独立地校验同一条物理关系。
    devs_by_t = {
        t: abs(sx_avg[t] - (-E * ALPHA_T * (T_mean_analytic(t) - TREF))) for t in sx_avg
    }
    worst_sx_t = max(devs_by_t, key=devs_by_t.get)
    ref = max(1.0, abs(-E * ALPHA_T * (T_mean_analytic(last_t) - TREF)))
    checks.append(
        check(
            "sigma_x_analytic",
            devs_by_t[worst_sx_t] < 0.05 * ref,
            devs_by_t[worst_sx_t],
            "max|volume mean σ_x + Eα(analytic mean T - Tref)| < 5% of |σ_x|",
            "Pa",
        )
    )
    checks[-1]["worst_at_t"] = worst_sx_t

    # ---- 无 ends_fixed 显式检查 ----
    # 端部固定 (u_x=0) 已被 sigma_x_analytic 隐含验证: σ_x 均值=-Eα⟨ΔT⟩
    # 的解严格依赖 u_x(±a)=0。

    evidence = {
        "analytic": "1D slab Fourier cosine series (Robin h at x=±a) + clamped-bar "
        "σ_x=-E·α·(⟨T⟩-Tref) uniform",
        "averages": "native Average coupling + EvalGlobal, not node means",
        "geometry": "3D cube (differs from ETM1 coaxial cylinder)",
        "times": list(STUDY_TIMES),
    }
    return emit_report(CASE_KEY, csv_path, checks, json_out, md_out, evidence=evidence)


if __name__ == "__main__":
    sys.exit(main())

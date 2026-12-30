# lab — 本地验证环境

`lab/` 只做三件事：编译 `autocomsol/references/examples/` 里的 Java 参考，用
`comsolbatch` 跑通，再用 `verification/` 里的脚本独立复核数值。它不保存案例源码的
第二份副本，也不是发布物的一部分。`lab/` 与 `sweep` 不依赖 COMSOL MCP Server。

## 目录

```text
lab/
├── run.py             # 编译 / 回归 / 探针入口
├── cases.py           # 案例注册表（键 = Java 类名，单一事实源；验证脚本名由键派生）
├── verification/      # 每个案例一个验证脚本 + common.py
├── probes/            # API 契约探针（见下）
├── pyproject.toml     # numpy + scipy + ruff；用 uv 管理
├── build/             # 编译产物（ignored）
└── runs/              # 每次运行的独立目录（ignored）
```

## 命令

```powershell
# 仓库根目录
uv sync --directory lab
uv run python lab/run.py probes
uv run python lab/run.py sweep
uv run python lab/run.py sweep --all
uv run python lab/run.py sweep --keys EcSquareStationary,HtAnnulusTransient
```

- 首次需要 `uv sync --directory lab` 创建 `lab/.venv`。
- `run.py` 不导入第三方包；验证脚本使用 `lab/.venv` 的解释器，由 `run.py` 定位。
- 单案例调试也用 `sweep --keys`，不另设入口；手工跑 Java 直接用 COMSOL 原生命令。
- `runs/aggregate-summary.md` 是回归结果；每个案例自己的 `health.json/health.md`
  在 `runs/<Class>/` 下。每次运行前该案例的目录会被清空：通过状态只由本次运行的
  batch 退出码、日志错误横幅、声明的产物和验证脚本共同决定，不会复用上一次的产物。
- `cases.py` 的键同时决定 Java 源文件、编译类、运行目录 `runs/<Class>/` 和报告名；
  `verification/<snake_case>.py` 由键按 PascalCase→snake_case 派生，不单独登记。
- `lab/cases.py` 里标 `heavy=True` 的案例默认跳过，汇总里会列出跳过的键；`--all`
  才跑全量。
- PASS 判据在所有入口只有一套，见 `autocomsol/references/execution.md` 的 batch
  success criteria；探针额外要求 stdout 出现 `PROBES PASS` 且没有 `PROBE ... FAIL`。
- 探针不保存 `.mph`；声明的产物按 `run.py` 传入的路径检查。
- 验证脚本用 numpy 和 scipy（求根、Bessel 函数），依赖声明在 `pyproject.toml`、
  版本锁在 `uv.lock`。

## Python 代码风格

```powershell
# 在 lab/ 目录
uv run ruff format .
uv run ruff format --check .
uv run ruff check .
```

- ruff 同时是 formatter 和 linter，配置在 `lab/pyproject.toml`：`line-length = 88`、
  `target-version = "py311"`，规则集 `F,W,I,UP,B,SIM,RUF`（未启用 `E`，行长交给
  formatter）。
- 版本在 `dev` 依赖里精确锁定（`ruff==0.17.5`）：格式由版本决定，同一棵树不能因为
  机器不同长出不同 diff。
- 忽略 `E501`（代码宽度交给 formatter，中文说明行 formatter 拆不了）和 `RUF001-003`
  （中文全角标点被判成 ASCII 同形字）。
- `scratch/`、`runs/`、`build/` 不在检查范围内。

## 本机环境

COMSOL v2027 的 `comsolcompile` / `comsolbatch` 位于 `bin/win64`，已在 PATH 中；
也可用 `COMSOL_COMPILE` / `COMSOL_BATCH` 指定。编译器、`-np`、batch 判据和 launcher
限制的结论只在发布文档维护：`autocomsol/references/execution.md`；
`SolidMechanics` 的瞬态默认行为在 `autocomsol/references/physics/solid-mechanics.md`。lab 的
代码和本文档引用这些结论，不另抄一份。

- 案例之间串行，单案例内部并行。重型案例按 `lab/cases.py` 的标记默认跳过。
- `runs/` 每次只判本次产物；不要用旧 `out.mph` 或 `field.csv` 解释当前失败。

## 探针

`probes/` 放回答 API 问题的小程序：契约层查 feature 类型、键名、合法取值、默认值；
行为层用一个有解析解的最小模型证明该调用真的生效。行为层探针会求解，但只解百级到
万级自由度的小模型，并且一个模型同时回答多个问题：3D 导热块同时给出命名边界选择、
对流环境温度、原生边界平均、体平均与积分、点值以及 `Data`/`Image` 导出。

探针结论写进对应的 `autocomsol/references/*.md`，并在条目末尾标注探针或案例证据；
精确 COMSOL 版本在 `autocomsol/SKILL.md` 统一声明，不留单独台账。`ProbeSuite` 每行输出
单次耗时，便于发现变慢的探针。

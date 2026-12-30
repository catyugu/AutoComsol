# lab — 本地验证环境

`lab/` 只做三件事：编译 `autocomsol/references/examples/` 里的 Java 参考，用
`comsolbatch` 跑通，再用 `verification/` 里的脚本独立复核数值。它不保存案例源码的
第二份副本，也不是发布物的一部分。`lab/` 与 `sweep` 不依赖 COMSOL MCP Server；官方 MCP
的连接、工具和 Java shell 验证见 `autocomsol/references/mcp.md`。

## 目录

```text
lab/
├── run.py             # 编译 / 回归 / 探针入口
├── cases.py           # 案例注册表（键 = Java 类名，单一事实源）
├── verification/      # 每个案例一个验证脚本 + common.py
├── probes/            # API 契约探针（见下）
├── pyproject.toml     # numpy + scipy + ruff；用 uv 管理
├── build/             # 编译产物（ignored）
└── runs/              # 每次运行的独立目录（ignored）
```

## 命令

```powershell
uv sync                                   # 首次：创建 lab/.venv
uv run python run.py probes               # API 契约探针：一次 COMSOL 进程内跑完全部探针
uv run python run.py sweep                # 常规回归：编译 + 逐案例运行 + 验证 + 汇总
uv run python run.py sweep --all          # 完整集成回归：含 heavy 案例
uv run python run.py sweep --keys EcSquareStationary,TRingTransient
```

单案例调试也用 `sweep --keys`，不另设入口；手工跑 Java 直接用 COMSOL 原生命令。

`runs/aggregate-summary.md` 是回归结果；每个案例自己的 `health.json/health.md`
在 `runs/<Class>/` 下。每次运行前该目录会被清空：**通过状态只由本次运行的
batch 退出码、日志错误横幅、声明的产物和验证脚本共同决定**，不会复用上一次的产物。

- `lab/cases.py` 里标 `heavy=True` 的案例默认跳过，汇总里会列出跳过的键；`--all`
  才跑全量。
- PASS 判据在所有入口只有一套：batch 退出码 0、batch log 不含
  `/*****Error********/`、声明的产物全部存在、验证脚本 PASS。探针额外要求 stdout
  出现 `PROBES PASS` 且没有 `PROBE ... FAIL`。
- 探针不保存 `.mph`，只声明 `thermal.csv` 和 `thermal.png` 两个产物。
- 验证脚本用 numpy 和 scipy（求根、Bessel 函数），依赖声明在 `pyproject.toml`、
  版本锁在 `uv.lock`；`uv sync` 之后 `run.py` 只用 `lab/.venv` 里的解释器。

## Python 代码风格

```powershell
uv run ruff format .          # 格式化
uv run ruff format --check .  # 只检查，不写文件
uv run ruff check .           # 静态检查
```

- ruff 同时是 formatter 和 linter，配置在 `lab/pyproject.toml`：`line-length = 88`、
  `target-version = "py311"`，规则集 `F,W,I,UP,B,SIM,RUF`（未启用 `E`，行长交给
  formatter）。
- 版本在 `dev` 依赖里精确锁定（`ruff==0.17.5`）：格式由版本决定，同一棵树不能因为
  机器不同长出不同 diff；0.17.6 在本机无法创建缓存临时文件（os error 5），所以未升级。
- 忽略 `E501`（代码宽度交给 formatter，中文说明行 formatter 拆不了）和 `RUF001-003`
  （中文全角标点被判成 ASCII 同形字）。
- `scratch/`、`runs/`、`build/` 不在检查范围内。

## 本机环境（COMSOL v2027）

- `comsolcompile` / `comsolbatch` 位于 COMSOL v2027 的 `bin/win64`，已在 PATH 中；也可用
  `COMSOL_COMPILE` / `COMSOL_BATCH` 指定。
- 编译必须用 COMSOL 自带 javac（`<root>/java/win64/jre/bin/javac.exe`）：v2027 内置 JRE 21，
  系统 JDK 23 产出的 class 版本 67 会被拒绝（"only recognizes up to 65.0"）。
- `-np` 必须是显式核数，默认 `min(8, os.cpu_count())`，可用 `COMSOL_NP` 覆盖。`-np auto`
  在 v2027 上仍会变成非法 JVM 选项 `-XX:ParallelGCThreads=auto`，启动失败且不写 batch log。
- `comsolbatch.ini` 固定 `-Xmx2g`；三场耦合的重型案例在 LU 分解时可能触及内存上限。
- 重型案例 `EcTSmCubeTransient` 的 `SolidMechanics` 必须设 `StructuralTransientBehavior=Quasistatic`；v2027 默认 `IncludeInertia` 会解析弹性波，使自适应步长极小，并在约 54 s 触发 PARDISO 迭代细化报错。设置后默认 Segregated 求解器下，0..500 s 单区间 8 项检查 PASS（约 113 s，level-4 网格）。不要用新的 Direct 节点替换生成的 `d1`/`d2`：生成的节点是 PARDISO，新节点默认是 MUMPS，替换会改变求解器后端并显著变慢。常规 `sweep` 仍跳过重型案例。
- 案例之间串行，单案例内部并行。

## 探针

`probes/` 放回答 API 问题的小程序：契约层查 feature 类型、键名、合法取值、默认值；
行为层用一个有解析解的最小模型证明该调用真的生效。行为层探针会求解，但只解百级到
万级自由度的小模型，并且一个模型同时回答多个问题：3D 导热块同时给出命名边界选择、
对流环境温度、原生边界平均、体平均与积分、点值以及 `Data`/`Image` 导出。

探针结论写进对应的 `autocomsol/references/*.md`，并在条目末尾标注证据（探针名 + COMSOL
版本），不留单独台账。`ProbeSuite` 每行输出单次耗时，便于发现变慢的探针。

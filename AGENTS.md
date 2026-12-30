# AGENTS

## 项目定位

AutoComsol 不是仿真软件，也不是 COMSOL 的二次封装，而是一个让 Agent 正确、高效使用 COMSOL
原生能力的知识库。核心资产是经过本机验证、可迁移的建模知识；Java 案例是知识的证据和
组合演示。交互路径使用 COMSOL 官方 MCP Server，离线路径使用原生 Java API；两者共用同一套
模型 API 知识。

## 目录

- `autocomsol/` — 发布物：`SKILL.md` 与按 COMSOL 功能层次组织的 `references/`；物理场主题在
  `references/physics/`。
- `lab/` — 本地验证：编译 `references/examples/`、跑 `comsolbatch`、独立复核数值、运行 API
  契约探针。
- `playground/` — 尚未定型的实验；不稳定之前不进仓库。

## 单一事实源

- 一条知识只写一处：API 用法进 `references/` 的主题文件，案例只演示组合。
- 每条知识写清语义、最小用法、非显然的约束和验证证据（探针或案例；精确 COMSOL 版本在
  `SKILL.md` 统一声明，不在每条重复）。简单 API 用表格式条目承载；只有复杂或易错的能力才
  展开成完整小节。
- 证据等级只在 `verification.md` 定义；API 查证方法在 `api-evidence.md`；物理场接口和特性在
  `references/physics/<field>.md`。
- 发布物不得依赖 `lab/` 才能使用；`lab/` 只消费发布物。
- 案例源码只在 `autocomsol/references/examples/` 存在一份；`lab/` 直接编译它。
- 案例清单的唯一来源是 `lab/cases.py`。
- 不写月度台账、证据索引、命令抄本：结论进 recipe，过程交给 git 历史。

## 案例纪律

- 保留条件：独特 API 模式或独特验证方法。仅物理场景不同、API 覆盖与既有案例重合的不入库。
- 命名 `<Physics><Problem>[<Qualifier>]<Study>`：Physics 是参与建模的 COMSOL 物理接口
  缩写按大写驼峰连续拼接，已注册接口的前缀见 `autocomsol/references/physics.md` 的
  Case prefix 列（计划中的 Laminar Flow 为 `Lf`、Pressure Acoustics 为 `Pa`）。
  Problem 是几何对象或经典物理问题（`CoaxialCylinder`、`DielectricSlab`、`Annulus`、
  `Slab`），Qualifier 是有区分价值的特征（`Nonlinear`）。Study 是规范词表且始终在最后：
  `Stationary`、`Transient`、`FrequencyDomain`、`Eigenfrequency`、`Eigenvalue`、
  `LinearBuckling`；`Sweep` 是参数或频率扫描配置，不进名称。
- 物理接口名、COMSOL 模型标签（`ec`/`ht`/`solid`）、Java API 接口键
  （`ConductiveMedia`/`HeatTransfer`/`SolidMechanics`）和主要求解变量
  （`V`/`T`/`u, v, w`）沿用 COMSOL 约定，不为仓库内部命名统一而改动。
- 案例标识只有 Java 类名一个事实源；验证脚本名由类名按 PascalCase→snake_case 派生，
  运行目录、报告名同样由类名派生。
- 分层：`analytic/` 有解析解验证；`physical/` 只有流程可运行与物理合理性。
  API 演示型知识用探针承载，不新增案例层。

## 探针纪律

- 未验证的 API 字符串先探针（`lab/probes/`），再进案例。
- 契约层（`hasProperty` / `getAllowedPropertyValues` / `getString`）证存在与默认值；
  行为层（有解析解的最小模型）证有效性。契约层合法不等于生效。
- 探针结论先写进对应 recipe，探针本身可以删除。
- 断言要证事实本身：比较 `getNDomains() == 1`，不要比较数组长度；`NaN` 参与的
  `Math.abs(x) > tol` 恒为假，写成 `!(Math.abs(x) <= tol)`。

## 回归

- 入口：`uv run python lab/run.py sweep`（常规，跳过 heavy）、`sweep --all`（全量）、
  `probes`（API 契约）；环境细节见 `lab/README.md`。
- 每次运行清空运行目录；PASS = 本次 batch 退出码 0 + 日志无错误横幅 + 声明的产物全部存在 +
  验证脚本 PASS。任何一项缺失都算 FAIL，不复用上一次的产物。
- COMSOL 在 Java 异常后仍返回 0，只在 batch log 里写 `/*****Error********/`；判 PASS 必须扫
  这个条目，不能只看退出码。
- 重型集成案例在 `lab/cases.py` 里标 `heavy`，默认 sweep 跳过；`sweep --all` 覆盖全部。
- 目标 COMSOL 版本是 v2027（当前本机 2027.0.0.305）。文档只记录已在本机 v2027 验证的结论；
  新的 API 先探针再入库。
- MCP 是官方 Server 的使用路径，不新增 MCP 客户端、自身 MCP Server 或对 COMSOL 的封装；
  `lab/` 和 `sweep` 不依赖 MCP。交互路径见 `autocomsol/references/mcp.md`，批处理见
  `autocomsol/references/execution.md`。

## 文档

- 面向 Agent 的 `references/` 用英文；项目维护说明用中文。
- Markdown 代码块标注语言。
- 证据写清方法和精确 COMSOL 版本，但版本声明集中在 `SKILL.md`；API 来源、配置正确性、
  行为正确性和数值正确性分开表述（等级定义见 `autocomsol/references/verification.md`，
  API 查证见 `autocomsol/references/api-evidence.md`）。

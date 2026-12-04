# AGENTS

## 项目定位

AutoComsol 不是仿真软件，也不是 COMSOL 的二次封装，而是一个让 Agent 正确、高效使用 COMSOL
原生 Java API 的知识库。核心资产是经过本机验证、可迁移的建模知识；Java 案例是知识的证据和
组合演示。

## 目录

- `autocomsol/` — 发布物：`SKILL.md` 与按 COMSOL 功能层次组织的 `references/`。
- `lab/` — 本地验证：编译 `references/examples/`、跑 `comsolbatch`、独立复核数值。
- `playground/` — 尚未定型的实验；不稳定之前不进仓库。

## 单一事实源

- 一条知识只写一处：API 用法进 `references/` 的主题文件，案例只演示组合。
- 每条 recipe 四段：语义、最小用法、非显然的约束、验证证据（探针或案例 + 日期 + COMSOL 版本）。
- 案例源码只在 `autocomsol/references/examples/` 存在一份；`lab/` 直接编译它。
- 案例清单的唯一来源是 `lab/cases.py`。
- 不写月度台账、证据索引、命令抄本：结论进 recipe，过程交给 git 历史。

## 案例纪律

- 保留条件：独特 API 模式或独特验证方法。仅物理场景不同、API 覆盖与既有案例重合的不入库。
- 命名 `<物理场缩略名><模型概述><Study类型>`；缩略名 Es/Ec/T/Sm/EcT/TSm/EcTSm/Emw，
  细节见 `autocomsol/references/case-naming.md`。
- 分层：`analytic/` 有解析解验证；`physical/` 只有流程可运行与物理合理性。
  API 演示型知识用探针承载，不新增案例层。

## 探针纪律

- 未验证的 API 字符串先探针（`lab/probes/`），再进案例。
- 契约层（`hasProperty` / `getAllowedPropertyValues` / `getString`）证存在与默认值；
  行为层（有解析解的最小模型）证有效性。契约层合法不等于生效。
- 探针结论先写进对应 recipe，探针本身可以删除。

## 回归

- 唯一入口：`uv run python lab/run.py sweep`（环境细节见 `lab/README.md`）。
- 每次运行清空运行目录；PASS = 本次 batch 退出码 0 + 日志无错误标志 + 导出文件存在 +
  验证脚本 PASS。任何一项缺失都算 FAIL，不复用上一次的产物。
- 日常回归覆盖轻量案例；重型集成案例单独跑，不阻塞 API 知识修改。

## 文档

- 面向 Agent 的 `references/` 用英文；项目维护说明用中文。
- Markdown 代码块标注语言。

---
name: autocomsol
description: Design, inspect, modify, solve, and validate COMSOL Multiphysics v2027 models through the official COMSOL MCP Server's Java shell or the native Java API with comsolcompile and comsolbatch. Use when choosing physics interfaces, materials, selections, geometry, meshes, studies, results, or when validating an API string or a simulation result.
---

# AutoCOMSOL

AutoCOMSOL drives COMSOL Multiphysics v2027 from COMSOL's native API. The same
model API runs in the MCP Java shell and in a compiled Java class; only the
entry point, session state, file access and failure reporting differ. A
delivered model must open and remain editable in COMSOL Desktop.

Verified against COMSOL 2027.0.0.305; API names and availability vary by
version and licensed modules.

## Choose how to run

- **Read-only or change:** a question about an open model is read-only. Do not
  modify or re-solve unless the user asks.
- **In place or as source:** edit an open model through MCP `java-shell`. Use a
  Java class with `comsolbatch` when the model must be reproducible, maintained
  as source, run unattended, or no MCP client is available.
- **Solve or not:** solve only when the change affects the solution or the user
  asks. A parameter change on a solved model is a change plus a re-solve of the
  affected study, not a rebuild.

MCP needs a Multiphysics Server and a connected Desktop client; the Java path
covers the same API without them. See `references/mcp.md` and
`references/execution.md`.

## Always follow

- Use native mechanisms: parameters, named selections, material property groups,
  coupling nodes and a saved model. Do not keep a second simulation definition in
  Java.
- Never invent API strings; establish them before writing
  (`references/api-evidence.md`).
- Keep claim levels separate: a successful `set` or a converged solve proves
  neither behavior nor numerics (`references/verification.md`).
- Never change physics, constraints, properties or accuracy to make a check
  pass; label any diagnostic simplification.
- Report what was run, skipped or left unverified. No credentials or
  machine-specific paths. The skill ships no runtime or wrapper.

## Workflow

1. Resolve the request into physics, geometry, materials, boundary conditions,
   study, inputs, outputs and acceptance criteria.
2. Inspect the current model state before editing.
3. Read only the topics for the capabilities you will use.
4. Establish undocumented API strings at the cheapest sufficient level.
5. Build with native mechanisms; check entity counts, bindings, material
   coverage and physics nodes.
6. Verify cheap behavior, then solve at the target scale and read the log.
7. Evaluate on the intended dataset and verify at the required level.
8. Save, export only what is needed, and report assumptions, results and
   unverified items.

## Reference routing

| Knowledge                                                                      | Read                                           |
| ------------------------------------------------------------------------------ | ---------------------------------------------- |
| MCP connection, tools, Java shell state, model identity, file access, recovery | `references/mcp.md`                            |
| Compile, run and judge a Java batch                                            | `references/execution.md`                      |
| Eliminate API uncertainty; read defaults; contract versus behavior             | `references/api-evidence.md`                   |
| Evidence levels, independent checks, convergence, diagnosis                    | `references/verification.md`                   |
| Parameters, geometry primitives, work planes, booleans                         | `references/model-geometry.md`                 |
| Selections                                                                     | `references/selections.md`                     |
| Geometry-probing fallback (only when no native selection applies)              | `references/geometry-selection.md`             |
| Materials, property groups, multi-material and nonlinear properties            | `references/materials.md`                      |
| Physics registry: `physics.md`; field topics under `references/physics/`       | `references/physics.md`, `references/physics/` |
| Coupling nodes                                                                 | `references/multiphysics.md`                   |
| Mesh and element order                                                         | `references/mesh-discretization.md`            |
| Study steps, parametric sweeps, solver sequence                                | `references/study-solver.md`                   |
| Datasets, evaluations, exports                                                 | `references/results.md`                        |

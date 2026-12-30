---
name: autocomsol
description: Design, inspect, modify, solve, and validate COMSOL Multiphysics v2027 models through the official COMSOL MCP Server and its Java shell, or through the native Java API with comsolcompile and comsolbatch. Use when creating or editing a COMSOL simulation, choosing physics interfaces, boundary conditions, or materials, building geometry and selections, meshing, configuring studies and solvers, evaluating or exporting results, or deciding how to validate a model numerically.
---

# AutoCOMSOL

A knowledge base for driving COMSOL Multiphysics v2027 from its native API. Two
execution surfaces are covered: the official COMSOL MCP Server for interactive
work in a connected Desktop session, and the Java API compiled and run with
COMSOL's own tools for reproducible, unattended work. The delivered model must
open in COMSOL Desktop and remain editable there.

## Choose the execution path

| Path              | Use it when                                                                                                                   | Do not use it for                                                                       |
| ----------------- | ----------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| Interactive MCP   | A model is open or the user wants to inspect, modify, or explore the current model, and frequent small feedback matters       | A long-lived deliverable that must be reproducible from source without a running client |
| Reproducible Java | Building a model from scratch that will be maintained as source, a regression experiment, or many structurally similar models | A one-off edit of an open model that does not need a separate Java project              |
| Batch             | Unattended solve, regression, large parameter sweeps, heavy simulations, or an environment without MCP or a Desktop client    | Interactive exploration or small read-only checks                                       |
| Inspection only   | Explaining an existing model, checking errors, reviewing materials, selections, boundary conditions, or solvers               | Changes the user did not ask for                                                        |

- Choose the lowest-cost path that satisfies the delivery. A simple parameter
  change does not require a from-scratch rebuild, and a model with a trusted
  solution does not need to be re-solved.
- MCP availability is an option, not a prerequisite. The Java batch path stays
  complete and reproducible without the MCP Server.
- Do not turn an interactive modification into a separate Java project unless
  the user asks for source or expects long-term maintenance.
- If the user has a model open and asks a question about it, start with
  read-only queries and do not modify or re-solve it.

## Modeling workflow

1. Resolve the request into physics, geometry, materials, boundary conditions,
   study type, inputs, outputs, and acceptance criteria.
2. Identify the current model and its state before editing: tag, parameters,
   components, physics, materials, mesh, studies, and existing results.
3. Choose the execution path from the table above.
4. Read the reference topic for each capability you will use; do not copy a
   whole case as a template.
5. Validate any API string that is not already documented at the lowest cost
   that removes the uncertainty (`references/api-evidence.md`).
6. Create or modify the model with COMSOL-native mechanisms.
7. Check the configuration: geometry entities, selection bindings, material
   assignments, physics features, and the model-tree structure.
8. Verify a cheap behavior with a small model before paying for a large solve.
9. Run the target-scale solve and read its status, log, and convergence.
10. Evaluate the result independently and verify it at the level the claim
    requires (`references/verification.md`).
11. Save the model, export only what the deliverable needs, and report the
    assumptions, the result, and anything not verified.

Trim this workflow to the task. A simple modification may only need steps 2,
4, 6, 7, 9, 10, and 11. A read-only inspection may need only steps 2 and 10.

## Key principles

- Prefer native COMSOL mechanisms: parameters for physical dimensions, named
  and geometry-origin selections over entity numbers, material property groups
  over Java constants, coupling operators and native results over exported
  arrays, and a saved model that a human can edit.
- Do not keep a second copy of the simulation definition in Java: whatever
  COMSOL can hold — parameter, selection, material, study, solver setting —
  COMSOL holds.
- Do not invent interface names, feature tags, property keys, enum values,
  variables, or MCP tool names. Existence, configuration, behavior, and
  numerical correctness are separate evidence levels; a successful `set` is
  not behavior evidence and a converged solve is not numerical evidence.
- Do not silently change the physics to obtain a passing result: do not change
  boundary conditions, constraints, material properties, accuracy, study type,
  or the model scale just to make a check pass. Keep a diagnostic simplification
  clearly separate from the delivered model.
- Report what was solved and what was not: a failed case, a skipped heavy case,
  and a blocked capability are not passes.
- Never write credentials, machine-specific paths, or user data into the
  repository or the deliverable.
- The skill ships no runtime, launcher, installation path, or wrapper script.
  It uses COMSOL's own commands, jars, and MCP Server.

## Execution-context rules

- **MCP:** the server exposes a small tool set; model operations are Java API
  calls in `java-shell`. The built-in `model` is the model open in the
  connected client. Models created with `createModel()` are not activated
  automatically; keep the returned variable or use `getModel(tag)`. The shell
  state is lost when the active client model is switched or closed. See
  `references/mcp.md` for file paths in the shell.
- **Java batch:** a `public` class with `public static void main(String[])`
  compiled by the bundled javac against `com.comsol.api_*.jar` and run with
  `comsolbatch`. A Java exception still exits 0 and writes an error banner in
  the batch log; the exit code alone is not a pass. See `references/execution.md`.
- **Same API, different entry:** material, geometry, physics, selection, and
  study calls are the same in both paths. Only the entry point, state lifetime,
  file access, and failure reporting differ; do not duplicate the API topics.

## Reference routing

- Model parameters, geometry primitives, work planes, extrusions, revolves,
  arrays, booleans: `references/model-geometry.md`.
- Named selections, geometry-origin and cumulative selections, binding them to
  physics and materials: `references/selections.md`.
- Entity classification from geometry information (fallback only):
  `references/geometry-selection.md`.
- Materials, property groups, multi-material assignment, nonlinear properties:
  `references/materials.md`.
- Physics interfaces, boundary and load features, variable names, defaults:
  `references/physics.md`.
- Coupling nodes: `references/multiphysics.md`.
- Meshes, local sizing, element order: `references/mesh-discretization.md`.
- Study steps, solver limits, core counts: `references/study-solver.md`.
- Datasets, plot groups, native evaluations, exports: `references/results.md`.
- COMSOL MCP Server: connection, tools, Java shell context, model identity,
  file access, state recovery, comparison with batch: `references/mcp.md`.
- Compiling, batching, judging a batch run, failure injection:
  `references/execution.md`.
- Acceptance checks, evidence levels, numerical verification and diagnosis:
  `references/verification.md`.
- Validating an unknown API string and choosing the cheapest evidence route:
  `references/api-evidence.md`.

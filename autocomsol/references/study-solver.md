# Study and solver configuration

This file covers study step strings, their time and frequency lists, the solver sequences a normal model actually needs, and the measured batch limits.

## Study steps

One study container holds the steps; the step type string is the second argument of `create`.

| Step type string | Tag convention | Key properties                   |
| ---------------- | -------------- | -------------------------------- |
| `Stationary`     | `stat`         | none used by the reference cases |
| `Transient`      | `time`         | `tlist`                          |
| `Eigenfrequency` | `eig`          | `neigsactive`, `neigs`           |
| `Frequency`      | `freq`         | `plist`, `punit`                 |

```java
// steady
model.study().create("std1");
model.study("std1").create("stat", "Stationary");
model.study("std1").run();

// time dependent: the step string is Transient, not TimeDependent
model.study().create("std2");
model.study("std2").create("time", "Transient");
model.study("std2").run();
```

- `TimeDependent` is not a registered step type; the transient step is `Transient`.
- The tag is free and only has to be unique inside its study; the reference cases use `stat`, `time`, `eig`, `freq`.
- Study creation comes after geometry, materials, physics and mesh in every case; nothing in the study creates or rebuilds those.

Evidence: EcSquareStationary, TRingTransient, SmCantileverEigenfrequency, EmwSlabSweepFrequency, COMSOL 2027.0.0.305.

## Stationary step

A steady model needs the step and nothing else: the default solver sequence, the solver and the solution dataset all come from `run()`.

```java
model.component("comp1").mesh("mesh1").run();
model.study().create("std1");
model.study("std1").create("stat", "Stationary");
model.study("std1").run();
```

- No property is written on a `Stationary` step in any reference case; creating it and running it is the whole configuration.
- Every reference case builds the mesh explicitly with `mesh("mesh1").run()` before the study; none relies on the study to mesh.
- `run()` assembles, solves and stores the solution dataset that later plot groups and exports bind as `dset1` (results.md).
- The nonlinear material case runs on the same step with no extra configuration: a temperature-dependent conductivity is solved by the step as created (`TmSlabNonlinear`).

Evidence: EcSquareStationary, TmSlabNonlinear (nonlinear material on a plain Stationary step), EcTSmBusbarStationary (three physics on one step), COMSOL 2027.0.0.305.

## Study type by case

The study type follows the physics question, not the module.

| Study type       | Cases                                                                                                    |
| ---------------- | -------------------------------------------------------------------------------------------------------- |
| `Stationary`     | EcSquareStationary, EcTCylinderStationary, TmSlabNonlinear, SmPlateHoleStationary, EcTSmBusbarStationary |
| `Transient`      | TRingTransient, EcTSmCubeTransient                                                                       |
| `Eigenfrequency` | SmCantileverEigenfrequency                                                                               |
| `Frequency`      | EmwSlabSweepFrequency                                                                                    |

- Structurally identical models differ only in the step: the electro-thermal cylinder is `Stationary`, the electro-thermal-structural cube is `Transient`.

Evidence: the registered cases in the reference examples, COMSOL 2027.0.0.305.

## Time list (`tlist`)

The transient step writes its output times as one or more `range` segments.

```java
model.study("std1").create("time", "Transient");
model.study("std1").feature("time").set("tlist", "range(0,100[s],500[s])");
model.study("std1").run();
```

- Segments are concatenated with spaces; each `range(start, step, end)` may carry units, and the unit may be written once per segment (`range(1000,1000,2000[s])`).
- Segments must not overlap. Start each segment one step after the previous one's last value.
- `EcTSmCubeTransient` uses a single 0..500 s segment; the analytic transient profile is checked on the stored times.
- The generated `Time` node reports `maxstepbdf=0.1` and `initialstepbdf=0.001`; the 0..500 s heavy log takes 50 s steps after the initial ramp. That is a BDF step cap, not a structural time scale; check `StructuralTransientBehavior` first for a structural transient (physics.md).

Evidence: EcTSmCubeTransient (single segment, 6 stored steps) and TRingTransient (two segments) on COMSOL 2027.0.0.305.

## Frequency list (`plist`, `punit`)

The frequency step sweeps a range given in the unit named by `punit`.

```java
model.study().create("std1");
model.study("std1").create("freq", "Frequency");
model.study("std1").feature("freq").set("plist", "range(f_min,f_step,f_max)");
model.study("std1").feature("freq").set("punit", "GHz");
model.study("std1").run();
```

- `plist` is an expression string, so parameters and their units enter directly; `f_min`/`f_step`/`f_max` stay in the parameter table.
- `punit` is the unit of the list (`GHz` here) and must match what the reader of the exported CSV expects.
- Every frequency produces its own solution in the dataset, so a `Data` export of that dataset covers all of them (results.md).

Evidence: `EmwSlabSweepFrequency` (2-3 GHz, 0.1 GHz step, Fabry-Perot comparison at every frequency), `TRingTransient` (two segments); COMSOL 2027.0.0.305.

## Eigenfrequency count (`neigsactive`, `neigs`)

The number of requested modes is set by a pair of keys, and `neigsactive` is an on/off switch.

```java
model.study("std1").create("eig", "Eigenfrequency");
model.study("std1").feature("eig").set("neigsactive", "on");
model.study("std1").feature("eig").set("neigs", "4");
model.study("std1").run();
```

- `neigsactive` takes `"on"` or `"off"`; `"log"` is rejected.
- Write both keys: the reference case writes the pair to fix the mode count at four.
- Read the mode frequencies through a `PlotGroup1D` + `Global` plot of `freq`, not from the solver log (results.md).

Evidence: SmCantileverEigenfrequency (four modes, degenerate first bending pair), COMSOL 2027.0.0.305.

## Solver sequences: `createAutoSequences`

`study.run()` builds and solves the sequence it needs; an explicit solver sequence is optional for a normal model.

```java
model.study().create("std1");
model.study("std1").create("stat", "Stationary");
model.study("std1").createAutoSequences("sol"); // creates sol1
model.study("std1").run(); // solves; reuses the sequence
```

- The accepted type token is not the English name: `"sol"` (solver sequence) and
  `"all"` (solver and job sequences) materialize `sol1`; `"SolverSequence"` and
  `"stat"` are silent no-ops, and nothing is reported. `"jobs"` is the other
  token for job sequences.
- After `createAutoSequences("sol")`, read the tag from `model.sol().tags()`;
  `getSolverSequences("sol")` returned an empty list in the same state.
- `study.run()` is sufficient for a normal model. Generate a sequence only when
  a solver setting cannot be expressed on the study step; then modify the
  sequence and finish with `study.runNoGen()` so the generated sequence is
  used instead of being regenerated.
- The solver tree is hierarchical and its tags are generated. Find a node by
  `getType()` (`"Time"`, `"Segregated"`, `"SegregatedStep"`, `"Iterative"`,
  `"Direct"`) and read a segregated step's variable group with
  `getStringArray("segvar")` and its linear solver with `getString("linsolver")`.
  A `SegregatedStep` can be repointed with
  `step.set("linsolver", directNodeTag)`.

Evidence: v2027 solver-tree probes: `createAutoSequences("sol")` creates `sol1`
while `"SolverSequence"` and `"stat"` leave the solver list empty; the generated
3D three-physics transient sequence is Segregated with `comp1_V` on an iterative
multigrid node, `comp1_T` and `comp1_u` on Direct PARDISO nodes; COMSOL
2027.0.0.305.

## Structural transient behavior and solver symptoms

`SolidMechanics` defaults to `StructuralTransientBehavior=IncludeInertia` in v2027; for a slow thermal load the fix is `Quasistatic` (see `physics.md`). In `EcTSmCubeTransient` the inertial system made the transient solver resolve elastic waves and take tiny adaptive steps. The default batch run failed near 54 s with the log banner `/*****Error********/` and:

```text
Warning: In Solid Mechanics:
There was an error message from the linear solver.
The relative error (0.0025) is greater than the relative tolerance.
```

The generated direct nodes `d1`/`d2` are PARDISO. Replacing them with a fresh `Direct` node is a solver-backend change: a new node defaults to MUMPS. That replacement hides the refinement error but is much slower and is not a fix. The physics setting is the actual repair: with `StructuralTransientBehavior=Quasistatic`, the single 0..500 s case passes 8 checks in about 113 s at the level-4 mesh, with the generated PARDISO nodes unchanged.

The solver tree remains useful for diagnosis: find the `Time` and `Segregated` nodes by type and read each `SegregatedStep`'s `segvar` and `linsolver`; do not infer the failing group from the physics name in the warning alone.

Evidence: the default batch log, the v2027 solver-tree probe (`d1.linsolver=pardiso`, `d2.linsolver=pardiso`, a new Direct node `linsolver=mumps`, both with `iterrefine=on`), and the `EcTSmCubeTransient` full verification on COMSOL 2027.0.0.305.

## Batch core count (`-np`)

The solver core count is a mandatory explicit integer.

```text
comsolbatch -inputfile EcSquareStationary.class -outputfile out.mph -batchlog batch.log -stoptime 600 -np 8 EcSquareStationary.mph field.csv
```

- `-np` must be a number; any other value (`-np auto`) is turned into an invalid JVM option `-XX:ParallelGCThreads=<value>`, the launcher hangs before writing a batch log, and the failure surfaces as a misleading "export missing".
- The lab default is `min(8, os.cpu_count())` (logical cores), overridable with the `COMSOL_NP` environment variable.
- Regular cases take roughly 20-46 s each on v2027 with the lab's 8 cores; the heavy three-physics transient passes in about 113 s but remains marked heavy because it is the largest.
- `-stoptime <seconds>` bounds the wall time of one batch invocation; the lab uses 600 s for every case.
- Cases run one at a time, because the largest needs about 4 GB resident memory and parallel cases would contend for it.

Evidence: lab batch runner measurements, regular cases and the heavy case; COMSOL 2027.0.0.305.

## Solver memory and time limits

`comsolbatch.ini` pins the Java heap at 2 GB.

```text
# <COMSOL root>/bin/win64/comsolbatch.ini
-Xmx2g
```

- The heap is fixed at `-Xmx2g`: a three-field coupled case can exceed it during LU factorization and run out of memory, so such cases stay out of the daily regression.
- The largest case that does run in the sweep peaks near 4 GB resident memory, well above the 2 GB heap.
- On a transient PARDISO timeout, reduce the mesh and the number of time steps rather than raising the limit.
- The batch log carries the out-of-memory and timeout signals; check its flags before trusting a run (execution.md).

Evidence: lab environment notes, `comsolbatch.ini` (`-Xmx2g`), and the heavy case's solver log; COMSOL 2027.0.0.305.

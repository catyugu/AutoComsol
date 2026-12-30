# Study and solver configuration

## Study steps

One study container holds the steps; the step type string is the second argument
of `create`.

| Step type string | Tag convention | Key properties                   |
| ---------------- | -------------- | -------------------------------- |
| `Stationary`     | `stat`         | none used by the reference cases |
| `Transient`      | `time`         | `tlist`                          |
| `Eigenfrequency` | `eig`          | `neigsactive`, `neigs`           |
| `Frequency`      | `freq`         | `plist`, `punit`                 |
| `Parametric`     | `param`        | `pname`, `plistarr`, `punit`     |

```java
model.study().create("std1");
model.study("std1").create("stat", "Stationary");
model.study("std1").run();

model.study().create("std2");
model.study("std2").create("time", "Transient");
model.study("std2").run();
```

- `TimeDependent` is not a registered step type; the transient step is
  `Transient`.
- The tag is free and only has to be unique inside its study. The cases use
  `stat`, `time`, `eig`, `freq`.
- Study creation comes after geometry, materials, physics and mesh; nothing in
  the study creates or rebuilds those.
- A `Stationary` step needs no property: the default solver sequence, solver and
  solution dataset come from `run()`. A nonlinear material solves on the same
  step as created.
- Every reference case builds the mesh explicitly with `mesh("mesh1").run()`
  before the study; none relies on the study to mesh.
- `run()` assembles, solves and stores the solution dataset that later plot
  groups and exports bind as `dset1` (`results.md`).

## Time list (`tlist`)

```java
model.study("std1").create("time", "Transient");
model.study("std1").feature("time").set("tlist", "range(0,100[s],500[s])");
model.study("std1").run();
```

- Segments are concatenated with spaces. Each `range(start, step, end)` may
  carry units, and the unit may be written once per segment
  (`range(1000,1000,2000[s])`).
- Segments must not overlap. Start each segment one step after the previous
  one's last value.
- `EcHtSmCubeTransient` uses a single 0..500 s segment; the analytic transient
  profile is checked on the stored times.
- The generated `Time` node reports `maxstepbdf=0.1` and `initialstepbdf=0.001`.
  That is a BDF step cap, not a structural time scale; check
  `StructuralTransientBehavior` first for a structural transient
  (`physics/solid-mechanics.md`).

## Frequency list (`plist`, `punit`)

```java
model.study().create("std1");
model.study("std1").create("freq", "Frequency");
model.study("std1").feature("freq").set("plist", "range(f_min,f_step,f_max)");
model.study("std1").feature("freq").set("punit", "GHz");
model.study("std1").run();
```

- `plist` is an expression string, so parameters and their units enter directly.
- `punit` is the unit of the list and must match what the reader of the exported
  CSV expects.
- Every frequency produces its own solution in the dataset, so a `Data` export of
  that dataset covers all of them (`results.md`).

## Eigenfrequency count (`neigsactive`, `neigs`)

```java
model.study("std1").create("eig", "Eigenfrequency");
model.study("std1").feature("eig").set("neigsactive", "on");
model.study("std1").feature("eig").set("neigs", "4");
model.study("std1").run();
```

- `neigsactive` takes `"on"` or `"off"`; `"log"` is rejected.
- Write both keys to fix the mode count. Read the mode frequencies through a
  `PlotGroup1D` + `Global` plot of `freq`, not from the solver log
  (`results.md`).

## Parametric sweep

The study step type string is `Parametric`; `"Parametric Sweep"` is the UI label
and is not accepted as a type string.

```java
model.study().create("std1");
model.study("std1").create("param", "Parametric");
model.study("std1").feature("param").set("pname", new String[] {"V0"});
model.study("std1").feature("param").set("plistarr", new String[] {"0.01 0.02 0.03"});
model.study("std1").feature("param").set("punit", new String[] {"V"});
model.study("std1").create("stat", "Stationary");
model.study("std1").run();
```

- `pname` and `punit` have one entry per swept parameter. `plistarr` also has one
  entry per parameter, and each entry is a single list string
  (`"0.01 0.02 0.03"` or `"range(0.01,0.01,0.03)"`). A three-element `plistarr`
  for one `pname` describes three parameter lists, not three values; the solver
  stops with
  `Parameter names not consistent with number of parameter lists.`
- `pname`, `plistarr` and `punit` accept `set` with matching `String[]` lengths;
  COMSOL-generated Java writes each parameter with
  `setIndex(key, value, index)` instead.
- The `Parametric` step belongs to the same study as the step it sweeps; the
  study's `run()` produces one solution per parameter value.
- A sweep creates a new solution dataset. Read its tag from
  `model.result().dataset().tags()`, bind the evaluation to it, and include the
  swept parameter name as an expression to recover the parameter values
  (`results.md`).
- `sweeptype` defaults to `sparse` (allowed `filled`, `sparse`, `switch`);
  `pdistrib` defaults to `off`. The basic validated sweep uses the defaults.

## Solver sequences: `createAutoSequences`

`study.run()` builds and solves the sequence it needs; an explicit solver
sequence is optional for a normal model.

```java
model.study().create("std1");
model.study("std1").create("stat", "Stationary");
model.study("std1").createAutoSequences("sol"); // creates sol1
model.study("std1").run();
```

- The accepted type token is not the English name: `"sol"` (solver sequence) and
  `"all"` (solver and job sequences) materialize `sol1`; `"SolverSequence"` and
  `"stat"` are silent no-ops, and nothing is reported. `"jobs"` is the other
  token for job sequences.
- After `createAutoSequences("sol")`, read the tag from `model.sol().tags()`;
  `getSolverSequences("sol")` returned an empty list in the same state.
- Generate a sequence only when a solver setting cannot be expressed on the
  study step; then modify the sequence and finish with `study.runNoGen()` so the
  generated sequence is used instead of being regenerated.
- The solver tree is hierarchical and its tags are generated. Find a node by
  `getType()` (`Time`, `Segregated`, `SegregatedStep`, `Iterative`, `Direct`).
  Read a segregated step's variable group with `getStringArray("segvar")` and
  its linear solver with `getString("linsolver")`. A `SegregatedStep` can be
  repointed with `step.set("linsolver", directNodeTag)`.
- Replacing a generated direct node with a fresh `Direct` node changes the
  backend: the new node defaults to MUMPS, not PARDISO. That can hide a solver
  symptom but is slower; check the physics setting first
  (`physics/solid-mechanics.md`, `StructuralTransientBehavior`).

## Solver symptoms

- A failed transient can be a physics-default problem rather than a solver-tree
  problem. Check `StructuralTransientBehavior` before the solver tree
  (`physics/solid-mechanics.md`).
- Read each `SegregatedStep`'s `segvar` and `linsolver` before inferring the
  failing group from the physics name in the warning.

Provenance: `EcSquareStationary`, `HtAnnulusTransient`,
`SmCantileverEigenfrequency`, `EmwDielectricSlabFrequencyDomain`, `SmPerforatedPlateStationary`,
`HtSlabNonlinearStationary`, `EcHtSmBusbarStationary`, `EcHtSmCubeTransient`, the v2027
solver-tree probes and COMSOL v2027.

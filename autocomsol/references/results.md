# Results, datasets and exports

This file covers plot groups, export type strings and their required properties,
the dataset each one binds, and the traps that make an export produce nothing.

## Solution datasets

Every plot group and export binds a dataset by tag; the first solved study
supplies `dset1`.

```java
model.result().create("pg1", "PlotGroup1D");
model.result("pg1").set("data", "dset1");
model.result().export().create("data1", "Data");
model.result().export("data1").set("data", "dset1");
```

- `dset1` is the solution dataset of the first solved study. Every reference
  export binds it explicitly with `set("data", "dset1")`.
- A second solved study has its own solution dataset. Read the tags with
  `model.result().dataset().tags()` and bind the evaluation to the dataset that
  study produced (for example `dset2` when the target is the second study). A
  parametric sweep creates its own solution dataset with one solution per
  parameter value.
- A 2D plot group needs a 2D dataset: `PlotGroup2D` fails with
  `Invalid dataset type` when bound to a 3D dataset.
- A point dataset is `CutPoint3D`. A bare `CutPoint`, and the dataset types
  `Point` and `Interp`, are rejected with
  `Operation cannot be created in this context`.

## Data export (`Data`)

Writes field values of the bound dataset to a CSV: one row per mesh vertex with
the coordinate columns first, then one column per expression per stored
solution.

```java
model.result().export().create("data1", "Data");
model.result().export("data1").set("data", "dset1");
model.result().export("data1").set("filename", csvOut);
model.result().export("data1").set("expr", new String[] {"V", "ec.normJ"});
model.result().export("data1").run();
```

- Three properties: `data`, `filename` and `expr` (a `String[]`); `run()` writes
  the file.
- The header starts with the coordinate columns (`x,y` or `x,y,z`) and then one
  column per expression, e.g.
  `% X,Y,Z,T (K),solid.mises (N/m^2)`. Parse it case-insensitively and by header
  name, not by a fixed count.
- A dataset with several stored solutions uses a **wide** table, not repeated
  vertex blocks: the rows stay at the node count, and each stored time or
  frequency adds one column per expression. A 25-time transient export can have
  headers such as `V (V) @ t=0`, `T (K) @ t=0`, ... through `T (K) @ t=120`.
  Read the time or frequency from the column header and select the expression and
  stored value together.
- A `Data` export is vertex-based: it does not carry higher-order mid-edge nodes
  or quadrature points. A quadrature peak can sit above the nodal maximum. Use a
  `Maximum` coupling through `EvalGlobal` when the check needs a peak, not the
  CSV maximum.
- `EvalGlobal.getReal()` has a different layout: one row per expression, one
  column per evaluation point. Do not reuse the vertex-row parser for it.
- The `expr` names are the validated variable names in the physics topics.

## Scalar plots (`PlotGroup1D` with `Global`) and the `Plot` export

Global scalars such as `freq` and the S-parameters are plotted as a 1D global
plot and exported as `Plot`.

```java
model.result().create("pg1", "PlotGroup1D");
model.result("pg1").set("data", "dset1");
model.result("pg1").create("glob1", "Global");
model.result("pg1").feature("glob1").set("expr", new String[] {"emw.S11dB", "emw.S21dB"});
model.result("pg1").feature("glob1").set("xdataexpr", "freq");
model.result("pg1").feature("glob1").set("xdataunit", "GHz");
model.result("pg1").run();

model.result().export().create("data1", "Plot");
model.result().export("data1").set("plotgroup", "pg1");
model.result().export("data1").set("filename", csv);
model.result().export("data1").run();
```

- `expr` is a `String[]` of global expressions; `xdataexpr` sets the x axis and
  `xdataunit` its unit.
- Without `xdataexpr` the default x axis is the mode index, which is what an
  eigenfrequency export wants.
- A `Global` plot evaluates global expressions: scalars such as `freq` and
  coupling operators such as `aveop1(T)`. A bare spatial variable such as `T` is
  undefined there.
- A `Plot` export takes `plotgroup` and `filename`; it has no `data` or `expr`.
- The file is long-format: every row is one `(x, value)` pair, and expressions
  are stacked as consecutive blocks. A header names the columns, but a block
  still carries only x and one value, so one expression per file is the easy case
  to parse.
- Call `result("pg1").run()` before the `Plot` export.

## Field plots (`PlotGroup3D` with `Surface`) and the `Image` export

```java
model.result().create("pg3", "PlotGroup3D");
model.result("pg3").set("data", "dset1");
model.result("pg3").create("surf1", "Surface");
model.result("pg3").feature("surf1").set("expr", "T");
model.result("pg3").run();

model.result().export().create("img1", "Image");
model.result().export("img1").set("plotgroup", "pg3");
model.result().export("img1").set("filename", imgAbsPath);
model.result().export("img1").run();
```

- A 3D model needs `PlotGroup3D`; a 2D plot group needs a 2D dataset.
- `filename` must be an absolute path for an `Image` export.
- Do not set `size`, `width` or `height`; those properties reject the write.
- `plotgroup` binds the plot group; besides it the reference case sets only
  `filename`.
- The image is a rendering of the plot group, so the field expression lives on
  the `Surface` feature, not on the export.

## Native averages, integrals and point values

A coupling operator plus an evaluation node returns a number in batch; the
equivalent derived-value node builds and saves but does not return its value.

```java
// Before study().run(): the couplings the evaluation will resolve.
model.component("comp1").cpl().create("aveop1", "Average");
model.component("comp1").cpl("aveop1").selection().named("geom1_blk1_dom");
model.component("comp1").cpl().create("intop1", "Integration");
model.component("comp1").cpl("intop1").selection().named("geom1_blk1_dom");
model.study("std1").run();

// After the solve: one global table holds every expression.
model.result().numerical().create("gev1", "EvalGlobal");
model.result().numerical("gev1").set("data", "dset1");
model.result().numerical("gev1").set("expr",
        new String[] {"aveop1(T)", "intop1(T)", "intop1(1)"});
model.result().numerical("gev1").run();
double[][] table = model.result().numerical("gev1").getReal();
```

- The two blocks are different phases. The couplings must exist before
  `study().run()`: `EvalGlobal` resolves the operator from the solved model
  state, and a coupling added afterwards fails with
  `Unknown function or operator`. The evaluation node is created after the
  solve.
- `Average` and `Integration` are separate component couplings (`cpl()`), each
  created and bound on its own. `aveop1(T)` is a volume average, `intop1(T)` the
  volume integral and `intop1(1)` the volume.
- The same operators on a boundary selection average or integrate over that
  boundary; the selection dimension decides. `intop_conv(h_conv*(T-T_amb))` is a
  convective heat-loss rate and `intop_conv(1)` the wetted area.
- `Maximum` is a component coupling as well; bind it to a domain or boundary and
  evaluate `maxop1(T)` through `EvalGlobal`. It returns a value in batch where
  `AvVolume`/`IntVolume` return zero. The result is the maximum over the
  operator's entity set, not necessarily the continuous field maximum.
- `geom1_blk1_dom` is the selection a geometry feature publishes (`selresult`),
  not a tag chosen at the call site; an own box or explicit selection has to be
  created first (`selections.md`).
- `getReal()` is expression-major: one row per expression, one column per
  evaluation point. A stationary run returns `n x 1`; a transient run returns one
  column per stored time step.
- Recover the time values as another expression (`"t"`) instead of assuming the
  step order.
- `AvVolume`, `IntVolume`, `AvSurface` and `IntSurface` accept `data` and `expr`,
  run without an error, and return zeros from `getReal()` in batch. Do not use
  them as a result path.

A point value needs a point dataset; the evaluation node has no coordinate
property of its own.

```java
model.result().dataset().create("cpt1", "CutPoint3D");
model.result().dataset("cpt1").set("pointx", 0.05);
model.result().dataset("cpt1").set("pointy", 0.05);
model.result().dataset("cpt1").set("pointz", 0.05);

model.result().numerical().create("pt1", "EvalPoint");
model.result().numerical("pt1").set("data", "cpt1");
model.result().numerical("pt1").set("expr", new String[] {"T"});
model.result().numerical("pt1").run();
```

- `EvalPoint` reads its location from the dataset it is bound to; `coord` on the
  evaluation node is not a property.
- `CutPoint3D` and `Grid3D` are creatable as datasets here; `Point` and `Interp`
  are rejected with `Operation cannot be created in this context`.
- For a time series, read the `EvalGlobal` table as above, or add a
  `PlotGroup1D` with a `Global` feature and export it as `Plot`.

## Export type and property map

| Export type string | Required properties              | Writes                                           |
| ------------------ | -------------------------------- | ------------------------------------------------ |
| `Data`             | `data`, `filename`, `expr`       | field values per mesh node                       |
| `Plot`             | `plotgroup`, `filename`          | long-format `(x, value)` rows of a 1D plot group |
| `Image`            | `plotgroup`, absolute `filename` | a rendered image of the plot group               |

- All three types are created through `result().export().create(tag, type)` and
  written with `run()`.
- `Image` and `Plot` bind a plot group; `Data` binds a dataset.
- Acceptance checks on the exported files are in `verification.md`.

Provenance: the reference cases and exports on v2027, `ProbeSuite`
(`thermal.native_results`, `maxop`, `CutPoint3D`) and COMSOL v2027.

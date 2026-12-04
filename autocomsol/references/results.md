# Results, datasets and exports

This file covers plot groups, export type strings and their required properties, the dataset each one binds, and the traps that make an export produce nothing.

## Solution datasets

Every plot group and export binds a dataset by tag; the first solved study supplies `dset1`.

```java
model.result().create("pg1", "PlotGroup1D");
model.result("pg1").set("data", "dset1");
model.result().export().create("data1", "Data");
model.result().export("data1").set("data", "dset1");
```

- `dset1` is the solution dataset of the solved study step; every reference export binds it explicitly with `set("data", "dset1")`.
- A 2D plot group needs a 2D dataset: `PlotGroup2D` fails with "Invalid dataset type" when the bound dataset is 3D.
- `CutPoint` is not available in this context: creating a dataset of that type is rejected with "Operation cannot be created in this context".

Evidence: all reference cases (dataset binding), CutPoint probe, COMSOL 6.2.

## Data export (`Data`)

Writes field values of the bound dataset to a CSV, one column group per expression.

```java
model.result().export().create("data1", "Data");
model.result().export("data1").set("data", "dset1");
model.result().export("data1").set("filename", csvOut);
model.result().export("data1").set("expr", new String[] {"V", "ec.normJ"});
model.result().export("data1").run();
```

- Three properties: `data`, `filename` and `expr` (a `String[]`); `run()` writes the file.
- On a 3D dataset the export expands to every mesh node, times every frequency for a frequency sweep.
- Columns are expression-major: all points of the first expression, then all points of the next. Parse by expression block, not by a column triple per node.
- A domain quantity must be exported this way; `EvalGlobal` evaluates global expressions only.
- The `expr` names are the validated variable names in physics.md.

Evidence: EcSquareStationary, EcTCylinderStationary, EcTSmCubeTransient (all timesteps), COMSOL 6.2.

## Scalar plots (`PlotGroup1D` with `Global`) and the `Plot` export

Global scalars such as `freq` and the S-parameters are plotted as a 1D global plot and exported as `Plot`.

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

- `expr` is a `String[]` of global expressions; `xdataexpr` sets the x axis and `xdataunit` its unit.
- Without `xdataexpr` the default x axis is the mode index, which is what an eigenfrequency export wants.
- A `Global` plot evaluates global scalars only; a spatial variable such as `T` is undefined there.
- A `Plot` export takes `plotgroup` and `filename` (no `data`, no `expr`) and writes one row per x value, one column per expression.
- The reference cases call `result("pg1").run()` before the `Plot` export.

Evidence: EmwSlabSweepFrequency (frequency sweep over 2-3 GHz), SmCantileverEigenfrequency (mode index x axis), COMSOL 6.2.

## Field plots (`PlotGroup3D` with `Surface`) and the `Image` export

A 3D surface plot of a field variable, exported as a bitmap.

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

- A 3D model needs `PlotGroup3D`; a 2D plot group needs a 2D dataset (see above).
- `filename` must be an absolute path for an `Image` export.
- Do not set `size`, `width` or `height`; those properties reject the write.
- `plotgroup` binds the plot group; besides it the reference case sets only `filename`.
- The image is a rendering of the plot group, so the field expression lives on the `Surface` feature, not on the export.

Evidence: TFinArrayStationary (PNG of the fin-array temperature field), COMSOL 6.2.

## Mesh export (`Mesh`)

Writes the mesh of the bound dataset as `.mphtxt`, with element order taken from the geometry shape order.

```java
model.component("comp1").sorder("quadratic");
model.result().export().create("mesh1", "Mesh");
model.result().export("mesh1").set("data", "dset1");
model.result().export("mesh1").set("filename", meshOut);
model.result().export("mesh1").run();
```

- A `Mesh` export silently writes nothing when the model has no solved dataset: `run()` raises no exception and no file appears. Run the study first.
- The property set is `data` plus `filename`; the reference case writes only those two.
- Element order comes from `component().sorder(...)` (`"automatic"` default, or `"linear"`, `"quadratic"`, `"cubic"`, `"quartic"`), not from the export.
- `sorder("automatic")` and `sorder("quadratic")` both export second-order geometry elements on curved geometry; `sorder("linear")` exports first-order ones.
- Purely planar geometry stays linear even with `sorder("quadratic")`; `cubic` and `quartic` still export P2 — the mesh export caps at second order.
- Numeric strings are rejected by `sorder` ("Invalid geometry shape function").

Evidence: EcHollowCylinderStationary, COMSOL 6.2.

## `.mphtxt` block structure

Each element block announces its node count and name, then lists one node-index line per element.

```text
<npe> <name> # type name
# number of vertices per element
# number of elements
# Elements
```

| Block    | Header lines                                                 | Content                                                            |
| -------- | ------------------------------------------------------------ | ------------------------------------------------------------------ |
| vertices | `<n> # number of mesh vertices`, `# Mesh vertex coordinates` | one coordinate line per vertex                                     |
| elements | `<npe> <name> # type name`                                   | the three header lines above, then one node-index line per element |

- Nodes per element: `vtx` 1, `edg` 2, `edg2` 3, `tri` 3, `tri2` 6, `tet` 4, `tet2` 10.
- Second-order mid nodes follow the corner nodes; for `tri2` the order is corners 0,1,2 and then the mids of edges (0,1), (1,2), (2,0).
- The curvature check uses the mid nodes against the analytic surface, not the corner nodes: on `EcHollowCylinderStationary` every mid node lies on r = r_in or r = r_out.

Evidence: EcHollowCylinderStationary (`.mphtxt` read offline), COMSOL 6.2.

## Derived values (`AvVolume`)

A derived-value node for a volume average; it serializes correctly but does not evaluate in a batch context.

```java
model.result().numerical().create("av1", "AvVolume");
model.result().numerical("av1").set("data", "dset1");
model.result().numerical("av1").set("expr", new String[] {"T"});
model.result().numerical("av1").run();
double[][] avg = model.result().numerical("av1").getReal();
```

- `getReal()` returns the empty table `[[0.0]]` in batch, even after `computeResult()` or `getReal(true)`.
- The node still saves with the model, so it is a usable API pattern but not a usable result path.
- Compute the average offline from the exported field CSV instead; do not read it back from the derived-value node.
- A `Global` plot is not a substitute: it evaluates global scalars (S-parameters), not spatial fields.

Evidence: TFinArrayStationary (AvVolume node created, `getReal()` empty), COMSOL 6.2.

## Export type and property map

| Export type string | Required properties              | Writes                                 |
| ------------------ | -------------------------------- | -------------------------------------- |
| `Data`             | `data`, `filename`, `expr`       | field values per mesh node             |
| `Plot`             | `plotgroup`, `filename`          | one row per x value of a 1D plot group |
| `Image`            | `plotgroup`, absolute `filename` | a rendered image of the plot group     |
| `Mesh`             | `data`, `filename`               | `.mphtxt` mesh; needs a solved dataset |

```java
// one export node per output; the tag is free and the type string is the contract
model.result().export().create("data1", "Data");
model.result().export().create("image1", "Image");
model.result().export().create("mesh1", "Mesh");
```

- All four types are created through `result().export().create(tag, type)` and written with `run()`.
- `Image` and `Plot` bind a plot group; `Data` and `Mesh` bind a dataset.
- Acceptance checks on the exported files are in verification.md.

Evidence: the export nodes of all reference cases, COMSOL 6.2.

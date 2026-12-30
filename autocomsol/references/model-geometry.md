# Model and geometry

Parameters carry every dimension. Geometry is built from those parameters with
2D/3D primitives, a work plane, and the derived features Extrude, Revolve,
Array and the booleans.

## Model parameters and units

A parameter is the only place a physical dimension is written; geometry,
physics, materials and mesh reference it by name.

```java
Model model = ModelUtil.create("Model");
model.param().set("L", "1[m]", "plate side");
model.param().set("sigma", "5.998e7[S/m]", "electric conductivity");
model.param().set("V0", "1[V]", "applied voltage");
model.param().set("Q0", "sigma*(V0/L)^2", "volumetric Joule heat");
```

- `model.param().set(name, value, description)`: the value is an expression
  string carrying its unit in brackets; the third argument is free text.
- An expression may reference other parameters (`Q0` above). Any property that
  accepts an expression can use `"L"`, `"-L/2"`, `"h_conv"` or `"0.01[m]"`.
- The `double`/`double[]` overloads of `set` carry no unit and are read in the
  geometry base unit (metres). Use the `String` form for anything parameterized.
- Avoid parameter names that shadow a COMSOL built-in variable or physics
  feature. The cases use suffixed names such as `h_conv`, `h_b`, `rho_val`,
  `Cp_val` and `k_fin`.

## 2D primitives: Square, Rectangle, Circle

```java
model.component(comp).geom().create("geom1", 2);

model.component(comp).geom("geom1").create("sq1", "Square");
model.component(comp).geom("geom1").feature("sq1").set("size", "L");
model.component(comp).geom("geom1").feature("sq1").set("pos", new String[] {"-L/2", "-L/2"});

model.component(comp).geom("geom1").create("r1", "Rectangle");
model.component(comp).geom("geom1").feature("r1").set("size", new String[] {"L", "h_b"});
model.component(comp).geom("geom1").feature("r1").set("pos", new String[] {"-L/2", "-h_b/2"});

model.component(comp).geom("geom1").create("c1", "Circle");
model.component(comp).geom("geom1").feature("c1").set("r", "r_out");
model.component(comp).geom("geom1").feature("c1").set("pos", new String[] {"0", "0"});
model.component(comp).geom("geom1").run();
```

| Feature     | Size key                         | `pos` anchor      |
| ----------- | -------------------------------- | ----------------- |
| `Square`    | `size`, scalar side length       | lower-left corner |
| `Rectangle` | `size`, 2-vector (width, height) | lower-left corner |
| `Circle`    | `r`, scalar radius               | centre            |

- `Square.size` is a scalar, not a vector.
- `pos` is not the centre for `Square`/`Rectangle`: a square centred on the
  origin is `size="L"` plus `pos={"-L/2","-L/2"}`.
- `Circle` has no `size` key; radius is `r`. A `Circle` pair plus `Difference`
  gives an annulus.

## 3D primitives: Block, Cylinder

```java
model.component(comp).geom().create("geom1", 3);

model.component(comp).geom("geom1").create("blk1", "Block");
model.component(comp).geom("geom1").feature("blk1").set("pos", new double[] {0, 0, 0});
model.component(comp).geom("geom1").feature("blk1").set("size", new String[] {"W", "W", "t"});

model.component(comp).geom("geom1").create("cyl1", "Cylinder");
model.component(comp).geom("geom1").feature("cyl1").set("r", "a");
model.component(comp).geom("geom1").feature("cyl1").set("h", "t");
model.component(comp).geom("geom1").feature("cyl1").set("pos", new double[] {0, 0, 0});
model.component(comp).geom("geom1").feature("cyl1").set("axis", new String[] {"0", "0", "1"});
model.component(comp).geom("geom1").run();
```

| Feature    | Size keys            | `pos` anchor                        | Extra            |
| ---------- | -------------------- | ----------------------------------- | ---------------- |
| `Block`    | `size`, 3-vector     | corner; centre with `base="center"` | `base`           |
| `Cylinder` | `r` and `h`, scalars | centre of the base face             | `axis`, 3-vector |

- With `base` unset, `pos` is the block corner: `pos {0,0,0}` with
  `size {W,W,t}` covers x,y in [0,W] and z in [0,t].
- `base="center"` moves the anchor to the block centre, which is how a centred
  periodic unit cell is built.
- `Cylinder` takes scalar `r` and `h`, not a `size` vector. The axis defaults to
  +z; `axis` reorients it, e.g. `{"1","0","0"}` for a bolt along x.

## WorkPlane with a nested 2D sequence

A `WorkPlane` is a feature of the 3D sequence whose sketch is a complete 2D
geometry sequence of its own.

```java
GeomSequence geom = model.component(comp).geom("geom1");
geom.create("wp1", "WorkPlane");
geom.feature("wp1").set("quickplane", "xz");
GeomSequence plane = geom.feature("wp1").geom();
plane.create("r1", "Rectangle");
plane.feature("r1").set("size", new String[] {"L", "H"});
plane.create("r2", "Rectangle");
plane.feature("r2").set("size", new String[] {"L-tbb", "H-tbb"});
plane.create("dif1", "Difference");
plane.feature("dif1").selection("input").set(new String[] {"r1"});
plane.feature("dif1").selection("input2").set(new String[] {"r2"});
plane.create("fil1", "Fillet");
plane.feature("fil1").selection("point").set("dif1(1)", new int[] {3});
plane.feature("fil1").set("radius", "tbb");
plane.run();
```

- `quickplane` fixes the orientation without a coordinate-system node. `"xz"` is
  case-validated and `"xy"` is probe-validated. For a centred extrusion,
  `set("quickz", "-t/2")` offsets an `xy` plane along its normal, so the swept
  solid spans z=[-t/2, t/2] instead of starting at z=0.
- `feature("wp1").geom()` returns the inner `GeomSequence`; `create`, `feature`,
  `selection` and `run` behave as in a 2D geometry. The inner sequence needs its
  own `run()` before Extrude or Revolve consumes the plane.
- A feature that consumes a boolean result names it with a `(1)` suffix:
  `selection("point").set("dif1(1)", new int[] {3})`. A fillet applied to a
  previous fillet uses `"fil1(1)"` in the same way.
- `selection("point")` is the vertex selection of a sketch feature; the dimension
  is implicit in the selection name (`point`, `edge`, `boundary`, `domain`).
- The point ids are sketch vertex ids. The inner work-plane sequence cannot be
  queried for them before the 3D geometry is finalized (`getVertexCoord` and
  `getNFaces` throw "no finalized geometry"), so a symmetric multi-corner fillet
  needs explicit ids or a primitive construction.

## Extrude a work plane into 3D

```java
model.component(comp).geom("geom1").create("ext1", "Extrude");
model.component(comp).geom("geom1").feature("ext1").selection("input").set(new String[] {"wp1"});
model.component(comp).geom("geom1").feature("ext1").set("distance", "wbb");
model.component(comp).geom("geom1").run("ext1");
```

- The input is the work-plane tag itself, not an object created inside the sketch.
- `distance` is the sweep depth along the plane normal and accepts a parameter
  expression.
- `geom.run("ext1")` builds only that feature, which makes the extruded body
  available to following features while the rest of the sequence is built later
  by `geom.run()`.
- The sweep starts at the work plane, not at the global origin; offset the plane
  first (`quickz` for `xy`) when the solid must be centred.

## Revolve a work-plane sketch

```java
model.component(comp).geom("geom1").create("rev1", "Revolve");
model.component(comp).geom("geom1").feature("rev1").set("revolvefrom", "workplane");
model.component(comp).geom("geom1").feature("rev1").set("workplane", "wp1");
model.component(comp).geom("geom1").feature("rev1").selection("input").set(new String[] {"wp1"});
model.component(comp).geom("geom1").feature("rev1").set("angtype", "full");
```

- `revolvefrom="workplane"`, `workplane="wp1"` and `selection("input")` repeating
  the plane tag are required together.
- `angtype="full"` is a 360 degree revolution; the cases use only the full form.
- A rectangle that starts at r > 0 in an xz sketch revolves into a hollow shell,
  so the section must be drawn between the inner and outer radius.

## Array, Difference and Union

```java
model.component(comp).geom("geom1").create("arr1", "Array");
model.component(comp).geom("geom1").feature("arr1").selection("input").set(new String[] {"fin1"});
model.component(comp).geom("geom1").feature("arr1").set("size", new String[] {"5", "1", "1"});
model.component(comp).geom("geom1").feature("arr1").set("displ", new String[] {"pitch[m]", "0", "0"});

model.component(comp).geom("geom1").create("diff1", "Difference");
model.component(comp).geom("geom1").feature("diff1").selection("input").set(new String[] {"cyl_out"});
model.component(comp).geom("geom1").feature("diff1").selection("input2").set(new String[] {"cyl_rm"});

model.component(comp).geom("geom1").create("uni1", "Union");
model.component(comp).geom("geom1").feature("uni1").selection("input").set(new String[] {"base", "arr1"});
```

- `Array.size` is a 3-vector of copy counts written as strings; `"1"` means no
  repetition on that axis. `displ` is a 3-vector of per-copy offsets as
  expression strings with units.
- Arrayed copies are disjoint: three copies produce three separate domains. A
  conduction, heat or structural model needs them merged with a `Union` before
  meshing, otherwise the bodies do not share a node.
- `Union` with the default `intbnd="on"` keeps the internal interfaces, so the
  merged solid still exposes one domain per original body for material
  assignment.
- `intbnd="off"` dissolves the seams between touching bodies into one domain.
  Use it when the members are one material region; keep the default when the
  internal interfaces are material boundaries.
- `Difference` subtracts one feature's objects from another: the minuend is
  `selection("input")` and the subtrahend is `selection("input2")`. There is no
  `subtract` property on the geometry `Difference`; that key belongs to the
  selection type in `selections.md`.
- Both selections take geometry feature tags as a `String[]`. Circle minus
  circle gives a 2D annulus; cylinder minus cylinder gives a 3D tube.
- A boolean splits each original face into several patches (a cylinder-minus-
  cylinder leaves four wall patches per cylindrical surface). A boundary
  condition must collect every patch: select natively (`selections.md`) or probe
  (`geometry-selection.md`), never one first match.

## Entity dimension convention

The third argument of `physics().create(tag, type, dim)` is the entity kind in
the component's own geometry dimension.

```java
// 2D component: a boundary is an edge (1), a domain is a face (2)
model.component(comp).physics("ht").create("temp_in", "TemperatureBoundary", 1);
model.component(comp).physics("sm").create("fix1", "Fixed", 1);
// 3D component: a boundary is a face (2), a domain is a volume (3)
model.component(comp).physics("ht").create("hf_out", "HeatFluxBoundary", 2);
model.component(comp).physics("solid").create("rms1", "RigidMotionSuppression", 3);
```

| Component | Boundary feature | Domain feature |
| --------- | ---------------- | -------------- |
| 2D        | 1 (edge)         | 2 (face)       |
| 3D        | 2 (face)         | 3 (volume)     |

- The same feature type takes a different dimension per model:
  `HeatFluxBoundary` is 1 in `HtAnnulusTransient` and 2 in `EcHtSmCubeTransient`.
- The numbering is entity kind, not a global count: edge = 1, face = 2,
  volume = 3, vertex = 0.
- `Fixed` and `Roller` are boundary features while `RigidMotionSuppression` is a
  domain feature.
- A wrong dimension either fails at creation or leaves the feature selecting
  nothing; check the entity count as described in `selections.md`.

Provenance: the reference cases named above, `ProbeSuite` (`geometry.array`,
`geometry.revolve`) and COMSOL v2027.

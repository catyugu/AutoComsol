# Mesh and discretization

The mesh sequence sets element size, while the physics `ShapeProperty` sets the interpolation order of the solution itself.

## Mesh sequence and predefined size

Creating a mesh sequence needs no dimension argument, and `autoMeshSize` writes one whole-sequence element-size level.

```java
model.component(comp).mesh().create("mesh1");
model.component(comp).mesh("mesh1").autoMeshSize(3);
model.component(comp).mesh("mesh1").run();
```

- `mesh().create(tag)` meshes the component geometry in that component's dimension; the sequence has no dimension parameter.
- `autoMeshSize(n)` takes an integer level applied to the whole sequence; the validated levels are 2 (`EcSquareStationary`), 3 (`TmSlabNonlinear`) and 4 (`EcTSmCubeTransient`).
- `run()` must be called before the study step; the mesh is never built implicitly by `study().run()`.
- A sequence with no size control at all runs on the default element size, which is what the conduction-slab probe does.
- `getNumElem()` right after `run()` reports the element count, so a size change can be priced without solving anything.
- `autoMeshSize(n)` is a whole-sequence preset; the child `Size` route below is the alternative. Pick one route and check `getNumElem()` after `run()`; the `Size`-ordering rule below decides which local refinement survives.

Evidence: `EcSquareStationary` (2), `TmSlabNonlinear` (3), `EcTSmCubeTransient` (4), `ProbeSuite` (unsized mesh); COMSOL 2027.0.0.305.

## FreeTet, FreeTri and a child Size

`FreeTet` is the 3D volume mesher and `FreeTri` the 2D one; element size control is a `Size` child of the mesher operation.

```java
MeshSequence mesh = model.component(comp).mesh("mesh1");
MeshFeature ftet = mesh.create("ftet1", "FreeTet");
MeshFeature size1 = ftet.create("size1", "Size");
size1.set("custom", "on");
size1.set("hmax", "0.01[m]");
size1.set("hmin", "0.001[m]");
size1.set("hcurve", 0.6);
size1.set("hgrad", 1.5);
mesh.run();
```

- The `Size` node is created on the mesher feature (`ftet.create(...)`), not on the sequence; several `Size` children may hang off the same mesher.
- `custom="on"` activates the overrides; every validated `Size` sets it.
- `hmax` and `hmin` are lengths and take expression strings with units; `hcurve` (curvature resolution) and `hgrad` (maximum growth rate) are dimensionless doubles.
- A `Size` with no selection applies to the whole sequence; a second `Size` on the same mesher, with a selection, refines only those entities (`SmPlateHoleStationary` refines only the hole wall of an otherwise coarse plate, `SmCantileverEigenfrequency` uses one global size only).
- `hmin` is optional: a local refinement may set `hmax` alone.
- `mesh("mesh1").getNumElem()` returns the element count straight after `run()`, before any
  study, and it equals the "Number of elements" line of the batch log. Print it to see what a
  size change costs without paying for the solve.
- **A local size decides what the answer is worth, and it is cheap where it happens.** On
  `SmPlateHoleStationary`, the hole wall carries a 2.5 mm `Size` while the volume keeps its
  20 mm default: 13,803 elements, mid-thickness Kt = 2.88. Refining the wall to 1.25 mm costs
  27,447 elements and reads 2.86, a 1% change. The gradient is at the wall, so that is where the
  budget belongs.
- **Element order is part of the mesh budget.** For a smooth field, quadratic elements at a
  coarse size are usually cheaper than linear elements at a fine size, because the
  degree-of-freedom count is what the solver pays for. A stress peak at a hole rim is not
  smooth, so measure the order effect on the actual geometry instead of assuming a rate; the
  `ProbeSuite` contract confirms which order codes each interface accepts.

Evidence: `examples/analytic/SmPlateHoleStationary.java` (2.5 mm wall on a 20 mm volume, 13,803 elements; 1.25 mm wall, 27,447 elements; mid-thickness Kt 2.88 versus 2.86), `examples/analytic/EmwSlabSweepFrequency.java` (`hcurve`, `hgrad`); COMSOL 2027.0.0.305.

## Element-size selection: named or explicit ids

A `Size` that carries a selection can sit on the mesher or on the mesh sequence; the selection itself takes either a named selection or explicit entity ids.

```java
MeshFeature wall = ftet.create("size_wall", "Size");
wall.selection().named("hole"); // follows a geometry rebuild
wall.set("custom", "on");
wall.set("hmax", "0.0025[m]");
```

```java
MeshFeature slabSize = ftet.create("size2", "Size");
slabSize.selection().geom("geom1", 3).set(slabBox.entities());
slabSize.set("custom", "on");
slabSize.set("hmax", "mh_slab");
```

- `named()` lives on the local selection itself; it is not available after `.geom(...)`, which returns the plain `Selection` interface. A named binding therefore needs no dimension argument.
- Explicit ids need `.geom("geom1", <dim>)`: `selection().set(int[])` alone fails with "No entity dimension specified". Validated dimensions are 3 for domains and 2 for faces in a 3D model.
- The named binding re-resolves when the geometry is rebuilt. On a 0.05 m block with a 5 mm global size, a named 1.5 mm face size and the same explicit ids both give 30846 elements against 16559 without the local size: the two bindings are interchangeable, and placement on the sequence or on the mesher does not change that.
- A `Size` without a selection sets the global size and **overrides a selected `Size` created before it**, even when the selected node sits on the sequence: a 1.5 mm named face size followed by a 5 mm global size gives 16559 again. Create the global size first, then the selected sizes; `getNumElem()` after `run()` tells which mesh was built.
- Take explicit ids from a selection rather than a guess; the selection remains the intent even when its ids are read at build time.

Evidence: `ProbeSuite` (`mesh.named_size`: coarse 16559, named 30846, explicit 30846, and 16559 after a later global size), `SmPlateHoleStationary` (named wall refinement, 13803 elements), `EmwSlabSweepFrequency` (domain refinement via Box ids); COMSOL 2027.0.0.305.

## IdenticalMesh for periodic pairs

`IdenticalMesh` forces matching node positions on two face groups, which a Floquet periodic condition requires.

```java
MeshSequence mesh = model.component(comp).mesh("mesh1");
MeshFeature id1 = mesh.create("id1", "IdenticalMesh");
id1.selection("group1").named("x_min");
id1.selection("group2").named("x_max");
MeshFeature id2 = mesh.create("id2", "IdenticalMesh");
id2.selection("group1").named("y_min");
id2.selection("group2").named("y_max");
```

- `group1` and `group2` each take one face selection; the two sides are then meshed with corresponding nodes.
- It is required for a `PeriodicCondition` with `PeriodicType="Floquet"` between two faces: without a conforming mesh pair the periodic constraint has nothing to map.
- Bind both groups to the same named face selections that the periodic conditions use, so the mesh pairing and the Floquet pairing cannot drift apart.
- The `IdenticalMesh` nodes sit in the same sequence before the `FreeTet`; a sequence may contain several of them, one per face pair.

Evidence: `examples/analytic/EmwSlabSweepFrequency.java` (two pairs, x and y), COMSOL 2027.0.0.305.

## Physics shape order

The solution's interpolation order is a property of the physics interface, keyed by field name and stored on `ShapeProperty`.

```java
Physics solid = model.component(comp).physics("sm");
PhysicsProp sp = solid.prop("ShapeProperty");
sp.set("order_displacement", "2");
System.out.println(sp.getString("order_displacement"));
System.out.println(Arrays.toString(sp.getAllowedPropertyValues("order_displacement")));
```

- The key is `"order_"` plus the interface's own field name from `physics().field(tag).field()`; component names are not keys (`order_u` raises "Unknown parameter") and a bare `"order"` is rejected.
- `prop("ShapeProperty")` returns a `PhysicsProp`; read `properties()`, `getString(key)` and `getAllowedPropertyValues(key)` before setting, because the legal codes differ per interface family.
- A vector field's components are declared by the interface (`displacement` gives `[u, v, w]`, `electricfield` gives `[Ex, Ey, Ez]`); all components share one order and one element family, so a component is never set separately.

| Interface family                                              | Key                              | Legal codes                                                   |
| ------------------------------------------------------------- | -------------------------------- | ------------------------------------------------------------- |
| SolidMechanics                                                | `order_displacement`             | `1`, `2`, `2s`, `3`, `3s`, `4`, `4s`, `5`                     |
| HeatTransfer, PressureAcoustics                               | `order_temperature`              | `1`, `2`, `2s`, `3`, `3s`, `4`, `4s`, `5`                     |
| Electrostatics, ConductiveMedia                               | `order_electricpotential`        | `1`, `2`, `3`, `4`, `5`                                       |
| `ElectromagneticWaves`, `ElectromagneticWavesFrequencyDomain` | `order_electricfield`            | `1`, `1t2`, `2`, `2t2`, `3`, `3t2`, up to `7`, `7t2`          |
| Shell                                                         | `order_<field>`                  | `1`, `2` only                                                 |
| LaminarFlow                                                   | `order_fluid`                    | single key; velocity and pressure share it                    |
| BEM interfaces, Beam Envelopes                                | `shapeorder`, no `order_` prefix | `p11`, `p21`, `p22`, `p32`, `p33`, `p43`, `p44`, `p54`, `p55` |

Evidence: `ProbeSuite` (`physics.shape_order`, contract for every interface family), `SmPlateHoleStationary` (numeric effect of the order and the mesh); COMSOL 2027.0.0.305.

## Serendipity and curl codes

The letter suffixes on a code select a different finite-element family, not a different polynomial degree.

```java
PhysicsProp sp = model.component(comp).physics("emw").prop("ShapeProperty");
String[] codes = sp.getAllowedPropertyValues("order_electricfield");
sp.set("order_electricfield", "2t2");
```

- `s` means serendipity: on a simplex it equals the same-order Lagrange element, on a quad or hex it carries fewer interior nodes and therefore fewer degrees of freedom.
- `t2` means curl type 2, the tangential-continuous `H(curl)` family used for the emw electric field.
- The solver log prints "Geometry shape function: Quadratic Lagrange" for both `2` and `2t2`, so the log line cannot identify the family. Compare the degree-of-freedom count in `batch.log` instead.
- Order and mesh size are chosen together. For a smooth solution the energy-norm error falls as
  `O(h^p)` and the `L2` error as `O(h^(p+1))` for degree `p`, so raising the order buys accuracy
  faster than shrinking the elements only while the solution is regular at that scale. A stress
  peak at a hole rim is not smooth: the singularity limits the observed order, and a pointwise peak
  also depends on where the field is sampled. The quadratic-versus-linear comparison on one mesh is
  evidence for that model, not a measured convergence rate.
- On `SmPlateHoleStationary` the quadratic 8 mm mesh reads Kt 3.15; the same mesh at first order
  reads 1.68.

Evidence: `ProbeSuite` (`physics.shape_order`, codes and readback), `SmPlateHoleStationary` (order effect); COMSOL 2027.0.0.305.

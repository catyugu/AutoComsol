# Solid mechanics

## SolidMechanics

`SolidMechanics` uses the domain feature `lemm1` (`LinearElasticMaterial`) and
the displacement components `u`, `v`, `w` as primary variables. Material
properties are `E` and `nu`, selected per feature by `E_mat` and `nu_mat`.

```java
model.component("comp1").physics().create("solid", "SolidMechanics", "geom1");
model.component("comp1").physics("solid").feature("lemm1").set("E_mat", "userdef");
model.component("comp1").physics("solid").feature("lemm1").set("E", "E");
model.component("comp1").physics("solid").feature("lemm1").set("nu_mat", "userdef");
model.component("comp1").physics("solid").feature("lemm1").set("nu", "nu");
```

- `E_mat`/`nu_mat` take `userdef` (values on `lemm1`) or `from_mat` (values from
  the material's `Enu` property group). See `materials.md`.
- Displacement variables carry no `solid.` prefix. `solid.u` fails with
  `Undefined variable`.
- Stress components follow the component case: 3D exports `solid.sx`, `solid.sy`,
  `solid.sz`; `solid.mises` and `solid.disp` are magnitude variables. Export the
  components, not only the magnitude, when the check needs an axial profile.

## Constraints and loads

`Fixed`, `Roller`, `BoundaryLoad` and `RigidMotionSuppression` cover the
validated cases. `FixedConstraint` and `PrescribedDisplacement` do not exist.

```java
model.component("comp1").physics("solid").create("fix1", "Fixed", 2);
model.component("comp1").physics("solid").feature("fix1").selection().named("fixed");
model.component("comp1").physics("solid").create("sym_x", "Roller", 2);
model.component("comp1").physics("solid").feature("sym_x").selection().set(faceX0);
model.component("comp1").physics("solid").create("bl1", "BoundaryLoad", 2);
model.component("comp1").physics("solid").feature("bl1").selection().set(faceXW);
model.component("comp1").physics("solid").feature("bl1").set("LoadType", "ForceArea");
model.component("comp1").physics("solid").feature("bl1").set("FperArea", new String[] {"1e6", "0", "0"});
```

- `LoadType` accepts `ForceArea`, `TotalForce`, `FollowerPressure` and
  `Resultant`. `FperArea` is a three-component string array and may reference
  coordinates (`"M_b*y/I_b"` gives a linear bending stress).
- `Roller` constrains the normal displacement of the selected boundary; it is the
  symmetry constraint of a quarter model.
- `RigidMotionSuppression` is a domain feature (dimension 3 in 3D) that removes a
  remaining rigid mode; its `contributingPoints` defaults to `automatic`.
- `Fixed` and `Roller` are boundary features (1 in 2D, 2 in 3D).

## Structural transient behavior: `IncludeInertia` and `Quasistatic`

`SolidMechanics` exposes the interface property group
`StructuralTransientBehavior`. Its allowed values are `IncludeInertia` and
`Quasistatic`; the v2027 default is `IncludeInertia`.

```java
model.component("comp1").physics("solid")
        .prop("StructuralTransientBehavior")
        .set("StructuralTransientBehavior", "Quasistatic");
```

- Use `Quasistatic` when the mechanical load follows a much slower thermal or
  electromagnetic transient and the target is the quasi-static equilibrium. With
  `IncludeInertia`, the transient solver resolves elastic waves whose time scale
  is much shorter than the thermal one, so the adaptive BDF takes very small
  steps. The structural time scale, not the thermal time alone, decides the cost.
- On `EcHtSmCubeTransient` the default `IncludeInertia` produced tiny adaptive
  steps and a PARDISO iterative-refinement error near 54 s. Setting `Quasistatic`
  fixed the run at the same mesh and solver sequence.
- Replacing a generated direct solver node is not the repair: a fresh `Direct`
  node defaults to MUMPS, which hides the symptom but is much slower. Fix the
  physics setting first.

## Variables and reaction forces

| Variable                              | Meaning                                  | Validated on                                            |
| ------------------------------------- | ---------------------------------------- | ------------------------------------------------------- |
| `u`, `v`, `w`                         | displacement components, no prefix       | `SmCantileverEigenfrequency`                            |
| `solid.mises`, `solid.disp`           | von Mises stress, displacement magnitude | `SmPerforatedPlateStationary`, `EcHtSmBusbarStationary` |
| `solid.sx`, `solid.sy`, `solid.sz`    | stress components, 3D                    | `EcHtSmCubeTransient`, `SmPerforatedPlateStationary`    |
| `solid.RFx`, `solid.RFy`, `solid.RFz` | reaction-force components                | `EcHtSmBusbarStationary` (eliminated on `Fixed`)        |

- On a `Fixed` face, the constraint can be enforced by elimination, so
  `intop(solid.RFx)` read zero in `EcHtSmBusbarStationary`, while `intop(solid.sx)`
  over the same face gave the reaction. Use the stress integral when the reaction
  variable is eliminated.

## Defaults that matter

| Property                                     | Default in v2027 | Action                                                  |
| -------------------------------------------- | ---------------- | ------------------------------------------------------- |
| `SolidMechanics.StructuralTransientBehavior` | `IncludeInertia` | write `Quasistatic` for a slow thermal or electric load |

Provenance: `SmPerforatedPlateStationary`, `SmCantileverEigenfrequency`,
`EcHtSmCubeTransient`, `EcHtSmBusbarStationary`, the transient-behavior probes and
COMSOL v2027.

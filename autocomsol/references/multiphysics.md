# Multiphysics couplings

This file covers coupling nodes that bind two physics interfaces, their input keys, the selection each one needs, and the creation order that makes them bind.

## `multiphysics()` is the coupling container

A coupling node is created on the component's multiphysics container; there is no `coupling()` call.

```java
model.component("comp1").multiphysics().create("emh1", "ElectromagneticHeating");
model.component("comp1").multiphysics("emh1").set("EMHeat_physics", "ec");
model.component("comp1").multiphysics("emh1").set("Heat_physics", "ht");
```

- `multiphysics().create(tag, type)` takes no geometry argument; the node spans the component.
- Couplings are created through `multiphysics()`, not `coupling()`.
- The tag is free; the reference cases use `emh1` for electromagnetic heating and `te1` for thermal expansion.
- A node binds physics interfaces by their tags (`"ec"`, `"ht"`, `"solid"`), not by interface type, so two interfaces of the same type stay distinguishable.
- Multi-field models stack nodes on the same container: `EcTSmCubeTransient` holds `emh1` and `te1` side by side.
- There is no study-side counterpart to create; coupling is a component property, and the study only solves the assembled system.

Evidence: EcTCylinderStationary, EcTSmCubeTransient, EcTSmBusbarStationary, COMSOL 6.2.

## ElectromagneticHeating

Feeds the resistive loss of an electric-currents interface into a heat transfer interface as a volume heat source.

```java
model.component("comp1").physics().create("ec", "ConductiveMedia", "geom1");
model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
model.component("comp1").multiphysics().create("emh1", "ElectromagneticHeating");
model.component("comp1").multiphysics("emh1").set("EMHeat_physics", "ec");
model.component("comp1").multiphysics("emh1").set("Heat_physics", "ht");
```

- Two keys only: `EMHeat_physics` names the source (an electric-currents interface) and `Heat_physics` the destination.
- No selection is written: the reference cases never call `selection()` on `emh1`, and the node applies on the domains both interfaces cover.
- The resistive loss it supplies is the exported quantity `ec.Qrh`; a steady electro-thermal model then needs no manual heat source feature.
- The source is an electric-currents interface and the destination a heat transfer interface: the node adds the resistive loss to the heat equation, one way.
- Where the heat is generated is still decided by the materials: in the coaxial case the core carries `sigma1` and the shell `sigma2`, so the resistive loss is confined to the core.
- Requires the ACDC and Heat Transfer modules.

Evidence: EcTCylinderStationary (two-material coaxial core/shell), EcTSmCubeTransient, EcTSmBusbarStationary, COMSOL 6.2.

## ThermalExpansion

Feeds the temperature field into the solid mechanics interface as thermal strain.

```java
model.component("comp1").multiphysics().create("te1", "ThermalExpansion");
model.component("comp1").multiphysics("te1").selection().set(new int[] {1});
model.component("comp1").multiphysics("te1").set("Heat_physics", "ht");
model.component("comp1").multiphysics("te1").set("Solid_physics", "solid");
model.component("comp1").multiphysics("te1").set("minput_strainreferencetemperature_src", "userdef");
model.component("comp1").multiphysics("te1").set("minput_strainreferencetemperature", "Tref");
```

- `Heat_physics` names the temperature source, `Solid_physics` the structural destination.
- An explicit domain selection is mandatory: with no selection the node selects no domain, the thermal strain is zero and every stress vanishes on a clean solve.
- `alpha_mat` defaults to `from_mat`, so the expansion coefficient comes from the material property `thermalexpansioncoefficient` — a 9-component vector (`alpha` on the diagonal, zeros off it).
- The strain reference temperature is `minput_strainreferencetemperature`; its source `minput_strainreferencetemperature_src` defaults to `fromCommonDef`, so write `userdef` together with the temperature expression to pin it.
- The reference temperature may be a dedicated parameter (`Tref` in the cube case) or the ambient temperature (`T0` in the busbar); it only has to be the temperature the material expansion coefficient is referenced to.
- The selection can be a named selection that covers every domain of the model rather than a hardcoded entity list: the busbar case binds `geom1_uni1_dom` across its seven domains.
- The node contributes to the linear elastic material `lemm1`; a model without `SolidMechanics` has nothing to couple into.

Evidence: EcTSmCubeTransient (explicit `{1}` and a user-defined `Tref`), EcTSmBusbarStationary (named selection, ambient as reference temperature), COMSOL 6.2.

## Selection semantics on a coupling node

`emh1` needs no selection, `te1` needs one, and the two ways to write it are an entity list and a named selection.

```java
// entity list: the single domain of a one-domain model
model.component("comp1").multiphysics("te1").selection().set(new int[] {1});
// named selection published by the geometry of a multi-domain model
model.component("comp1").multiphysics("te1").selection().named("geom1_uni1_dom");
```

- Both forms bind a domain selection; neither takes a geometry or dimension argument, unlike a mesh size selection.
- An empty selection is the trap: no error, no strain, zero stress. A model whose stresses are identically zero with a clean solve should be checked here first.
- The electromagnetic heating node takes the same methods but the reference cases never call them, so an explicit selection there is unvalidated ground.

Evidence: EcTSmCubeTransient (entity list), EcTSmBusbarStationary (named selection), COMSOL 6.2.

## Ordering: interfaces exist before the coupling node

A node resolves `EMHeat_physics`, `Heat_physics` and `Solid_physics` against interfaces that already exist on the component, so create the interfaces first.

```java
// interfaces first
model.component("comp1").physics().create("ec", "ConductiveMedia", "geom1");
model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
model.component("comp1").physics().create("solid", "SolidMechanics", "geom1");
// then the coupling nodes, in the direction the physics flows
model.component("comp1").multiphysics().create("emh1", "ElectromagneticHeating");
model.component("comp1").multiphysics("emh1").set("EMHeat_physics", "ec");
model.component("comp1").multiphysics("emh1").set("Heat_physics", "ht");
model.component("comp1").multiphysics().create("te1", "ThermalExpansion");
model.component("comp1").multiphysics("te1").set("Heat_physics", "ht");
model.component("comp1").multiphysics("te1").set("Solid_physics", "solid");
```

- Every reference case follows this order: `EcTSmCubeTransient` and `EcTSmBusbarStationary` create all three interfaces, then `emh1` (electric to thermal), then `te1` (thermal to structural).
- Physics features may be written after the coupling node — `EcTSmBusbarStationary` sets `lemm1` properties and `Fixed` after `emh1` exists; only the interface itself must come first.
- Ordering is not the same as adjacency: bind the node to the interface you want by tag, and do not rely on the node picking the first interface of a type.

Evidence: EcTSmCubeTransient, EcTSmBusbarStationary, COMSOL 6.2.

## One node or two

The number of coupling nodes equals the number of physics-to-physics hand-offs, not the number of interfaces.

```java
// electro-thermal: one hand-off, one node
model.component("comp1").multiphysics().create("emh1", "ElectromagneticHeating");
model.component("comp1").multiphysics("emh1").set("EMHeat_physics", "ec");
model.component("comp1").multiphysics("emh1").set("Heat_physics", "ht");
// electro-thermal-structural: the heat node plus a structural hand-off
model.component("comp1").multiphysics().create("te1", "ThermalExpansion");
model.component("comp1").multiphysics("te1").set("Heat_physics", "ht");
model.component("comp1").multiphysics("te1").set("Solid_physics", "solid");
```

- Two physics interfaces need one node (`EcTCylinderStationary`); three need two (`EcTSmCubeTransient`, `EcTSmBusbarStationary`).
- The tag map assigns `emh1` to the EcT combination and `te1` to the TSm combination, so a thermal-structural model is the single `te1` node.
- The heat transfer interface is the shared endpoint of the chain: it receives heat from `emh1` and supplies temperature to `te1`.

Evidence: EcTCylinderStationary, EcTSmCubeTransient, EcTSmBusbarStationary, COMSOL 6.2.

## Failure modes

A wrong or missing binding degrades silently, so read the node back before solving.

```java
// the trap: a coupling node with no selection
model.component("comp1").multiphysics().create("te1", "ThermalExpansion");
model.component("comp1").multiphysics("te1").set("Heat_physics", "ht");
model.component("comp1").multiphysics("te1").set("Solid_physics", "solid");
// the same node with the selection that makes the strain nonzero
model.component("comp1").multiphysics("te1").selection().set(new int[] {1});
```

- No selection on `te1`: strain zero, stresses vanish, batch exits zero, no log flag.
- Read the binding keys back with `getString(...)` on the node to confirm the tags that were actually stored.
- Catch the silent case with an independent numerical check on the coupled field, not with the exit code.

Evidence: EcTSmCubeTransient, EcTSmBusbarStationary, COMSOL 6.2.

## Coupling node map

Node types and the keys each one binds.

| Node type string         | Tag convention | Keys                                                                                                          | Effect                                         |
| ------------------------ | -------------- | ------------------------------------------------------------------------------------------------------------- | ---------------------------------------------- |
| `ElectromagneticHeating` | `emh1`         | `EMHeat_physics`, `Heat_physics`                                                                              | resistive loss `ec.Qrh` into the heat equation |
| `ThermalExpansion`       | `te1`          | `Heat_physics`, `Solid_physics`, `minput_strainreferencetemperature`, `minput_strainreferencetemperature_src` | thermal strain into `lemm1`                    |

Node layout of the reference models.

| Case                  | Interfaces          | Coupling nodes |
| --------------------- | ------------------- | -------------- |
| EcTCylinderStationary | `ec`, `ht`          | `emh1`         |
| EcTSmCubeTransient    | `ec`, `ht`, `solid` | `emh1`, `te1`  |
| EcTSmBusbarStationary | `ec`, `ht`, `solid` | `emh1`, `te1`  |

Module requirements per coupled physics set.

| Coupled physics       | Modules required                          |
| --------------------- | ----------------------------------------- |
| `ec` + `ht`           | ACDC, Heat Transfer                       |
| `ec` + `ht` + `solid` | ACDC, Heat Transfer, Structural Mechanics |

Evidence: EcTSmCubeTransient, EcTSmBusbarStationary, EcTCylinderStationary, COMSOL 6.2.

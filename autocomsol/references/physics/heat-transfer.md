# Heat transfer

## HeatTransfer

`HeatTransfer` is the solid heat transfer interface. Its domain feature is
`solid1` (`SolidHeatTransferModel`), the primary variable is `T`, and the
material keys are `thermalconductivity`, `density` and `heatcapacity`.

```java
model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
```

- `HeatTransferInSolids` is not registered; `HeatTransfer` is the solid
  interface.
- A temperature-dependent conductivity is a material expression that references
  `T`; no extra study setting is required for the plain stationary case.
- Do not name a parameter `rho` or `Cp` (or another physics variable). The cases
  use `rho_val` and `Cp_val`.

## Temperature and heat-flux boundaries

The feature strings are `TemperatureBoundary` and `HeatFluxBoundary`. The latter
imposes a flux and becomes a convective (Robin) condition when `HeatFluxType` is
set to `ConvectiveHeatFlux`.

```java
model.component("comp1").physics("ht").feature("init1").set("T", "Tinf");
model.component("comp1").physics("ht").create("temp_bot", "TemperatureBoundary", 1);
model.component("comp1").physics("ht").feature("temp_bot").selection().named("bottom");
model.component("comp1").physics("ht").feature("temp_bot").set("T0", "T0");

model.component("comp1").physics("ht").create("hf_conv", "HeatFluxBoundary", 1);
model.component("comp1").physics("ht").feature("hf_conv").selection().named("wall");
model.component("comp1").physics("ht").feature("hf_conv").set("HeatFluxType", "ConvectiveHeatFlux");
model.component("comp1").physics("ht").feature("hf_conv").set("Text", "Tinf");
model.component("comp1").physics("ht").feature("hf_conv").set("h", "h_conv");
```

- `Temperature` and `HeatFlux` are not registered; use the `...Boundary`
  feature types.
- The dimension argument is 1 for an edge feature of a 2D component and 2 for a
  face feature of a 3D component.
- A boundary with no heat feature stays insulated (the default `ins1`).
- `T0`, `HeatFluxType`, `h` and `Text` all carry defaults the model must override
  for an imposed or convective condition. Read the defaults before writing; they
  are listed below.
- Do not name a convection-coefficient parameter `h`: it is a COMSOL built-in
  and the solve fails with `Duplicate parameter/variable name`. Use `h_conv`.

## Defaults that matter

| Property                        | Default in v2027        | Action                                                                    |
| ------------------------------- | ----------------------- | ------------------------------------------------------------------------- |
| `TemperatureBoundary.T0`        | `293.15[K]`             | write the boundary temperature; `T0_src` is already `userdef`             |
| `HeatFluxBoundary.HeatFluxType` | `GeneralInwardHeatFlux` | write `ConvectiveHeatFlux` for convection                                 |
| `HeatFluxBoundary.h`            | `0`                     | write the coefficient; `HeatTransferCoefficientType` is already `UserDef` |
| `HeatFluxBoundary.Text`         | `293.15[K]`             | write the ambient temperature                                             |

- Removing a `set` that writes a default is a behavior change to verify, not a
  refactor to reason about. Re-run the analytic check at the same tolerance after
  removing it.

## Validated thermal variables

| Variable | Meaning     | Validated on                                           |
| -------- | ----------- | ------------------------------------------------------ |
| `T`      | temperature | `EcHtSmCubeTransient`, `EcHtCoaxialCylinderStationary` |

Provenance: `EcHtSmCubeTransient`, `HtAnnulusTransient`, `EcHtCoaxialCylinderStationary`,
`HtSlabNonlinearStationary`, the default-read probes and COMSOL v2027.

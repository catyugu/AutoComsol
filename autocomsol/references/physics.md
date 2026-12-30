# Physics interfaces

Each physics interface string is a registered runtime key. The domain feature
tag is the node that carries the material properties and the primary field.

## Interface registry

| Interface string       | Case prefix | Domain feature tag (op class)                 | Material property keys                                            | Primary variable |
| ---------------------- | ----------- | --------------------------------------------- | ----------------------------------------------------------------- | ---------------- |
| `ConductiveMedia`      | `Ec`        | `cucn1` (`CurrentConservation`)               | `electricconductivity`, `relpermittivity`                         | `V`              |
| `Electrostatics`       | `Es`        | `ccn1` (`ChargeConservation`)                 | `epsilonr`                                                        | `V`              |
| `HeatTransfer`         | `Ht`        | `solid1` (`SolidHeatTransferModel`)           | `thermalconductivity`, `density`, `heatcapacity`                  | `T`              |
| `SolidMechanics`       | `Sm`        | `lemm1` (`LinearElasticMaterial`)             | `E`, `nu` on `lemm1` (`E_mat`/`nu_mat` = `userdef` or `from_mat`) | `u`, `v`, `w`    |
| `ElectromagneticWaves` | `Emw`       | `wee1` (`WaveEquationElectric`, auto-created) | material model `RefractiveIndex`, property `n`                    | `electricfield`  |

A reference case name begins with the case prefixes of the interfaces it uses,
concatenated (`EcHtSm` for current, heat transfer and solid mechanics).

```java
model.component("comp1").physics().create("ec", "ConductiveMedia", "geom1");
model.component("comp1").physics().create("es", "Electrostatics", "geom1");
model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
model.component("comp1").physics().create("solid", "SolidMechanics", "geom1");
model.component("comp1").physics().create("emw", "ElectromagneticWaves", "geom1");
```

- The reference cases use the domain tags `cucn1`, `ccn1`, `solid1`, `lemm1`,
  `wee1`; read `physics(tag).feature().tags()` and `getType()` before binding a
  feature to a tag. Material properties are written through
  `material(tag).propertyGroup("def").set(...)`, except the elastic pair that
  `lemm1` takes itself when `E_mat`/`nu_mat` are `userdef`.
- `ConductiveMedia` needs `relpermittivity` as well as `electricconductivity`
  for `CurrentConservation`.
- `HeatTransfer` is the solid heat transfer interface; `HeatTransferInSolids` is
  not registered.
- `ElectromagneticWaves` sets `DisplacementFieldModel=RefractiveIndex` on
  `wee1`, so the material `n` drives the wave equation.
- `Electrostatics` is registered but has no bundled case; treat its feature and
  variable claims as registration-level until probed.

Field-specific features, defaults and validated variables are in:

| Physics                           | Topic                              |
| --------------------------------- | ---------------------------------- |
| Electric currents, electrostatics | `physics/electric-currents.md`     |
| Heat transfer                     | `physics/heat-transfer.md`         |
| Solid mechanics                   | `physics/solid-mechanics.md`       |
| Electromagnetic waves             | `physics/electromagnetic-waves.md` |

## Rejected and unvalidated strings

The names below fail at `create` time unless marked otherwise.

| String                                                                         | Status                      | Use instead                                 |
| ------------------------------------------------------------------------------ | --------------------------- | ------------------------------------------- |
| `ElectricCurrents`                                                             | not registered              | `ConductiveMedia`                           |
| `HeatTransferInSolids`                                                         | not registered              | `HeatTransfer`                              |
| `MagneticFields`, `MagneticFieldsNoCurrents`, `MagneticAndElectricFields`      | not registered              | no bundled replacement                      |
| `InductionCurrents`, `MagneticFieldsCurrentsOnly`, `ElectricInductionCurrents` | registered, no bundled case | probe first; presence is dimension-specific |
| `FixedConstraint`, `PrescribedDisplacement`                                    | not registered              | `Fixed` or `Roller`                         |
| `Temperature`, `HeatFlux`                                                      | not registered              | `TemperatureBoundary`, `HeatFluxBoundary`   |

- `MagneticFieldsCurrentsOnly` is registered in 3D ACDC and absent from the 2D
  list. Keep its dimension explicit.
- Registration is not behavior evidence. A string that is in no reference or
  validated table needs a probe (`api-evidence.md`).

Provenance: v2027 `ModelApiHelper.getPhysicsInterfaces` and
`getPhysicsFeatures` queries, the reference cases, and COMSOL v2027.

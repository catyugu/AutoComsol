# Electric currents and electrostatics

## ConductiveMedia

`ConductiveMedia` is the electric-currents interface. Its domain feature is
`cucn1` (`CurrentConservation`) and the primary variable is `V`.

```java
model.component("comp1").physics().create("ec", "ConductiveMedia", "geom1");
```

- Set both `electricconductivity` and `relpermittivity` on the material.
- `ElectricCurrents` is not registered; use `ConductiveMedia`.
- The resistive loss variable `ec.Qrh` is the source that
  `ElectromagneticHeating` transfers into heat (`multiphysics.md`).

## Terminal and Ground

`Terminal` and `Ground` are boundary features of the ACDC interfaces. A voltage
terminal must write `TerminalType` explicitly because the default is the charge
type.

```java
model.component("comp1").physics("ec").create("term1", "Terminal", 2);
model.component("comp1").physics("ec").feature("term1").selection().named("top");
model.component("comp1").physics("ec").feature("term1").set("TerminalType", "Voltage");
model.component("comp1").physics("ec").feature("term1").set("V0", "V0");
model.component("comp1").physics("ec").create("gnd1", "Ground", 2);
model.component("comp1").physics("ec").feature("gnd1").selection().named("bottom");
```

- The dimension argument is 2 for a face feature of a 3D component and 1 for an
  edge feature of a 2D component.
- `TerminalType` defaults to the charge type. Omitting it leaves a trivial
  potential field, and the solve stays clean with no warning.
- `V0` is an expression string: a parameter name or a number with units.

## Electrostatics

`Electrostatics` is the charge-conservation interface: domain tag `ccn1`,
primary variable `V`, material key `epsilonr`.

- Registration is established, but no bundled case exercises it. Its features
  and variables need a probe before they are used as behavior evidence.
- `es.normE` is the electric-field magnitude in the interface's variable map, not
  a numerically validated case variable.

## Validated electric variables

| Variable   | Meaning                       | Validated on                                          |
| ---------- | ----------------------------- | ----------------------------------------------------- |
| `V`        | electric potential            | `EcSquareStationary`, `EcHtCoaxialCylinderStationary` |
| `ec.normJ` | current density magnitude     | `EcSquareStationary`                                  |
| `ec.Qrh`   | resistive (Joule) heat source | `EcHtSmBusbarStationary`                              |
| `es.normE` | electric field magnitude      | tag map only, no bundled case                         |

## Defaults that matter

| Property                | Default in v2027 | Action                                 |
| ----------------------- | ---------------- | -------------------------------------- |
| `Terminal.TerminalType` | `Current`        | write `Voltage` for a voltage terminal |

Provenance: `EcSquareStationary`, `EcHtCoaxialCylinderStationary`,
`EcHtSmCubeTransient`, `EcHtSmBusbarStationary`, the default-read probes and the
`ModelApiHelper` registry on COMSOL v2027.

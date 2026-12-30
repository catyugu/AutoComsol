# Electromagnetic waves

## ElectromagneticWaves

`ElectromagneticWaves` uses the auto-created domain feature `wee1`
(`WaveEquationElectric`) and the `electricfield` variable map. The material model
is `RefractiveIndex` with property `n`; write `DisplacementFieldModel` so the
material index drives the wave equation.

```java
model.component("comp1").physics().create("emw", "ElectromagneticWaves", "geom1");
model.component("comp1").physics("emw").feature("wee1").set("DisplacementFieldModel", "RefractiveIndex");
```

- The refractive-index material model is
  `materialModel().create("RefractiveIndex", "RefractiveIndex")` plus
  `propertyGroup("RefractiveIndex").set("n", ...)`; `n` is a flat 9-component
  string array with `n` on the diagonal and zeros off it (`materials.md`).
- Element order uses `order_electricfield` with the curl-family codes
  (`mesh-discretization.md`).

## Ports and Floquet periodic conditions

`Port` and `PeriodicCondition` are boundary features. A plane-wave unit cell
needs a periodic port on each face normal to propagation and a Floquet condition
on each periodic face pair.

```java
model.component("comp1").physics("emw").create("port1", "Port", 2);
model.component("comp1").physics("emw").feature("port1").selection().named("port_bottom");
model.component("comp1").physics("emw").feature("port1").set("PortName", "1");
model.component("comp1").physics("emw").feature("port1").set("PortType", "Periodic");
model.component("comp1").physics("emw").feature("port1").set("Eampl", new String[][] {{"0"}, {"1"}, {"0"}});

model.component("comp1").physics("emw").create("pc1", "PeriodicCondition", 2);
model.component("comp1").physics("emw").feature("pc1").selection().named("x_pair");
model.component("comp1").physics("emw").feature("pc1").set("PeriodicType", "Floquet");
model.component("comp1").physics("emw").feature("pc1").set("Floquet_source", "FromPeriodicPort");
```

- A periodic port also takes `n` (9-component refractive index), `alpha1_inc`
  (incidence angle), `Pin` and `PortExcitation` (`on` for the excited port, `off`
  for the receiving one).
- `SlitType`, `PortOrientation` and `InputType` default to `PECBacked`,
  `ForwardPort` and `E` and still read back that way after `PortType=Periodic`.
  Re-read them after changing an enum key.
- A Floquet pair must be mesh-identical. Bind `IdenticalMesh` with
  `selection("group1")`/`selection("group2")` on the same two face selections
  that the periodic conditions use (`mesh-discretization.md`).
- S-parameters are `emw.S11`, `emw.S21` and the dB forms `emw.S11dB`,
  `emw.S21dB`. They are results in a `Global` plot, not primary field variables.

## Defaults that matter

| Property        | Default in v2027 | Action                                      |
| --------------- | ---------------- | ------------------------------------------- |
| `Port.PortType` | `UserDefined`    | write the mode or periodic type when needed |

Provenance: `EmwDielectricSlabFrequencyDomain`, the port/property default reads and COMSOL
2027.0.0.305.

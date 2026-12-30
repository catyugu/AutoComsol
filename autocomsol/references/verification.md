# Verification levels and independent checks

Match the check to the claim, and make the check independent of the model that
produced the number. A clean batch log proves that COMSOL ran; it does not
prove that the model is right.

## A clean solve is not a correct model

A zero exit code and a plausible field do not prove the model. These failure
modes all solve cleanly and often raise no warning:

- a default enum: a voltage terminal without an explicit
  `TerminalType="Voltage"` defaults to the charge type and returns a trivial
  field;
- a legal but inert property: a key that `hasProperty` lists and `set` accepts
  can still be ignored by the solver;
- a partial selection: a boolean splits a boundary into patches, and a feature
  covering one patch is off by roughly half;
- a silent no-op: a mesh export on a model with no solved dataset writes no
  file and raises nothing;
- a dataset or unit mismatch: a 3D field read through a 2D dataset, a stress in
  Pa compared with a threshold in MPa, or a temperature in K reported as C;
- a solver default that changed between versions: the model still converges,
  with a different discretization or result.

Detect these with the checks below, not with the exit code. The batch gate in
`execution.md` only proves that the expected files exist and the log is clean.

## Evidence levels: existence, configuration, behavior, numerics

Keep the four levels separate (their full definition is in `api-evidence.md`).

| Level           | Claim                                                               | Test                                                           |
| --------------- | ------------------------------------------------------------------- | -------------------------------------------------------------- |
| A existence     | the class, feature type, property, or enum exists                   | `ModelApiHelper`, `hasProperty`, `getAllowedPropertyValues`    |
| B configuration | the value was stored and the selection bound the intended entities  | `getString`, `selection().entities()`, tag and count checks    |
| C behavior      | changing the setting changes the solution in the intended direction | a minimal model or a controlled two-configuration experiment   |
| D numerical     | the result matches an independent reference or a converged limit    | analytic solution, conservation, mesh and time-step refinement |

A successful `set` is B, not C. A converged solve is not D. State the level of
the claim and the level of the evidence when reporting a result.

Evidence: `ProbeSuite` (`physics.shape_order`, contract for every interface
family), `SmPlateHoleStationary` (a numeric effect of the order and the mesh);
v2027 regression; COMSOL 2027.0.0.305.

## Analytic versus physical tier

A case is analytic when an independent closed-form solution exists, and
physical when acceptance has to rest on reasonableness instead.

| Tier     | Reference solution                                                                        | Acceptance                                                                                               | Directory            |
| -------- | ----------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------- | -------------------- |
| analytic | closed-form field, Bessel or Fourier series, variable transform, Fabry-Pérot S-parameters | pointwise or shape comparison at a stated tolerance                                                      | `examples/analytic/` |
| physical | none (complex geometry, or a build baseline)                                              | imposed boundary values, field ranges, symmetry, conservation, constitutive identities, mesh convergence | `examples/physical/` |

- Prefer the analytic tier whenever a solution is available; the physical tier
  is the fallback, not the default.
- A new case with only a plausible-looking field belongs in `physical`, and its
  acceptance list must still be written down.
- The tier is recorded once, in the case registry, and decides which
  verification script runs.

Evidence: the analytic and physical tiers as exercised by
`EcSquareStationary` and `EcTSmBusbarStationary`; COMSOL 2027.0.0.305.

## Independent-check strategies

Use the strongest available reference first, and add the cheaper invariants even
when an analytic comparison exists.

```python
headers, rows = load_csv(csv_path)
arr = np.array(rows, dtype=float)
r = np.hypot(arr[:, 0], arr[:, 1])
mid = np.abs(arr[:, 2]) < 0.02 # mid-plane samples only
dev = np.abs(arr[mid, 4] - analytic_T(r[mid]))
checks.append(check("T_core_profile", dev.max() < 3.0, round(dev.max(), 3), "< 3 K", "K"))
```

- Compare against an analytical solution when geometry and boundary conditions
  allow it.
- Check imposed boundary values and physically valid ranges.
- Check symmetry, conservation, and constitutive identities.
- For discretization-sensitive results, compare two meshes instead of one.
- The exported CSV is the check's input, so export the coordinates and fields
  the comparison needs.
- The report gate is stricter than the checks: it returns PASS only when the
  CSV is non-empty, contains no NaN or Inf, and every check is true.
- Check the units of the exported column and of the threshold. A denominator is
  part of the threshold: state whether a tolerance is relative to the peak
  rise, the local rise, or a fixed value.

Evidence: `EcTCylinderStationary` (mid-plane profiles and report gate),
`SmPlateHoleStationary`; COMSOL 2027.0.0.305.

## Clean-zone sampling and singularities

Compare the analytic profile only where its premises hold, and exclude the
boundary layers by name in the script.

- Saint-Venant end effects, hole-edge singularities, and load-edge corners are
  excluded before the comparison, not tolerated afterwards.
- The excluded band is chosen from where the premise holds; widening it until
  the check passes is a threshold relaxation in disguise.
- On `SmPlateHoleStationary` the clean zone is `x` from 0.08 to 0.45, and the
  hole-rim samples are restricted to the mid-quarter of the plate thickness
  (`|z - t/2| < t/4`). The hole wall meets the free top and bottom surfaces at a
  corner; the nodal stress there is not the through-thickness stress
  concentration. On v2027 the base mesh read 2.88 in the mid-thickness band and
  a refined mesh read 2.86, while a single near-surface node read up to 3.68 on
  the base mesh and 3.23 on the refined mesh. Excluding that layer is a
  premise, not a tolerance change.
- Report the number of clean-zone samples; a zone with ten points proves little.
- A pointwise peak at a boundary is mesh-dependent. Prefer an interior clean
  zone or a native `Maximum` on the intended entity, and report which one was
  used.

Evidence: `SmPlateHoleStationary` (v2027 base 13,803 elements and refined
27,447 elements, mid-thickness Kt 2.88 and 2.86; near-surface outliers 3.68 and
3.23); COMSOL 2027.0.0.305.

## Conservation, reaction balance, and units

- Close an energy balance with native integrals: a wall convective loss is
  `intop_wall(h_conv*(T-T_amb))`; compare it with the Joule input
  `intop_domain(ec.Qrh)` or with the imposed flux. The two expressions must use
  the same dataset and the same entity dimension.
- Check a force balance locally or globally. A `Fixed` constraint can be
  enforced by elimination, so a reaction variable can read zero there; use the
  stress integral over the constrained face when the variable is eliminated.
  In `EcTSmBusbarStationary`, `intop(solid.RFx)` read zero on the fixed faces
  while `intop(solid.sx)` over the same faces gave the reaction.
- Use the unit of the exported column in the comparison. `solid.sx` is in Pa,
  `T` is in K in the saved database, and a parameter `1[m]` is not a bare 1.
- A linear elastic stress above yield is an upper bound, not a design stress.
  Check the constitutive range before presenting a peak; the one-way field can
  remain valid while the stress is only elastic.
- Do not compare a quadrature `Maximum` with a vertex `Data` export and call the
  difference a modeling error. They sample different locations; use one route
  consistently.

Evidence: `EcTCylinderStationary`, `EcTSmBusbarStationary`, and `SmPlateHoleStationary` (v2027),
`ProbeSuite` `thermal.native_results` (volume average 348.15 K, integral
0.34815 K\*m^3, centre point 348.15 K on a linear field); COMSOL 2027.0.0.305.

## Mesh and time-step convergence

- Compare at least two meshes for a discretization-sensitive claim. On the
  plate, the mid-thickness clean zone changed from 2.88 to 2.86 when the hole
  wall was refined from 2.5 mm to 1.25 mm; that is the evidence that the
  clean-zone value is usable, not just one mesh passing.
- A stress peak at a hole or a re-entrant corner is singular or nearly
  singular. A pointwise peak converges slowly; a clean-zone value or a
  resultant force is the better acceptance quantity.
- For a transient problem, check the time-step list and the stored time values.
  A too-coarse output list can allow a large time-stepping error even when the
  solver's internal error control is active.
- Raising the element order and shrinking the mesh are both budget decisions.
  The degree of freedom count is what the solver pays for; a coarse quadratic
  mesh can be more accurate than a fine linear one for a smooth field.
- Do not change the mesh only until the check passes; report the two mesh
  results and the trend.

Evidence: `SmPlateHoleStationary` (base and refined meshes), `ProbeSuite`
(`mesh.named_size`, `physics.shape_order`), `EcTSmCubeTransient` (time list);
COMSOL 2027.0.0.305.

## Eigenvalues and mode identification

- Sort eigenvalues by frequency before comparing with an analytic sequence;
  solver ordering is not guaranteed.
- Identify a mode by its shape (dominant displacement component on a tip or
  surface), not by its index. A degenerate bending pair has the same analytic
  frequency and two orthogonal shapes; assert both frequencies against the
  same analytic value and check that the two shapes are different.
- Report the count requested (`neigs`) and the count returned. A mode near a
  boundary or a poorly resolved mesh can be spurious.
- On `SmCantileverEigenfrequency` the first bending pair is checked at the
  analytic 36.19 Hz; the next pair is checked in a wider band.

Evidence: `SmCantileverEigenfrequency`; COMSOL 2027.0.0.305.

## Coupling direction and feedback

- `ElectromagneticHeating` is one-way: it transfers the resistive loss
  `ec.Qrh` into the heat equation. It does not feed temperature back into the
  electrical conductivity. A temperature-dependent conductivity is a two-way
  coupling only if that property expression references `T` and the study is
  solved with the appropriate coupled material model.
- `ThermalExpansion` transfers the temperature field from heat transfer into
  the structural material; it is not a feedback into the thermal solve.
- Check whether the claim is one-way or two-way, and whether the material
  property actually closes the loop. A converged one-way solve does not prove
  the two-way behavior.
- A multiphysics node with no domain selection may cover no domain and silently
  produce zero coupling. Check the interface endpoints and the node's selection
  before blaming the solver.

Evidence: `EcTCylinderStationary` and `EcTSmCubeTransient` (`emh1`, `te1`);
`EcTSmBusbarStationary` (named selection); COMSOL 2027.0.0.305.

## Dataset and sweep indexing

- Bind every plot group, numerical evaluation, and export to an explicit
  dataset tag (`dset1` for the first solved study). A 2D plot group needs a 2D
  dataset; do not bind it to a 3D dataset.
- A parametric or frequency sweep stores one solution per parameter value in
  the same dataset. Read the parameter values (`freq`, `t`, or the sweep
  parameter) from the evaluation, not from the row order of the CSV.
- `Data` export repeats the vertex block for each stored solution; a long-format
  `Plot` export stacks one block per expression. Parse by the header, not by a
  fixed line count.
- `EvalGlobal.getReal()` is expression-major: one row per expression, one
  column per evaluation point. A transient run has one column per stored time.
- A point value needs a `CutPoint3D` dataset; `EvalPoint` reads its location
  from the dataset it is bound to.
- Check that the dataset you evaluate is the one the study produced after the
  current parameter change, not a cached solution from before the change.

Evidence: `EmwSlabSweepFrequency` (frequency sweep), `EcTSmCubeTransient`
(transient averages), `SmCantileverEigenfrequency` (mode index), `ProbeSuite`
(`thermal.native_results`, `CutPoint3D`); COMSOL 2027.0.0.305.

## Diagnosis order after a wrong or failed result

1. Re-read the acceptance criterion and the analytic premise; is the tolerance
   or the reference valid for this geometry?
2. Check the compile/API layer: the class, feature type, property key, and
   enum were actually accepted.
3. Check geometry and selections: entity counts, dimension, and the selection
   the feature actually resolves to.
4. Check materials and physics: property keys, units, boundary conditions, and
   reference values.
5. Check mesh and study: element count, element order, time or frequency list,
   and the study type.
6. Check the solver log: convergence, matrix, memory, and the error banner.
7. Check the dataset and export: correct dataset, correct expression, correct
   units, and the current run's files.
8. Only then change a threshold, and only with a mathematical or convergence
   argument recorded in the case.

Do not hide a failure by changing the design premise, using a different
boundary condition, or discarding an unconverged parameter point.

## Do not silently change the physics to get a pass

The following are forbidden unless the user asked for them and the change is
reported:

- changing boundary conditions or adding extra constraints;
- changing material properties;
- dropping a non-converged parameter point;
- ignoring a failed time step;
- relaxing a user-specified accuracy requirement;
- changing a transient problem into a steady one;
- changing a dynamic problem into a quasi-static one;
- linearizing a nonlinear problem;
- replacing the delivered model with an unstated simplification.

A simplification is allowed as a diagnostic tool, but it must be labelled as a
diagnostic model and kept separate from the delivered model.

## Report the result honestly

Report the model version and build, the execution path, the solved quantity,
the independent reference, the measured error, and the verification level.
State explicitly when a case was skipped, a heavy run was not executed, or a
capability was blocked. Do not report BLOCKED, SKIPPED, or a partial run as
PASS.

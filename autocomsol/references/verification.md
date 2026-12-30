# Verification

Match the check to the claim, and make the check independent of the model that
produced the number. A clean batch log proves that COMSOL ran; it does not prove
that the model is right.

## A clean solve is not a correct model

A zero exit code and a plausible field do not prove the model. These failure
modes solve cleanly and often raise no warning:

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

## Evidence levels

This is the single definition of the four levels. Keep the question and the
evidence level separate; a successful call at one level does not prove the next.

| Level                   | Question                                                                                      | Cheapest evidence                                                                                      | Not sufficient for                                |
| ----------------------- | --------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------ | ------------------------------------------------- |
| A existence             | Does the class, branch, feature type, property, enum, physics interface or variable exist?    | `ModelApiHelper`; `hasProperty`, `properties`, `getAllowedPropertyValues`; compile against the API jar | correct configuration or behavior                 |
| B configuration         | Did the value stick, and did the selection bind the intended entities?                        | `getString` read-back; `selection().entities()`; tags and counts in the model tree                     | that the setting changes the solution             |
| C behavior              | Does this setting change the solution in the intended direction?                              | a minimal model with a known reference or a controlled two-configuration experiment                    | numerical agreement with an independent reference |
| D numerical correctness | Does the result match an analytic solution, a conservation law or a converged discretization? | the analytic case, a conservation check, mesh and time-step refinement                                 | API availability or general applicability         |

- An API existence check is not behavior evidence. A configuration read-back is
  not numerical evidence. Do not upgrade a claim to D because the batch log is
  clean or the field looks plausible.
- A successful `set` is B, not C. A converged solve is not D. State the level of
  the claim and the level of the evidence when reporting a result.
- How to establish levels A and B is in `api-evidence.md`.

## Reference strength

Use the strongest available reference, and add cheaper invariants even when an
analytic comparison exists.

| Strength     | Reference                                                                                 | Acceptance                                                                                               |
| ------------ | ----------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| analytic     | closed-form field, Bessel or Fourier series, variable transform, Fabry-Pérot S-parameters | pointwise or shape comparison at a stated tolerance                                                      |
| physical     | none (complex geometry, or a build baseline)                                              | imposed boundary values, field ranges, symmetry, conservation, constitutive identities, mesh convergence |
| plausibility | only a reasonable-looking field                                                           | not sufficient for a verification claim                                                                  |

- Prefer the analytic reference whenever it is available; a physical-tier case
  is the fallback, not the default.
- A new case with only a plausible-looking field still needs an explicit
  acceptance list: imposed values, ranges, conservation and convergence.
- The bundled examples are split by this strength: `examples/analytic/` carries a
  closed-form check, `examples/physical/` carries runnability and physical
  reasonableness only.

## Independent checks

```python
headers, rows = load_csv(csv_path)
arr = np.array(rows, dtype=float)
r = np.hypot(arr[:, 0], arr[:, 1])
mid = np.abs(arr[:, 2]) < 0.02  # mid-plane samples only
dev = np.abs(arr[mid, 4] - analytic_T(r[mid]))
checks.append(check("T_core_profile", dev.max() < 3.0, round(dev.max(), 3), "< 3 K", "K"))
```

- Compare against an analytical solution when geometry and boundary conditions
  allow it.
- Check imposed boundary values and physically valid ranges.
- Check symmetry, conservation and constitutive identities.
- For discretization-sensitive results, compare two meshes instead of one.
- The exported CSV is the check's input, so export the coordinates and fields
  the comparison needs.
- A CSV verdict requires a non-empty table, no NaN or Inf, and every check true.
- Check the units of the exported column and of the threshold. A denominator is
  part of the threshold: state whether a tolerance is relative to the peak rise,
  the local rise or a fixed value.

## Clean-zone sampling and singularities

Compare an analytic profile only where its premises hold, and exclude the
boundary layers by name in the script.

- Saint-Venant end effects, hole-edge singularities and load-edge corners are
  excluded before the comparison, not tolerated afterwards.
- The excluded band is chosen from where the premise holds; widening it until
  the check passes is a threshold relaxation in disguise.
- On `SmPerforatedPlateStationary` the clean zone is `x` from 0.08 to 0.45, and the
  hole-rim samples are restricted to the mid-quarter of the plate thickness
  (`|z - t/2| < t/4`). The hole wall meets the free top and bottom surfaces at a
  corner; the nodal stress there is not the through-thickness stress
  concentration. Excluding that layer is a premise, not a tolerance change.
- Report the number of clean-zone samples; a zone with ten points proves little.
- A pointwise peak at a boundary is mesh-dependent. Prefer an interior clean
  zone or a native `Maximum` on the intended entity, and report which one was
  used.

## Conservation, reaction balance and units

- Close an energy balance with native integrals: a wall convective loss is
  `intop_wall(h_conv*(T-T_amb))`; compare it with the Joule input
  `intop_domain(ec.Qrh)` or with the imposed flux. The two expressions must use
  the same dataset and the same entity dimension.
- Check a force balance locally or globally. A `Fixed` constraint can be
  enforced by elimination, so a reaction variable can read zero there; use the
  stress integral over the constrained face (`physics/solid-mechanics.md`).
- Use the unit of the exported column in the comparison. `solid.sx` is in Pa,
  `T` is in K in the saved database, and a parameter `1[m]` is not a bare 1.
- A linear elastic stress above yield is an upper bound, not a design stress.
  Check the constitutive range before presenting a peak; a one-way field can
  remain valid while the stress is only elastic.
- Do not compare a quadrature `Maximum` with a vertex `Data` export and call the
  difference a modeling error. They sample different locations; use one route
  consistently.

## Mesh and time-step convergence

- Compare at least two meshes for a discretization-sensitive claim; report both
  results and the trend.
- A stress peak at a hole or a re-entrant corner is singular or nearly singular.
  A pointwise peak converges slowly; a clean-zone value or a resultant force is
  the better acceptance quantity.
- For a transient problem, check the time-step list and the stored time values.
  A too-coarse output list can allow a large time-stepping error even when the
  solver's internal error control is active.
- Raising the element order and shrinking the mesh are both budget decisions.
  The degree-of-freedom count is what the solver pays for; a coarse quadratic
  mesh can be more accurate than a fine linear one for a smooth field.
- Do not change the mesh only until the check passes; report the two mesh
  results and the trend.

## Eigenvalues and mode identification

- Sort eigenvalues by frequency before comparing with an analytic sequence;
  solver ordering is not guaranteed.
- Identify a mode by its shape (dominant displacement component on a tip or
  surface), not by its index. A degenerate bending pair has the same analytic
  frequency and two orthogonal shapes; assert both frequencies against the same
  analytic value and check that the two shapes differ.
- Report the count requested (`neigs`) and the count returned. A mode near a
  boundary or a poorly resolved mesh can be spurious.

## Coupling direction and feedback

- Check whether the claim is one-way or two-way, and whether the material
  property actually closes the loop. `ElectromagneticHeating` transfers loss one
  way and `ThermalExpansion` transfers temperature one way
  (`multiphysics.md`); a converged one-way solve does not prove two-way
  behavior.
- A multiphysics node with no domain selection may cover no domain and silently
  produce zero coupling. Check the interface endpoints and the node's selection
  before blaming the solver.

## Dataset and sweep indexing

- Bind every plot group, numerical evaluation and export to an explicit dataset
  tag (`dset1` for the first solved study). A 2D plot group needs a 2D dataset;
  do not bind it to a 3D dataset.
- A parametric or frequency sweep stores one solution per parameter value in the
  same dataset. Read the parameter values (`freq`, `t` or the sweep parameter)
  from the evaluation, not from the row order of the CSV.
- Check that the dataset you evaluate is the one the study produced after the
  current parameter change, not a cached solution from before the change.
- Export and evaluation layouts (vertex blocks, `EvalGlobal` rows, `Plot` blocks)
  are in `results.md`; parse by header, not by a fixed line count.

## Diagnosis order after a wrong or failed result

1. Re-read the acceptance criterion and the analytic premise; is the tolerance
   or the reference valid for this geometry?
2. Check the compile/API layer: the class, feature type, property key and enum
   were actually accepted.
3. Check geometry and selections: entity counts, dimension and the selection the
   feature actually resolves to.
4. Check materials and physics: property keys, units, boundary conditions and
   reference values.
5. Check mesh and study: element count, element order, time or frequency list,
   and the study type.
6. Check the solver log: convergence, matrix, memory and the error banner.
7. Check the dataset and export: correct dataset, expression, units and this
   run's files.
8. Only then change a threshold, and only with a mathematical or convergence
   argument recorded in the case.

Do not hide a failure by changing the design premise, using a different
boundary condition, or discarding an unconverged parameter point.

## Do not silently change the physics

Without a user request and a report of the change, do not change boundary
conditions or constraints, material properties, study type or accuracy; do not
drop a non-converged parameter point or ignore a failed time step; do not
generalize a physical model into a different one. A simplification is allowed as
a diagnostic tool, but it must be labelled and kept separate from the delivered
model.

## Report the result

Report the COMSOL version, execution path, solved quantity, independent
reference, measured error and verification level. State explicitly when a case
was skipped, a heavy run was not executed or a capability was blocked. Do not
report BLOCKED, SKIPPED or a partial run as PASS.

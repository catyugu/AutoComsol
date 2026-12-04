"""Single source of truth for the cases the lab can run.

A case key is its Java class name. The key names the source file in
``autocomsol/references/examples/<tier>/``, the compiled class, the run
directory ``lab/runs/<key>/``, and the health report.

Adding a case means three things and nothing else: a Java reference under
``autocomsol/references/examples/``, a verification script in
``lab/verification/``, and one entry here.

tier:
    analytic   closed-form reference solution (strongest independent check)
    physical   runnability / physical-reasonableness checks only

heavy:
    true for integration cases whose solve dominates the sweep (minutes and
    several GB). The default sweep skips them; ``sweep --all`` runs them.
"""

from dataclasses import dataclass


@dataclass(frozen=True)
class Case:
    script: str
    tier: str
    # Extra files the Java main writes after args[0] (mph) and args[1] (field.csv).
    extra_outputs: tuple[str, ...] = ()
    heavy: bool = False


CASES = {
    # analytic: closed-form check
    "EcSquareStationary": Case("ec_square_stationary.py", "analytic"),
    "EcTCylinderStationary": Case("ec_t_cylinder_stationary.py", "analytic"),
    "EcTSmCubeTransient": Case(
        "ec_tsm_cube_transient.py", "analytic", ("averages.csv",), heavy=True
    ),
    "EmwSlabSweepFrequency": Case("emw_slab_sweep_frequency.py", "analytic"),
    "SmCantileverEigenfrequency": Case(
        "sm_cantilever_eigenfrequency.py", "analytic", ("modes.csv",)
    ),
    "SmPlateHoleStationary": Case("sm_plate_hole_stationary.py", "analytic"),
    "TmSlabNonlinear": Case("tm_slab_nonlinear.py", "analytic"),
    "TRingTransient": Case("t_ring_transient.py", "analytic"),
    # physical: flow runs, physical reasonableness only
    "EcTSmBusbarStationary": Case(
        "ec_tsm_busbar_stationary.py", "physical", ("reactions.csv",)
    ),
}

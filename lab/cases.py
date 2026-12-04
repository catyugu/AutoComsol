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
"""

from dataclasses import dataclass


@dataclass(frozen=True)
class Case:
    script: str
    tier: str
    # Extra files the Java main writes after args[0] (mph) and args[1] (field.csv).
    extra_outputs: tuple[str, ...] = ()


CASES = {
    # analytic: closed-form check
    "EcSquareStationary": Case("ec_square_stationary.py", "analytic"),
    "EcHollowCylinderStationary": Case(
        "ec_hollow_cylinder_stationary.py", "analytic", ("mesh.mphtxt",)
    ),
    "EcTCylinderStationary": Case("ec_t_cylinder_stationary.py", "analytic"),
    "EcTSmCubeTransient": Case("ec_tsm_cube_transient.py", "analytic"),
    "EmwSlabSweepFrequency": Case("emw_slab_sweep_frequency.py", "analytic"),
    "SmCantileverBendingStationary": Case(
        "sm_cantilever_bending_stationary.py", "analytic"
    ),
    "SmCantileverEigenfrequency": Case(
        "sm_cantilever_eigenfrequency.py", "analytic", ("modes.csv",)
    ),
    "SmPlateHoleStationary": Case("sm_plate_hole_stationary.py", "analytic"),
    "TCylinderStationary": Case("t_cylinder_stationary.py", "analytic"),
    "TFinArrayStationary": Case(
        "t_fin_array_stationary.py", "analytic", ("TFinArray.png",)
    ),
    "TRevolveStationary": Case("t_revolve_stationary.py", "analytic"),
    "TRingTransient": Case("t_ring_transient.py", "analytic"),
    "TmSlabNonlinear": Case("tm_slab_nonlinear.py", "analytic"),
    # physical: flow runs, physical reasonableness only
    "EcTSmBusbarStationary": Case("ec_tsm_busbar_stationary.py", "physical"),
}

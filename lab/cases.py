"""Single source of truth for the cases the lab can run.

A case key is its Java class name. The key names the source file in
``autocomsol/references/examples/<tier>/``, the compiled class, the run
directory ``lab/runs/<key>/``, and the health report. The verification script
name is derived from the key by converting PascalCase to snake_case, so the
Java class name is the only case identifier.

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

import re
from dataclasses import dataclass


def verification_script(key):
    """Derive the verification script file name from the Java class name."""
    return re.sub(r"(?<=[a-z0-9])(?=[A-Z])", "_", key).lower() + ".py"


@dataclass(frozen=True)
class Case:
    tier: str
    # Extra files the Java main writes after args[0] (mph) and args[1] (field.csv).
    extra_outputs: tuple[str, ...] = ()
    heavy: bool = False


CASES = {
    # analytic: closed-form check
    "EcSquareStationary": Case("analytic"),
    "EcHtCoaxialCylinderStationary": Case("analytic"),
    "EcHtSmCubeTransient": Case("analytic", ("averages.csv",), heavy=True),
    "EmwDielectricSlabFrequencyDomain": Case("analytic"),
    "SmCantileverEigenfrequency": Case("analytic", ("modes.csv",)),
    "SmPerforatedPlateStationary": Case("analytic"),
    "HtSlabNonlinearStationary": Case("analytic"),
    "HtAnnulusTransient": Case("analytic"),
    # physical: flow runs, physical reasonableness only
    "EcHtSmBusbarStationary": Case("physical", ("reactions.csv",)),
}

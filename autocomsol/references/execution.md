# Execution: compile, batch, and judge a run

Compile against the toolchain that belongs to the installation, run it unattended, and treat the exit code as one gate among several.

## Compile with the bundled javac

The class must be bytecode the COMSOL JRE accepts, so compile with the javac shipped inside the installation against the public API jar.

```bash
COMSOL_ROOT="D:/Program Files/COMSOL/COMSOL62/Multiphysics"
JAVAC="$COMSOL_ROOT/java/win64/jre/bin/javac.exe"
API_JAR=$(ls "$COMSOL_ROOT"/plugins/com.comsol.api_*.jar)

"$JAVAC" -encoding UTF-8 -cp "$API_JAR" -d lab/build/classes \
  autocomsol/references/examples/analytic/EcSquareStationary.java
```

- A system JDK 23 emits class-file version 67; the bundled JRE 11 rejects it with "only recognizes up to 55.0", so there is no fallback to a newer JDK.
- `-d` must put `<Class>.class` directly in the build directory: the examples sit in the default package, and `comsolbatch -inputfile` is handed that exact file.
- Pass `-encoding UTF-8`; the sources carry non-ASCII comment text.
- The public API jar is `<root>/plugins/com.comsol.api_*.jar`; it is the only classpath entry the examples need.
- The COMSOL root is derived from the `comsolcompile` location (two directories above `bin/win64`), so it follows whatever `COMSOL_COMPILE` points at.

Evidence: `lab/run.py` `compile_toolchain`; the version-55 rejection in `lab/README.md`; COMSOL 6.2.

## Compile with comsolcompile

`comsolcompile` runs the same COMSOL Java toolchain, which makes it the safe one-off compile when no explicit output directory or extra classpath is needed.

```bash
comsolcompile -classpathadd <extra-classpath> -encoding UTF-8 \
  autocomsol/references/examples/analytic/EcSquareStationary.java
```

- Writes the `.class` next to the source unless `-outputdir <path>` redirects it.
- `-classpathadd` only adds external entries; the COMSOL OSGi class path (public API in `com.comsol.api`) resolves automatically.
- Quote every path that may contain spaces.
- The lab runner does not use it: it wants `<Class>.class` in one flat build directory plus an explicit API jar, so it calls the bundled javac directly. Both routes produce the same class-file version.

Evidence: `lab/run.py`; COMSOL 6.2.

## Run a compiled class with comsolbatch

`comsolbatch` loads one class or model, runs in the foreground, and writes diagnostics to stdout and to the batch log.

```bash
comsolbatch \
  -inputfile lab/build/classes/EcSquareStationary.class \
  -outputfile lab/runs/EcSquareStationary/out.mph \
  -batchlog lab/runs/EcSquareStationary/batch.log \
  -np 8 -stoptime 600 \
  "lab/runs/EcSquareStationary/EcSquareStationary.mph" \
  "lab/runs/EcSquareStationary/field.csv"
```

- Arguments after the options go to the model: `args[0]` is the MPH path, `args[1]` the CSV path, later arguments are case-specific.
- `-outputfile X.mph` also writes `X_Model.mph`, with the model tag appended; both files appear in the run directory.
- A batch class must be `public` with `public static void main(String[] args)`.
- The runner passes no `-study`: each reference runs its own study inside `main`.

Evidence: `lab/run.py` `run_batch`, `lab/runs/*/out_Model.mph`; COMSOL 6.2.

## Batch options that matter

| Option                                  | Effect               | Constraint                                                             |
| --------------------------------------- | -------------------- | ---------------------------------------------------------------------- |
| `-inputfile <path>`                     | batch input          | `.class` (compiled model) or `.mph` (saved model)                      |
| `-outputfile <X>.mph`                   | saved result         | additionally writes `<X>_Model.mph`                                    |
| `-batchlog <path>`                      | batch log            | the file the pass gate scans; a missing log is itself a failure signal |
| `-stoptime <seconds>`                   | wall-clock cap       | the runner passes its 600 s timeout                                    |
| `-np <cores>`                           | solver cores         | numeric only, see the next section                                     |
| `-study <name>`                         | study to run         | for an input model that already carries studies                        |
| `-job <name>`                           | named job            | selects a batch job by name                                            |
| `-methodcall <tag>`                     | method entry point   | calls a model method by tag                                            |
| `-paramfile <path>`                     | parametric sweep     | values read from a file                                                |
| `-plist <values>`                       | parametric sweep     | value list                                                             |
| `-pname <name>`                         | parametric sweep     | parameter name to sweep                                                |
| `-pindex <index>`                       | parametric sweep     | selects one sweep entry                                                |
| `-tmpdir <path>`, `-recoverydir <path>` | scratch and recovery | for long runs that may be resumed                                      |
| `-continue`, `-recover`                 | resume               | reuse a previous run's state                                           |
| `-nosave`, `-norun`                     | test only            | skip the save, skip the solve                                          |

- The four sweep options are listed by name only; the lab runner never passes them, so confirm the index order on the installed version before relying on `-pindex`.
- `-nosave` and `-norun` exist to shorten a test cycle; a run judged by the success criteria below must not use them.
- `comsolbatch.ini` fixes `-Xmx2g`: a heavy three-physics case can run out of memory in LU factorization.

Evidence: `lab/README.md`; COMSOL 6.2.

## The -np numeric-only rule

`-np` must be an explicit core count because any other token is injected into the JVM options and kills the launch before COMSOL writes anything.

```python
np = os.environ.get("COMSOL_NP") or str(min(8, os.cpu_count() or 1))
if not np.isdigit():
    sys.exit(f"ERROR: COMSOL_NP must be a core count, got {np!r}")
```

- Default is `min(8, os.cpu_count())`; `COMSOL_NP` overrides it.
- A non-numeric value such as `auto` becomes an illegal JVM option (`-XX:ParallelGCThreads=auto`); the process dies before the batch log exists, which then looks like a missing export rather than a launch failure.
- Validate the value before starting the batch, not after interpreting the missing artefacts.
- Small cases are slightly slower with many cores; the largest case (`EcTSmCubeTransient`) takes about 150-170 s on 8 cores.
- Cases run one at a time because one process peaks near 4 GB; only the solver threads inside a case are parallel.

Evidence: `lab/run.py` `COMSOL_NP`, `lab/README.md`; COMSOL 6.2.

## Decode subprocess output with the host locale

The native launchers print in the console codepage, so decode their pipes with the host locale and replace undecodable bytes.

```python
proc = subprocess.run(
    cmd,
    capture_output=True,
    text=True,
    encoding=locale.getencoding(),
    errors="replace",
)
```

- A Chinese Windows install prints GBK diagnostics; a hard-coded UTF-8 decode mangles them.
- Under a UTF-8 Python mode (`PYTHONUTF8=1`) a strict UTF-8 decode raises in the reader thread and the compile or batch diagnostics are lost silently.
- `errors="replace"` keeps the log readable; write the decoded text back out as UTF-8.
- Apply the same rule to the compile step and to the verification subprocess, not only to `comsolbatch`.

Evidence: `lab/run.py` (`compile_sources`, `run_batch`, `verify_case`); COMSOL 6.2 on Chinese Windows.

## Lab runner commands

`lab/run.py` wraps compile, batch, and verification for the registered cases, and is the only regression entry point.

```bash
(cd lab && uv sync)                            # create lab/.venv (numpy)
uv run python lab/run.py sweep                 # compile once, run and verify every case
uv run python lab/run.py sweep --keys EcSquareStationary,TRingTransient
uv run python lab/run.py all <Class> <run-dir> [args...]
uv run python lab/run.py probes                # contract probes in one COMSOL process
```

- The verification subprocess is launched with `lab/.venv/Scripts/python.exe`, so `uv sync` inside `lab/` is required once even when the runner is started from the repository root.
- `sweep` compiles every Java source under `autocomsol/references/examples/` once, then runs each case into a fresh `lab/runs/<Class>/` and aggregates the health reports into `lab/runs/aggregate-summary.json` and `.md`.
- The case list is the single `CASES` table in `lab/cases.py`; do not keep a second copy.
- The run directory is cleared before each case, so stale artefacts can never produce a pass.
- Exit code 0 only if every case passes; a single failing case does not abort the sweep.
- `probes` compiles `lab/probes/` and runs `ProbeSuite` in one process; it passes only on exit code 0 plus `PROBES PASS` on stdout.

Evidence: `lab/run.py`, `lab/README.md`, `lab/cases.py`; COMSOL 6.2.

## Java main argument contract

The model's `main` receives fixed positional arguments, so a case can be run from a shell or from the runner without any other configuration.

```java
public static void main(String[] args) throws Exception {
    Model model = ModelUtil.create("Model");
    // build, mesh, and solve here

    String mph = args.length > 0 ? args[0] : "Model.mph";
    String csv = args.length > 1 ? args[1] : "field.csv";
    exportField(model, csv);          // result().export() on the solved dataset
    model.save(mph);                  // save() without a path fails
}
```

- `args[0]` is the MPH path to save, `args[1]` the field CSV path; later arguments are case-specific extra outputs.
- The runner appends `case.extra_outputs` as `args[2:]`, so an extra file is declared in `lab/cases.py`, not discovered from the working directory.
- It always passes absolute paths inside a fresh run directory.
- `model.save()` with no path raises "No filename given."; always save with a path.
- The class must be public, in the default package, with a `String[]` main.

Evidence: `lab/run.py` module docstring and `run_case`, `lab/cases.py` `extra_outputs`; COMSOL 6.2.

## Batch success criteria

A batch run counts as successful only when every gate below passes on this run's artefacts.

| Gate        | Concrete check                                                                |
| ----------- | ----------------------------------------------------------------------------- |
| compilation | expected `<Class>.class` exists and javac returned 0                          |
| batch       | `comsolbatch` returned 0                                                      |
| artefacts   | expected MPH (plus `_Model.mph`) and the exported CSV and extra outputs exist |
| log         | batch log exists and contains no error marker                                 |
| numerics    | the case verification script exits 0 with `overall_status` PASS               |

- The log markers the runner treats as failure are `error running`, `exception`, `failed`, `failed to`, `diverged`, `out of memory`, and `license`.
- "error estimates" is ordinary solver output and must not be counted as a failure marker.
- A non-zero exit code alone is not validation, and a zero exit code alone is not validation either.
- A solver can exit cleanly while returning a trivial field caused by a wrong selection or terminal definition; detect that with the numerical checks, not with the exit code.

Evidence: `lab/run.py` `run_batch` and `run_case`; COMSOL 6.2.

# Execution: compile, batch, and judge a run

Compile against the toolchain that belongs to the installation, run it
unattended, and treat the exit code as one gate among several.

## Compile with the COMSOL toolchain

The class must be bytecode the COMSOL JRE accepts, so compile with the javac
shipped inside the installation against the public API jar. In v2027 the
bundled runtime and compiler are Java 21; a system JDK 23 emits class-file
version 67, which the COMSOL JRE rejects.

```powershell
$root = (Get-Command comsolcompile).Source | Split-Path | Split-Path | Split-Path
$javac = Join-Path $root 'java/win64/jre/bin/javac.exe'
$api = (Get-ChildItem (Join-Path $root 'plugins') -Filter 'com.comsol.api_*.jar').FullName
& $javac -encoding UTF-8 -cp $api -d build/classes EcSquareStationary.java
```

| Route           | Command                              | Use when                                                                           |
| --------------- | ------------------------------------ | ---------------------------------------------------------------------------------- |
| bundled javac   | `javac -cp <api.jar> -d <outdir>...` | you need an explicit output directory, a classpath, or UTF-8 control               |
| `comsolcompile` | `comsolcompile...`                   | a one-off compile next to the source, with no output-directory or encoding options |

- `comsolcompile` accepts the source files and `-classpathadd`, but it ignores
  `-d` and `-encoding` as unknown application arguments and writes each
  `<Class>.class` next to its source. It also prints a warning that the
  `lib.external.solrj.embedded` plug-in is missing in this installation. It is
  therefore not a drop-in replacement for a build directory with UTF-8 sources.
- The bundled javac is required. A class compiled by the system JDK 23 fails at
  load time with `UnsupportedClassVersionError... class file version 67.0,
this version... only recognizes... up to 65.0`; the batch still exits 0 and
  only the log banner exposes it.
- `-d` must put `<Class>.class` directly in the build directory: the examples
  sit in the default package, and `comsolbatch -inputfile` is handed that exact
  file.
- Pass `-encoding UTF-8`; the sources carry non-ASCII comment text.
- The public API jar is `<root>/plugins/com.comsol.api_*.jar`; it is the only
  classpath entry the examples need. `comsolcompile` resolves the OSGi class
  path itself and `-classpathadd` only adds external entries.
- The COMSOL root is derived from the `comsolcompile` location (two directories
  above `bin/win64`), so it follows whatever `COMSOL_COMPILE` points at.
- Quote every path that may contain spaces.

Measured on v2027: the bundled javac compiles all nine examples in one call;
`comsolcompile` takes about 2.4 s for one source and 2.5 s for two and produces
the class files beside the sources. The lab therefore keeps the direct javac
route and derives both paths from the COMSOL root.

Evidence: v2027 Java 21 bundled runtime and compiler; system JDK 23 class-file
67 rejection (`UnsupportedClassVersionError`, `only recognizes... 65.0`);
`comsolcompile` ignored `-encoding` and `-d`, wrote `<Class>.class` beside the
source, and warned about `lib.external.solrj.embedded`; all nine examples
compiled with the bundled javac; COMSOL 2027.0.0.305.

## Run a compiled class with comsolbatch

`comsolbatch` loads one class or model, runs in the foreground, and writes
diagnostics to stdout and to the batch log.

```powershell
comsolbatch `
 -inputfile build/classes/EcSquareStationary.class `
 -outputfile runs/EcSquareStationary/out.mph `
 -batchlog runs/EcSquareStationary/batch.log `
 -np 8 -stoptime 600 `
 "runs/EcSquareStationary/EcSquareStationary.mph" `
 "runs/EcSquareStationary/field.csv"
```

- Arguments after the options go to the model: `args[0]` is the MPH path,
  `args[1]` the CSV path, later arguments are case-specific.
- `-outputfile X.mph` also writes `X_Model.mph`; both files appear in the run
  directory.
- A batch class must be `public` with `public static void main(String[] args)`.
- The reference cases run their own study inside `main`; `-study` is for an
  input model that already carries one.

Evidence: `comsolbatch -h` on v2027 (same option set, with `-np auto` advertised
in the help); reference cases and the fault-injection probes below; COMSOL
2027.0.0.305.

## Batch options that matter

| Option                | Effect         | Constraint                                                             |
| --------------------- | -------------- | ---------------------------------------------------------------------- |
| `-inputfile <path>`   | batch input    | `.class` (compiled model) or `.mph` (saved model)                      |
| `-outputfile <X>.mph` | saved result   | additionally writes `<X>_Model.mph`                                    |
| `-batchlog <path>`    | batch log      | the file the pass gate scans; a missing log is itself a failure signal |
| `-stoptime <seconds>` | wall-clock cap | pass a value above the expected solve time                             |
| `-np <cores>`         | solver cores   | numeric only in practice, see below                                    |
| `-study <name>`       | study to run   | for an input model that already carries studies                        |
| `-nosave`, `-norun`   | test only      | skip the save, skip the solve                                          |

- Parametric sweep, named-job, method-call, and recovery options exist; the
  reference cases do not use them, so they are outside this file's evidence.
- `-nosave` and `-norun` exist to shorten a test cycle; a run judged by the
  success criteria below must not use them.
- `comsolbatch.ini` pins `-Xmx2g`: a heavy three-physics case can run out of
  memory in LU factorization.

## The -np numeric-only rule

`-np` must be an explicit core count even though the v2027 help lists
`{auto}` as a value.

```text
comsolbatch -np auto -inputfile Probe.class...
Improperly specified VM option 'ParallelGCThreads=auto'
```

- On v2027, `-np auto` reaches the JVM launcher and fails there; the launcher
  hangs without writing a batch log. A missing log is then easy to misreport
  as "export missing".
- Default to `min(8, os.cpu_count())`; let an environment variable override it.
- Validate the value as a positive integer before starting the batch, not after
  interpreting missing artefacts.
- Small cases are slightly slower with many cores; the largest reference case
  (`EcTSmCubeTransient`) is the reason the lab marks it `heavy`; it sets
  `StructuralTransientBehavior=Quasistatic` (see physics.md) and passes a single
  0..500 s interval in about 113 s. Cases run one at a time because one process
  peaks near 4 GB; only the solver threads inside a case are parallel.

Evidence: a v2027 launch with `-np auto` printed
`Improperly specified VM option 'ParallelGCThreads=auto'`, produced no batch
log, and hung until killed; normal cases ran with explicit `-np`; COMSOL
2027.0.0.305.

## Decode subprocess output with the host locale

The native launchers print in the console codepage, so decode their pipes with
the host locale and replace undecodable bytes.

```python
proc = subprocess.run(cmd,
 capture_output=True,
 text=True,
 encoding=locale.getencoding(),
 errors="replace",)
```

- A Chinese Windows install prints GBK diagnostics; a hard-coded UTF-8 decode
  mangles them.
- Under a UTF-8 Python mode (`PYTHONUTF8=1`) a strict UTF-8 decode raises in
  the reader thread and the compile or batch diagnostics are lost silently.
- `errors="replace"` keeps the log readable; write the decoded text back out as
  UTF-8.
- Apply the same rule to the compile step and to the verification subprocess,
  not only to `comsolbatch`.

Evidence: `comsolbatch` diagnostics on Chinese Windows, v2027; the failure
injection probes decoded the same way.

## Java main argument contract

The model's `main` receives fixed positional arguments, so a case can be run
from a shell or from a runner without any other configuration.

```java
public static void main(String[] args) throws Exception {
 Model model = ModelUtil.create("Model");
 // build, mesh, and solve here

 String mph = args.length > 0 ? args[0]: "Model.mph";
 String csv = args.length > 1 ? args[1]: "field.csv";
 exportField(model, csv); // result().export() on the solved dataset
 model.save(mph); // save() without a path fails
}
```

- `args[0]` is the MPH path to save, `args[1]` the field CSV path; later
  arguments are case-specific extra outputs.
- Declare an extra output where the caller can see it, so a missing file is a
  failure and not a silent partial pass.
- Pass absolute paths inside a fresh run directory; a relative path writes
  wherever the process happens to start.
- `model.save()` with no path raises "No filename given."; always save with a
  path.
- The class must be public, in the default package, with a `String[]` main.

Evidence: every reference case; COMSOL 2027.0.0.305.

## Batch success criteria

A batch run counts as successful only when every gate below passes on this
run's artefacts.

| Gate        | Concrete check                                                            |
| ----------- | ------------------------------------------------------------------------- |
| compilation | expected `<Class>.class` exists and javac returned 0                      |
| batch       | `comsolbatch` returned 0                                                  |
| log         | batch log exists and contains no error banner or failure marker           |
| artefacts   | the expected MPH, the exported CSV, and every declared extra output exist |
| numerics    | the case verification script exits 0 with `overall_status` PASS           |

- The error banner is `/*****Error********/`; match the banner, not the word
  "error", because "error estimates" is ordinary solver output.
- A thrown exception does not change the exit code. COMSOL prints the banner,
  saves a partial model, and still returns 0; a class that throws right after
  `ModelUtil.create` can leave no declared CSV while the batch exits 0.
- A missing batch log is itself a failure: the launcher died before writing it.
- A solver can exit cleanly while returning a trivial field caused by a wrong
  selection or terminal definition; detect that with the numerical checks, not
  with the exit code.
- The gates are the same for a full case and for a probe suite; only the
  artefact list and the numerical check differ. The lab runner (`lab/run.py`)
  applies exactly this list in one place for `sweep` and `probes`.

Evidence (v2027): fault-injection probes with a temporary class
confirmed every gate:

| Probe                                                   | Result                                                                                     |
| ------------------------------------------------------- | ------------------------------------------------------------------------------------------ |
| class that throws after `ModelUtil.create`              | exits 0, banner, declared outputs missing                                                  |
| class with an unknown physics interface                 | exits 0, banner names the unknown interface                                                |
| class that deliberately writes no output                | exits 0, clean log, declared outputs missing; the artefact gate catches it                 |
| class compiled with system JDK 23                       | exits 0, banner with `UnsupportedClassVersionError`                                        |
| `-np auto`                                              | no batch log, JVM option failure, hangs                                                    |
| the same run directory re-used after a previous success | the lab clears the run directory before each case; verification only sees this run's files |

- The lab keeps the run directory clean and refuses to reuse previous
  artefacts; do not judge a current run from an old `out.mph` or `field.csv`.
- A verification script that exits non-zero or reports `overall_status: FAIL`
  is a failed gate even when the batch log is clean.

## Diagnostic order after a failed batch

1. Read the batch log banner and the last solver lines; distinguish a Java or
   API exception (banner) from a solver failure (convergence, matrix, memory).
2. Check that the class was compiled by the bundled javac and that the input
   file is the class or model intended for this run.
3. Check declared outputs in this run directory; a clean log with missing files
   is still a failure.
4. Run the verification script; an API or selection mistake is often visible
   only as a wrong scalar.
5. Only then change the model or the settings. Do not relax a threshold before
   checking the premise, the selection, the units, and the dataset.

See `verification.md` for the numerical levels and `mcp.md` for the interactive
shell's separate failure reporting.

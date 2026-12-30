# Java batch execution

Compile against COMSOL's own toolchain, run through `comsolbatch`, and judge the
run from the log and the declared outputs, not from the exit code alone.

## Compile with the COMSOL toolchain

The class must run on COMSOL's bundled JRE, so compile with the javac shipped
inside the installation against the public API jar.

```powershell
$root = (Get-Command comsolcompile).Source | Split-Path | Split-Path | Split-Path
$javac = Join-Path $root 'java/win64/jre/bin/javac.exe'
$api = (Get-ChildItem (Join-Path $root 'plugins') -Filter 'com.comsol.api_*.jar').FullName
& $javac -encoding UTF-8 -cp $api -d build/classes EcSquareStationary.java
```

- `$root` is the COMSOL Multiphysics directory that contains `bin/win64`.
- The public API jar is `<root>/plugins/com.comsol.api_*.jar`; it is the only
  classpath entry a model class needs.
- v2027 bundles Java 21. A class compiled by a newer system JDK can fail at load
  time with `UnsupportedClassVersionError`; the batch still exits 0 and only the
  log banner exposes it.
- `-d` must put `<Class>.class` directly in the build directory. The examples
  are in the default package, and `comsolbatch -inputfile` receives that exact
  file.
- Pass `-encoding UTF-8`: model sources carry non-ASCII comments.
- `comsolcompile` accepts source files and `-classpathadd`, but ignores `-d` and
  `-encoding` as unknown application arguments and writes the class next to the
  source. It also warns about a missing `lib.external.solrj.embedded` plug-in.
  Use the bundled javac for an explicit build directory.

## Run a compiled class with comsolbatch

```powershell
comsolbatch `
  -inputfile build/classes/EcSquareStationary.class `
  -outputfile runs/EcSquareStationary/out.mph `
  -batchlog runs/EcSquareStationary/batch.log `
  -np 8 -stoptime 600 `
  "runs/EcSquareStationary/EcSquareStationary.mph" `
  "runs/EcSquareStationary/field.csv"
```

| Option                | Effect         | Constraint                                                                    |
| --------------------- | -------------- | ----------------------------------------------------------------------------- |
| `-inputfile <path>`   | batch input    | `.class` (compiled model) or `.mph` (saved model)                             |
| `-outputfile <X>.mph` | saved result   | also writes `<X>_Model.mph`                                                   |
| `-batchlog <path>`    | batch log      | the file the pass gate scans; a missing log is itself a failure               |
| `-stoptime <seconds>` | wall-clock cap | above the expected solve time                                                 |
| `-np <cores>`         | solver cores   | an explicit positive integer; see below                                       |
| `-study <name>`       | study to run   | for an input model that already carries studies                               |
| `-nosave`, `-norun`   | test only      | skip the save or the solve; never use them for a run that is judged as passed |

- Arguments after the options go to the model: `args[0]` is the MPH path,
  `args[1]` the CSV path, later arguments are case-specific.
- The reference cases run their own study inside `main`; `-study` is for an
  input model that already carries one.
- `-np` must be an explicit positive integer. On v2027 `-np auto` becomes the
  invalid JVM option `-XX:ParallelGCThreads=auto`; the launcher hangs before
  writing a batch log, which easily looks like a missing export.
- `comsolbatch.ini` pins the Java heap to `-Xmx2g`. A large coupled case can run
  out of memory in LU factorization; reduce the mesh or the model size rather
  than raising the launcher limit in the deliverable.

## Java main argument contract

```java
public static void main(String[] args) throws Exception {
    Model model = ModelUtil.create("Model");
    // build, mesh, and solve here

    String mph = args.length > 0 ? args[0] : "Model.mph";
    String csv = args.length > 1 ? args[1] : "field.csv";
    exportField(model, csv);
    model.save(mph);
}
```

- The class must be `public`, in the default package, with
  `public static void main(String[] args)`.
- `args[0]` is the MPH path to save and `args[1]` the field CSV path; later
  arguments are case-specific outputs.
- Declare every extra output where the caller can see it, so a missing file is a
  failure and not a silent partial pass.
- Pass absolute paths inside a fresh run directory; a relative path writes
  wherever the process starts.
- `model.save()` without a path raises `No filename given.`; always pass a path.
- `-outputfile` saves the batch result, but the class should still save the
  model it built.

## Batch success criteria

A batch run succeeds only when every gate passes on this run's artefacts.

| Gate        | Concrete check                                                           |
| ----------- | ------------------------------------------------------------------------ |
| compilation | expected `<Class>.class` exists and javac returned 0                     |
| batch       | `comsolbatch` returned 0                                                 |
| log         | batch log exists and contains no error banner or failure marker          |
| artefacts   | the expected MPH, the exported CSV and every declared extra output exist |
| numerics    | the independent verification passes at the claim's evidence level        |

- The error banner is `/*****Error********/`. Match the banner, not the word
  "error": "error estimates" is ordinary solver output.
- A thrown Java exception does not change the exit code. COMSOL prints the
  banner, may save a partial model, and still returns 0. A class that throws
  after `ModelUtil.create` can leave no declared CSV while the batch exits 0.
- A missing batch log is itself a failure: the launcher died before writing it.
- A solver can exit cleanly with a trivial field caused by a wrong selection or
  terminal definition. Detect that with the numerical checks, not the exit code.
- A verification that exits non-zero or reports FAIL is a failed gate even when
  the log is clean.
- The companion `*.mph.status` file is not the verdict: it can read `Error` for a
  run whose batch log is clean and whose declared outputs exist. Use the batch
  log banner and the declared artefacts.
- Never judge a current run from an old `out.mph` or `field.csv`; clear the run
  directory before each run.

## Decode launcher output with the host locale

The native launchers print in the console codepage, so decode their pipes with
the host locale and replace undecodable bytes.

```python
proc = subprocess.run(
    cmd,
    capture_output=True,
    text=True,
    encoding=locale.getencoding(),
    errors="replace",
)
```

- A Chinese Windows install prints GBK diagnostics; a hard-coded UTF-8 decode
  mangles them.
- Under a UTF-8 Python mode, a strict decode can raise in the reader thread and
  the diagnostics are lost silently.
- Apply the same rule to compile and verification subprocesses, not only to
  `comsolbatch`.

## Diagnostic order after a failed batch

1. Read the batch log banner and the last solver lines. Separate a Java/API
   exception from a solver failure (convergence, matrix, memory).
2. Check that the class was compiled by the bundled javac and that the input
   file is the class or model intended for this run.
3. Check the declared outputs in this run directory; a clean log with missing
   files is still a failure.
4. Run the verification. A wrong scalar often exposes an API or selection
   mistake that no log line mentions.
5. Only then change the model or settings. Do not relax a threshold before
   checking the premise, the selection, the units and the dataset.

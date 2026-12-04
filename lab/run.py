#!/usr/bin/env python3
"""AutoComsol lab runner.

Compiles the Java references under ``autocomsol/references/examples`` and runs a
compiled class through ``comsolbatch``, then hands the exported CSV to the
case's verification script in ``lab/verification``.

Usage:
    python run.py compile                          compile every example
    python run.py run <Class> <run-dir> [args...]  run an already compiled class
    python run.py all <Class> <run-dir> [args...]  compile then run
    python run.py sweep [--all] [--keys K1,K2]     compile, run, verify cases
    python run.py probes                           compile and run the API probes

Contract for a Java model's ``main``: args[0] is the MPH path to save, args[1]
the field CSV path; any further args are case-specific extra outputs. The
runner always passes absolute paths inside a fresh run directory, so a failed
run can never be reported as a pass from a previous run's artifacts.

A pass means all of: the batch exit code is 0, the batch log carries no error
banner, every declared artifact exists, and the verification (for a case) or
the suite verdict (for the probes) passes. ``batch_failures`` is the only place
that decision is made.

Environment:
    COMSOL_COMPILE / COMSOL_BATCH   command paths (default: found on PATH)
    COMSOL_NP                       solver core count (default: min(8, cores))
"""

import json
import locale
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

from cases import CASES

LAB = Path(__file__).resolve().parent
ROOT = LAB.parent
EXAMPLES = ROOT / "autocomsol" / "references" / "examples"
BUILD_EXAMPLES = LAB / "build" / "classes"
BUILD_PROBES = LAB / "build" / "probes"
RUNS_ROOT = LAB / "runs"
VERIFICATION = LAB / "verification"

TIMEOUT_SEC = 600

# comsolbatch reports a Java exception, a rejected API call, or a failed study
# through this banner and still exits 0. The banner is the log gate; the word
# "error" alone is not, because "error estimates" is ordinary solver output.
ERROR_BANNER = "/*****Error********/"

# Solver cores for one batch process. Cases still run one at a time: the largest
# needs ~4 GB resident, so parallel cases would contend for memory. An explicit
# number is mandatory because comsolbatch 6.2 turns any other value into an
# invalid JVM option (-XX:ParallelGCThreads=<value>) and dies before writing a
# batch log, which would surface as a misleading "export missing" failure.
COMSOL_NP = os.environ.get("COMSOL_NP") or str(min(8, os.cpu_count() or 1))
if not COMSOL_NP.isdigit():
    sys.exit(f"ERROR: COMSOL_NP must be a core count, got {COMSOL_NP!r}")


def find_tool(name, env_var):
    return os.environ.get(env_var) or shutil.which(name)


def comsol_commands():
    compile_cmd = find_tool("comsolcompile", "COMSOL_COMPILE")
    batch_cmd = find_tool("comsolbatch", "COMSOL_BATCH")
    if not compile_cmd or not batch_cmd:
        sys.exit(
            "ERROR: comsolcompile/comsolbatch not found. "
            "Set COMSOL_COMPILE/COMSOL_BATCH or add COMSOL to PATH."
        )
    return Path(compile_cmd).resolve(), Path(batch_cmd).resolve()


def compile_toolchain():
    """Return the COMSOL javac and public API jar.

    The bundled javac is required: a class compiled by a newer system JDK is
    rejected by the bundled JRE ("class file version ... only recognizes up to
    55.0"), so there is no fallback to comsolcompile.
    """
    compile_cmd, _ = comsol_commands()
    root = compile_cmd.parents[2]
    javac = root / "java" / "win64" / "jre" / "bin" / "javac.exe"
    if not javac.exists():
        sys.exit(f"ERROR: COMSOL javac not found at {javac}")
    plugins = javac.parents[4] / "plugins"
    api_jar = next(iter(sorted(plugins.glob("com.comsol.api_*.jar"))), None)
    if api_jar is None:
        sys.exit(f"ERROR: public API jar not found under {plugins}")
    return javac, api_jar


def compile_sources(sources, label, build_dir):
    """Compiles the given Java sources into build_dir; returns the javac exit code."""
    if not sources:
        sys.exit(f"ERROR: no Java sources for '{label}'")
    javac, api_jar = compile_toolchain()
    shutil.rmtree(build_dir, ignore_errors=True)
    build_dir.mkdir(parents=True)
    proc = subprocess.run(
        [
            str(javac),
            "-encoding",
            "UTF-8",
            "-cp",
            str(api_jar),
            "-d",
            str(build_dir),
            *map(str, sources),
        ],
        check=False,
        capture_output=True,
        text=True,
        encoding=locale.getencoding(),
        errors="replace",
    )
    (LAB / "build" / f"{label}.compile.stdout.log").write_text(
        proc.stdout or "", encoding="utf-8"
    )
    (LAB / "build" / f"{label}.compile.stderr.log").write_text(
        proc.stderr or "", encoding="utf-8"
    )
    print(
        f"[compile] {label}: rc={proc.returncode} sources={len(sources)} out={build_dir}"
    )
    if proc.returncode != 0:
        print((proc.stderr or "").strip(), file=sys.stderr)
    return proc.returncode


def compile_examples():
    return compile_sources(sorted(EXAMPLES.rglob("*.java")), "examples", BUILD_EXAMPLES)


def compile_probes():
    return compile_sources(
        sorted((LAB / "probes").glob("*.java")), "probes", BUILD_PROBES
    )


def batch_log_status(batch_log):
    """Return "clean", "error banner", or "batch log missing" for one run."""
    if not batch_log.exists():
        return "batch log missing"
    text = batch_log.read_text(encoding="utf-8", errors="replace")
    return "error banner" if ERROR_BANNER in text else "clean"


def run_batch(
    class_name,
    run_dir,
    args,
    timeout=TIMEOUT_SEC,
    np=COMSOL_NP,
    build_dir=BUILD_EXAMPLES,
):
    """Run one compiled class with comsolbatch; returns (rc, status).

    ``status`` records the facts a pass decision needs: the process exit code,
    the log gate, and which caller-declared artefacts this run did not write.
    """
    _, batch_cmd = comsol_commands()
    run_dir = Path(run_dir).resolve()
    run_dir.mkdir(parents=True, exist_ok=True)
    class_file = Path(build_dir) / f"{class_name}.class"
    if not class_file.exists():
        return 2, {
            "class": class_name,
            "batch_rc": 2,
            "log_status": "class missing",
            "missing_artifacts": [],
            "elapsed_sec": 0.0,
        }

    if not args:
        args = [str(run_dir / f"{class_name}.mph"), str(run_dir / "field.csv")]

    batch_log = run_dir / "batch.log"
    started = time.time()
    proc = subprocess.run(
        [
            str(batch_cmd),
            "-inputfile",
            str(class_file),
            "-outputfile",
            str(run_dir / "out.mph"),
            "-batchlog",
            str(batch_log),
            "-stoptime",
            str(timeout),
            "-np",
            str(np),
            *args,
        ],
        check=False,
        capture_output=True,
        text=True,
        encoding=locale.getencoding(),
        errors="replace",
    )
    (run_dir / "run.stdout.log").write_text(proc.stdout or "", encoding="utf-8")
    (run_dir / "run.stderr.log").write_text(proc.stderr or "", encoding="utf-8")

    status = {
        "class": class_name,
        "batch_rc": proc.returncode,
        "elapsed_sec": round(time.time() - started, 1),
        "log_status": batch_log_status(batch_log),
        "missing_artifacts": [Path(a).name for a in args if not Path(a).exists()],
    }
    (run_dir / "status.json").write_text(json.dumps(status, indent=2), encoding="utf-8")
    return proc.returncode, status


def batch_failures(status):
    """Return every reason this batch run cannot count as a pass."""
    reasons = []
    if status["batch_rc"] != 0:
        reasons.append(f"batch exit {status['batch_rc']}")
    if status["log_status"] != "clean":
        reasons.append(status["log_status"])
    if status["missing_artifacts"]:
        reasons.append("missing " + ", ".join(status["missing_artifacts"]))
    return reasons


def lab_python():
    venv_python = LAB / ".venv" / "Scripts" / "python.exe"
    if venv_python.exists():
        return str(venv_python)
    sys.exit(f"ERROR: {venv_python} missing; run 'uv sync' in {LAB}")


def verify_case(key, case, csv_path, run_dir):
    """Run the case verification script; returns (rc, health dict or None)."""
    json_out = run_dir / "health.json"
    md_out = run_dir / "health.md"
    proc = subprocess.run(
        [
            lab_python(),
            str(VERIFICATION / case.script),
            str(csv_path),
            str(json_out),
            str(md_out),
        ],
        check=False,
        capture_output=True,
        text=True,
        encoding=locale.getencoding(),
        errors="replace",
    )
    if proc.returncode != 0:
        print(
            f"[verify] {key} rc={proc.returncode}\n{proc.stdout}{proc.stderr}",
            file=sys.stderr,
        )
    try:
        return proc.returncode, json.loads(json_out.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return proc.returncode, None


def run_case(key):
    """Run and verify one case in a fresh directory. Returns a summary row."""
    case = CASES[key]
    run_dir = RUNS_ROOT / key
    shutil.rmtree(run_dir, ignore_errors=True)
    run_dir.mkdir(parents=True)

    args = [str(run_dir / f"{key}.mph"), str(run_dir / "field.csv")]
    args += [str(run_dir / name) for name in case.extra_outputs]

    started = time.time()
    _, status = run_batch(key, run_dir, args)
    elapsed = round(time.time() - started, 1)
    csv_path = run_dir / "field.csv"

    reasons = batch_failures(status)

    row = {
        "key": key,
        "tier": case.tier,
        "batch_rc": status["batch_rc"],
        "log_status": status["log_status"],
        "elapsed_sec": elapsed,
    }
    if reasons:
        row.update(status="FAIL", reason="; ".join(reasons), checks=0)
        print(f"[sweep] {key}: FAIL ({row['reason']})")
        return row

    ver_rc, health = verify_case(key, case, csv_path, run_dir)
    checks = (health or {}).get("checks", [])
    failed = [c["name"] for c in checks if not c.get("ok")]
    ok = ver_rc == 0 and (health or {}).get("overall_status") == "PASS"
    row.update(
        status="PASS" if ok else "FAIL",
        reason=None if ok else ("; ".join(failed) or "verification failed"),
        checks=len(checks),
    )
    print(f"[sweep] {key}: {row['status']} ({row['checks']} checks, {elapsed}s)")
    return row


def write_summary(rows, skipped):
    passed = sum(1 for r in rows if r["status"] == "PASS")
    summary = {
        "aggregate_status": "PASS" if passed == len(rows) else "FAIL",
        "pass": passed,
        "total": len(rows),
        "skipped_heavy": skipped,
        "cases": rows,
    }
    (RUNS_ROOT / "aggregate-summary.json").write_text(
        json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8"
    )
    lines = [
        "# Regression summary",
        "",
        f"**{summary['aggregate_status']}** — {passed}/{len(rows)} PASS",
        "",
        "| case | tier | status | checks | batch | log | sec | reason |",
        "| --- | --- | --- | --- | --- | --- | --- | --- |",
    ]
    for r in rows:
        lines.append(
            f"| {r['key']} | {r['tier']} | {r['status']} | {r['checks']} | "
            f"{r['batch_rc']} | {r['log_status']} | {r['elapsed_sec']} | {r['reason'] or '-'} |"
        )
    if skipped:
        lines += ["", f"Skipped heavy cases (run `sweep --all`): {', '.join(skipped)}"]
    (RUNS_ROOT / "aggregate-summary.md").write_text(
        "\n".join(lines) + "\n", encoding="utf-8"
    )
    return summary


def sweep(keys=None, run_all=False):
    if keys and run_all:
        sys.exit("ERROR: use either --keys or --all, not both")
    if keys:
        unknown = [k for k in keys if k not in CASES]
        if unknown:
            sys.exit(f"ERROR: unknown cases {unknown}; known: {sorted(CASES)}")
        order = [k for k in CASES if k in keys]
        skipped = []
    elif run_all:
        order = list(CASES)
        skipped = []
    else:
        order = [k for k, case in CASES.items() if not case.heavy]
        skipped = [k for k, case in CASES.items() if case.heavy]

    if compile_examples() != 0:
        print("[sweep] compile failed; no case was run", file=sys.stderr)
        return 1

    for key in skipped:
        print(f"[sweep] skip heavy {key} (use --all)")
    rows = [run_case(key) for key in order]
    summary = write_summary(rows, skipped)
    print(f"[sweep] {summary['pass']}/{summary['total']} PASS")
    return 0 if summary["aggregate_status"] == "PASS" else 1


def probes():
    """Compiles and runs the probe suite in one COMSOL process."""
    if compile_probes() != 0:
        print("[probes] compile failed", file=sys.stderr)
        return 1
    run_dir = RUNS_ROOT / "probes"
    shutil.rmtree(run_dir, ignore_errors=True)
    run_dir.mkdir(parents=True)
    _, status = run_batch(
        "ProbeSuite",
        run_dir,
        [
            str(run_dir / "heat.csv"),
            str(run_dir / "heat.png"),
        ],
        build_dir=BUILD_PROBES,
    )
    stdout = (run_dir / "run.stdout.log").read_text(encoding="utf-8", errors="replace")
    failed = [
        line
        for line in stdout.splitlines()
        if line.startswith("PROBE ") and " FAIL " in line
    ]
    for line in failed:
        print(f"[probes] {line}", file=sys.stderr)
    reasons = batch_failures(status)
    if failed:
        reasons.append(f"{len(failed)} probe(s) failed")
    if "PROBES PASS" not in stdout:
        reasons.append("probe suite did not print PROBES PASS")
    ok = not reasons
    print(f"[probes] {'PASS' if ok else 'FAIL'} ({status['elapsed_sec']}s)")
    if not ok:
        print(f"[probes] {'; '.join(reasons)}", file=sys.stderr)
    return 0 if ok else 1


def parse_sweep_flags(argv):
    keys = None
    run_all = False
    i = 0
    while i < len(argv):
        if argv[i] == "--all":
            run_all = True
            i += 1
        elif argv[i] == "--keys" and i + 1 < len(argv):
            keys = [k.strip() for k in argv[i + 1].split(",") if k.strip()]
            i += 2
        else:
            sys.exit(f"unknown sweep option: {argv[i]}")
    return keys, run_all


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    action = argv[1]

    if action == "compile":
        return compile_examples()

    if action == "probes":
        return probes()

    if action in ("run", "all"):
        if len(argv) < 4:
            sys.exit("usage: run.py run|all <Class> <run-dir> [args...]")
        class_name, run_dir, args = argv[2], argv[3], argv[4:]
        if action == "all" and compile_examples() != 0:
            return 1
        _, status = run_batch(class_name, run_dir, args)
        print(json.dumps(status, indent=2))
        reasons = batch_failures(status)
        if reasons:
            print(f"[run] FAIL: {'; '.join(reasons)}", file=sys.stderr)
        return 0 if not reasons else 1

    if action == "sweep":
        keys, run_all = parse_sweep_flags(argv[2:])
        return sweep(keys, run_all)

    sys.exit(f"unknown action: {action}")


if __name__ == "__main__":
    sys.exit(main(sys.argv))

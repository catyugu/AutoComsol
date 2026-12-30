# Official COMSOL MCP Server

COMSOL v2027 ships an MCP Server that exposes a small tool set and a Java shell
over the Model Context Protocol. It is a transport and execution surface for the
native COMSOL API, not a second modeling API: everything the tools do is done
through the same Java model object documented in the other reference topics.

## Topology and connection

The MCP Server is a local STDIO process launched by the agent client. It
connects to a COMSOL Multiphysics Server and executes API commands there on
behalf of the agent.

```text
agent client --STDIO--> comsolmcpserver --websocket--> Multiphysics Server
 ^
 COMSOL Desktop client (MPH client) must be connected
```

- Transport is **STDIO only**. The agent client starts the `comsolmcpserver`
  executable; no HTTP endpoint or long-lived Agent-side service is configured.
- The MCP Server reads the host, port, and authentication of the most recent
  client-server connection from the COMSOL preferences. `-host` and `-port`
  override the host and port; the credentials still come from COMSOL
  preferences.
- The default port is 2036 (`comsolmcpserver -h` shows only `-host` and
  `-port`). The first client-server connection stores the credentials in
  `<home>/.comsol/v2027/login.properties`; the user sets them once in the
  official client-server flow. Do not write credentials into the agent
  configuration or the repository.
- An **MPH client** (the Desktop window connected to the same Multiphysics
  Server) must be connected. Without one, `java-shell` and
  `get-model-java-history` fail with `A Multiphysics client must be connected to
the server.` The agent cannot replace this client with a batch process.
- Start order: Multiphysics Server, then Desktop client connected to it, then
  the agent launches the MCP Server. To recover a lost connection, reopen the
  client and restart the agent or MCP Server; a running Multiphysics Server
  keeps its loaded models, but unsaved API-created models owned by a closed
  client session are not recovered.
- In the default single-client setup a second MCP Server process cannot attach
  while the first is connected: it fails with
  `Server_is_in_use_by_another_client`. The `-multi` server mode, if used, must
  be configured on the Multiphysics Server before client connections; this was
  not tested here.

## Tools

Six tools are exposed. Their names and schemas come from `tools/list`; there is
no dedicated tool for listing models, loading, saving, meshing, solving, or
exporting. Those operations are Java API calls inside `java-shell`.

| Tool                     | Arguments                         | Returns                                            | Notes                                                                                         |
| ------------------------ | --------------------------------- | -------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| `java-shell`             | `code` (string, required)         | shell prompt, stdout, and echoed expression values | Runs code in the COMSOL Java shell; the built-in `model` variable is the currently open model |
| `get-model-java-history` | none                              | compacted Java source for the active model         | The Java that reconstructs the current model state; only the active model                     |
| `get-agent-instructions` | none                              | the `file:///AGENTS.md` text                       | Same content as the MCP resource                                                              |
| `get-solver-log`         | `lines` (integer, required, >= 0) | last `lines` lines of the solver log               | Reads the client solver log, not a model tree; returns an empty string when there is no log   |
| `cancel-command`         | none                              | acknowledgement                                    | Requests cancellation on a separate non-blocking lane; discards partial solution              |
| `stop-command`           | none                              | acknowledgement                                    | Stops a running study while retaining partial work; resume with `continueRun()`               |

The server also publishes the resource `file:///AGENTS.md` with the vendor's
agent instructions. Read it before the first tool use; `get-agent-instructions`
is the fallback for clients without resource support.

## Models are identified by tags, not by a tool

`java-shell` is a Java shell, not a request/response modeling API. The active
client model is available as `model`; other models are reached through their
tags. The shell has static helpers from `com.comsol.api.ModelLanguageBase`
available, including `createModel()`, `modelTags()`, `getModel(tag)`,
`loadModel(path)`, `saveModel(model, path)`, `removeModel(model)`, `selectNode`,
`getFilePath(path)`, `exists(path)`, `readFile`, and `writeFile`. `Model` is
visible in the shell. `ModelUtil` and `java.util` are not imported by default;
use a fully qualified name or an explicit `import`.

```java
System.out.println(model.tag());
System.out.println(java.util.Arrays.toString(modelTags()));
System.out.println(java.util.Arrays.toString(model.param().varnames()));
System.out.println(java.util.Arrays.toString(model.component().tags()));
```

- `model` is re-bound for each call to the model open in the client. Assigning
  `model = other` inside a snippet does not change what the next call sees.
- `createModel()` and `loadModel(path)` add a model to the client session and
  return it, but do **not** make it the active client model. Keep the returned
  variable or fetch it with `getModel(tag)`; the tag is also visible in
  `modelTags()`.
- `loadModel` accepts `user:///name.mph` and `temp:///name.mph` as well as
  absolute paths. `model.save(path)` does not understand the file schemes: pass
  an absolute path.
- `get-model-java-history` serializes only the active client model. A model
  created by `createModel()` is reproducible from your own build code and the
  saved MPH; it will not appear in that tool until it is the active model.
- The shell session belongs to the active client model. Switching or closing
  the model window discards shell variables, imports, and API-created models
  from the previous session. Save before asking the user to switch models, and
  re-discover the new session with `modelTags()` after a switch.
- Do not remove models belonging to other sessions. Remove only the temporary
  model you created; the server model list is shared state.

## Java shell execution context

The shell is a JShell-like evaluator, not a Java `main` program.

| Aspect  | Java shell (MCP)                                                                           | Independent Java class (batch)                                |
| ------- | ------------------------------------------------------------------------------------------ | ------------------------------------------------------------- |
| Entry   | code snippets; no class or `main`                                                          | `public class` with `public static void main(String[])`       |
| Model   | predefined `model`; helpers from `ModelLanguageBase`                                       | `ModelUtil.create/load`; explicit imports                     |
| State   | variables, classes, and imports persist across calls until the client model window changes | the JVM process owns its state; nothing survives process exit |
| Output  | stdout and automatically echoed expressions returned as text                               | stdout captured in the batch log                              |
| Failure | tool result `isError: true` with `FlException` class and message                           | error banner in the batch log; the process still exits 0      |
| Files   | `user:///`, `temp:///`, or an absolute path                                                | COMSOL-native exports and direct Java file writes             |
| UI      | changes are made in the connected Desktop client                                           | headless                                                      |

- Statements, loops, local variables, imports, and class definitions are
  accepted; a `main` method is unnecessary.
- A **compile error** aborts the whole snippet before any statement runs. A
  **runtime exception** stops at the failing statement: earlier statements in
  the same snippet may already have taken effect. Confirm the model tree before
  retrying, and do not assume the failed call rolled the model back.
- The tool result for a failing call carries the exception text and
  `structuredContent` (`className`, `message`, `cause`, `suppressed`). Read the
  message; it names the offending interface, feature, or property and the line
  inside the snippet.
- Exceptions are expected for unknown strings; catch them when probing, or ask
  the contract layer first (`hasProperty`, `properties`,
  `getAllowedPropertyValues`, `ModelApiHelper`). Do not use an exception as the
  normal control flow of a finished model.
- `get-model-java-history` returns compacted Java for the active model, for
  example `model.param().set("P", "3[m]", "history probe");` followed by the
  component creation. It is the quickest way to turn an existing model into
  reproducible source, but it is not a substitute for reading the actual
  modeling code when a user needs a standalone program.

## File access in the shell

- `user:///name` resolves under
  `<home>/.comsol/v2027/applications/files/user/`. This is the persistent
  application-file area and the simplest place to save a deliverable or an
  export from the shell.
- `temp:///name` resolves under the Multiphysics Server's temporary directory
  and is removed when the server exits. Use it only for throwaway probes.
- `getFilePath(path)` returns the canonical path only when the file exists and
  returns `null` otherwise. `writeFile("user:///name", "")` can create a
  placeholder to resolve a new path, but the usual route is to use the
  user-area absolute path directly.
- `model.save` takes a filesystem path, while `loadModel` accepts the COMSOL
  scheme. `result().export("...").set("filename",...)` accepts an absolute
  path; Data and Image exports were both tested in the shell.

## Reading state, results, and errors

- Prefer targeted queries over printing the whole model tree: read tags from
  `model.component().tags()`, `model.param().varnames()`, a component's
  `physics().tags()`, `material().tags()`, `mesh().tags()`, and
  `study().tags()`, then read only the node you need.
- Evaluate small results in the model with a coupling operator and
  `EvalGlobal` (as in `results.md`); return scalars, not the full field array.
  For a point, create `CutPoint3D` and `EvalPoint`.
- `get-solver-log` returns the solver log of the latest solve in the client
  session, even when the active model is not the solved one. Use it after a
  solve to read convergence, matrix, and error output; `lines` caps the tail.
- `cancel-command` and `stop-command` are handled on a separate lane; they must
  be sent concurrently on the **same** MCP connection while the solving tool
  call is still pending. In our single-client setup a second MCP server process
  could not connect during a solve: it returned
  `Server_is_in_use_by_another_client`. A multi-client server needs the
  Multiphysics Server's `-multi` mode (not tested here), and one MCP connection
  should still not be shared for unrelated model edits.
- Stop retains the partial solution: after `stop-command` the pending
  `java-shell` call returns `Canceled computation`, and
  `study.continueRun()` resumes and reaches the final time. Cancel discards the
  partial result: after `cancel-command` the pending call also returns
  `Canceled computation`, and that solution must not be used as a completed
  run. Because a synchronous tool call blocks until the solve returns, use a
  concurrent call for the interrupt (or let the client's timeout mechanism do
  it).
- A Java-shell error after an interrupt is the normal signal, not a tool crash;
  read the `Canceled computation` message and decide from the intended command
  whether a partial solution exists. If it was a cancel, rerun; if it was a stop,
  `continueRun()` on the study or solution node.
- After a failed snippet, check what already changed, fix the smallest missing
  piece, and re-run only the remaining step. Avoid repeating a `create` on a tag
  that already exists: query the tags first.

## File access outside the shell

The MCP Server itself executes on the same machine as the agent client in the
single-machine setup. In a multimachine setup the COMSOL client and server own
the files: use the COMSOL file schemes (`user:///`, `temp:///`) for paths that
must cross the process boundary. A path that exists only on the agent machine
is not automatically visible to the Multiphysics Server.

## Comparison with the Java batch path

Use the MCP path when the user has a model open and wants to inspect, modify,
or explore it interactively. Use a standalone Java class and `comsolbatch` when
the model must be reproducible from source, solved unattended, run in a
regression, or executed when no MCP Server or Desktop client is available.

| Need                                   | MCP `java-shell`                             | Java batch                                         |
| -------------------------------------- | -------------------------------------------- | -------------------------------------------------- |
| Inspect the open model                 | preferred; direct access to `model`          | load the saved MPH or rebuild it                   |
| Make one parameter change and re-solve | preferred; no compile or process start       | slower; requires source or an MPH                  |
| Long-lived, versioned model            | possible, but keep the source in the project | preferred; source is the authoritative definition  |
| Unattended regression                  | requires server, client, and credentials     | no MCP dependency; lab is self-contained           |
| Result                                 | evaluate with a coupling or point node       | export to CSV and run the independent verification |
| API unknown                            | probe a snippet; read the exception          | compile a small probe or use `ModelApiHelper`      |

Both paths use the same `Model` API and the same property names; the
differences are the entry point, state lifetime, file paths, and failure
reporting.

## Evidence

Verified on COMSOL 2027.0.0.305 (Windows): tool list from
`tools/list`; `java-shell` context, state persistence, compile/runtime failure
behavior, model tags, save/load, Data and Image exports; EcSquareStationary recreated through the shell gives `ec.normJ =
5.998e7 A/m^2` with area 1 and average potential 0.5 V; EcTCylinderStationary
recreated through the shell gives centre/interfacial/wall temperatures
366.814/333.113/309.792 K, within 0.21 K of the analytic values and within
0.003 K of the batch export. A fresh shell after switching the active model
lost its variables and API-created models, as described above. A concurrent
`stop-command` stopped a 10001-step transient solve (`Canceled computation`;
the stop tool returned `Stop requested`), and `continueRun()` reached the final
time 200 s; a concurrent `cancel-command` returned `Cancellation requested` and
the solve returned `Canceled computation`. A second MCP server connection
during a solve failed with `Server_is_in_use_by_another_client`.

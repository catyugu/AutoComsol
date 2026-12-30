# Official COMSOL MCP Server

COMSOL v2027 ships an MCP Server that exposes a small tool set and a Java shell
over the Model Context Protocol. It is a transport and execution surface for the
native COMSOL API, not a second modeling API. The model API is the one described
by the other reference topics; `execution.md` covers the independent batch path.

## Topology and connection

```text
agent client --STDIO--> comsolmcpserver --websocket--> Multiphysics Server
                                                             ^
                                        COMSOL Desktop client (MPH client)
```

- Transport is STDIO only. The agent client starts `comsolmcpserver`; no HTTP
  endpoint or long-lived agent-side service is configured.
- The server reads host, port and authentication of the most recent
  client-server connection from the COMSOL preferences. `-host` and `-port`
  override host and port; credentials still come from the preferences. The
  default port is 2036.
- The first client-server connection stores credentials in
  `<home>/.comsol/v2027/login.properties`. The user sets them once in the
  official desktop flow. Do not copy credentials into agent configuration or a
  repository.
- A Desktop MPH client must be connected. Without one, `java-shell` and
  `get-model-java-history` fail with
  `A Multiphysics client must be connected to the server.` A batch process
  cannot replace this client.
- Start order: Multiphysics Server, Desktop client connected to it, then the
  agent launches the MCP Server. To recover a lost connection, reopen the client
  and restart the agent or MCP Server. A running Multiphysics Server keeps its
  loaded models, but unsaved API-created models owned by a closed client session
  are not recovered.
- In the default single-client setup a second MCP Server process cannot attach
  while the first is connected; it fails with
  `Server_is_in_use_by_another_client`. A multi-client server needs the
  Multiphysics Server's `-multi` mode, configured before client connections.

## Tools

Six tools are exposed. Their schemas come from `tools/list`; there is no
dedicated tool for listing models, loading, saving, meshing, solving or
exporting. Those operations are Java API calls inside `java-shell`.

| Tool                     | Arguments                         | Returns                                        | Notes                                                                           |
| ------------------------ | --------------------------------- | ---------------------------------------------- | ------------------------------------------------------------------------------- |
| `java-shell`             | `code` (string, required)         | shell prompt, stdout, echoed expression values | Runs code in the COMSOL Java shell; `model` is the currently open model         |
| `get-model-java-history` | none                              | compacted Java for the active model            | Reconstructs the active model only                                              |
| `get-agent-instructions` | none                              | the `file:///AGENTS.md` text                   | Same content as the MCP resource                                                |
| `get-solver-log`         | `lines` (integer, required, >= 0) | last `lines` lines of the solver log           | Reads the client solver log; empty when there is no log                         |
| `cancel-command`         | none                              | acknowledgement                                | Cancels on a separate lane; discards partial solution                           |
| `stop-command`           | none                              | acknowledgement                                | Stops a running study while retaining partial work; resume with `continueRun()` |

The server also publishes the resource `file:///AGENTS.md` with the vendor's
agent instructions. Read it before the first tool use;
`get-agent-instructions` is the fallback for clients without resource support.

## Model identity and the Java shell

`java-shell` is a Java shell, not a request/response modeling API. The active
client model is `model`; other models are reached by tag. The shell has static
helpers from `com.comsol.api.ModelLanguageBase`: `createModel()`, `modelTags()`,
`getModel(tag)`, `loadModel(path)`, `saveModel(model, path)`,
`removeModel(model)`, `selectNode`, `getFilePath(path)`, `exists(path)`,
`readFile` and `writeFile`. `Model` is visible. `ModelUtil` and `java.util` are
not imported by default; use a fully qualified name or an explicit `import`.

```java
System.out.println(model.tag());
System.out.println(java.util.Arrays.toString(modelTags()));
System.out.println(java.util.Arrays.toString(model.param().varnames()));
System.out.println(java.util.Arrays.toString(model.component().tags()));
```

- `model` is re-bound for each call to the model open in the client. Assigning
  `model = other` inside a snippet does not change what the next call sees.
- `createModel()` and `loadModel(path)` add a model to the client session and
  return it, but do not make it the active client model. Keep the returned
  variable or fetch it with `getModel(tag)`; the tag is also in `modelTags()`.
- `loadModel` accepts `user:///name.mph`, `temp:///name.mph` and absolute paths.
  `model.save(path)` does not understand those schemes; pass an absolute path.
- `get-model-java-history` serializes only the active client model. A model
  created by `createModel()` is reproducible from your build code and the saved
  MPH; it will not appear in that tool until it is the active model.
- The shell session belongs to the active client model. Switching or closing
  the model window discards shell variables, imports and API-created models
  from the previous session. Save before asking the user to switch models, and
  re-discover the session with `modelTags()` after a switch.
- Do not remove models belonging to other sessions. The server model list is
  shared state; remove only a temporary model you created.

## Java shell execution context

- Statements, loops, local variables, imports and class definitions are accepted;
  a `main` method is unnecessary.
- A compile error aborts the whole snippet before any statement runs. A runtime
  exception stops at the failing statement: earlier statements in the same
  snippet may already have taken effect. Confirm the model tree before retrying;
  a failed call is not rolled back.
- A failing call returns `isError: true` with the exception class and message,
  and `structuredContent` (`className`, `message`, `cause`, `suppressed`). Read
  the message: it names the offending interface, feature or property.
- Exceptions are expected while probing an unknown string. Catch them, or ask
  the contract layer first (`hasProperty`, `properties`,
  `getAllowedPropertyValues`, `ModelApiHelper`). Do not use exceptions as normal
  control flow in a finished model.
- Shell output is captured as text. Return scalars and short arrays, not whole
  field arrays.

## File access

- `user:///name` resolves under
  `<home>/.comsol/v2027/applications/files/user/`. Use it for a deliverable or
  an export, or use the corresponding absolute path.
- `temp:///name` resolves under the Multiphysics Server's temporary directory
  and is removed when the server exits. Use it only for throwaway probes.
- `getFilePath(path)` returns the canonical path only when the file exists and
  returns `null` otherwise. `writeFile("user:///name", "")` creates a placeholder
  that resolves a new path.
- `result().export("...").set("filename", ...)` accepts an absolute path.
- In a multimachine setup the COMSOL client and server own the files. Use the
  COMSOL schemes for paths that must cross the process boundary; a path that
  exists only on the agent machine is not automatically visible to the
  Multiphysics Server.

## Reading state, results and errors

- Prefer targeted queries over printing the whole model tree: read tags from
  `model.component().tags()`, `model.param().varnames()`, and the component's
  `physics().tags()`, `material().tags()`, `mesh().tags()`, `study().tags()`,
  then read only the node you need.
- Evaluate small results in the model with a coupling operator and `EvalGlobal`
  (`results.md`). Return scalars, not the full field. For a point, create a
  `CutPoint3D` dataset and `EvalPoint`.
- `get-solver-log` returns the solver log of the latest solve in the client
  session, even when the active model is not the solved one. Use it after a
  solve for convergence, matrix and error output; `lines` caps the tail.
- After a failed snippet, check what already changed, fix the smallest missing
  piece, and re-run only the remaining step. Query tags before repeating a
  `create` on a tag that already exists.

## Interrupts and recovery

- `cancel-command` and `stop-command` are handled on a separate lane. They must
  be sent concurrently on the same MCP connection while the solving call is
  still pending. A second MCP Server connection cannot attach during a solve in
  the default single-client setup.
- `stop` retains the partial solution: the pending `java-shell` call returns
  `Canceled computation`, and `study.continueRun()` can resume to the final
  time.
- `cancel` discards the partial result: the pending call also returns
  `Canceled computation`, and that solution must not be used as a completed run.
- A shell error after an interrupt is the normal signal, not a tool crash. Read
  the `Canceled computation` message and decide from the intended command
  whether a partial solution exists.

## Provenance

Verified on COMSOL v2027 (Windows): the tool list, Java shell context,
state persistence, compile and runtime failure behavior, model tags, save/load,
Data and Image exports, a recreated `EcSquareStationary` and
`EcHtCoaxialCylinderStationary` matching their batch values, a concurrent stop followed
by `continueRun()`, a concurrent cancel, and the
`Server_is_in_use_by_another_client` connection failure.

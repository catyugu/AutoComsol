# API evidence before writing a case

A COMSOL API string is a runtime registry key, so it has to come from a source
that knows the registry rather than from memory. COMSOL v2027 provides a native
introspection helper and a live Java shell; use them before scanning jars or
running a solve.

## Four evidence levels

Keep the question and the evidence level separate. A successful call at one
level does not prove the next one.

| Level                   | Question                                                                                       | Cheapest evidence                                                                                      | Not sufficient for                                |
| ----------------------- | ---------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------ | ------------------------------------------------- |
| A existence             | Does the class, branch, feature type, property, enum, physics interface, or variable exist?    | `ModelApiHelper`; `hasProperty`, `properties`, `getAllowedPropertyValues`; compile against the API jar | correct configuration or behavior                 |
| B configuration         | Did the value stick, and did the selection bind the intended entities?                         | `getString` read-back; `selection().entities()`; tags and counts in the model tree                     | that the setting changes the solution             |
| C behavior              | Does this setting change the solution in the intended direction?                               | a minimal model with a known reference or a controlled two-configuration experiment                    | numerical agreement with an independent reference |
| D numerical correctness | Does the result match an analytic solution, a conservation law, or a converged discretization? | the analytic case, a conservation check, mesh and time-step refinement                                 | API availability or general applicability         |

An API existence check is not behavior evidence. A configuration read-back is
not numerical evidence. Do not upgrade a claim to D because the batch log is
clean or the field looks plausible.

## Start with ModelApiHelper

`com.comsol.model.util.ModelApiHelper` is in the public API jar and answers
registry questions without creating a model. It works in the Java shell and in
a batch class.

| Call                                     | Example                                            | Returns                                                            |
| ---------------------------------------- | -------------------------------------------------- | ------------------------------------------------------------------ |
| `getTypes(branch, sdim)`                 | `getTypes("geom", "2D")`                           | feature-type strings in that model branch                          |
| `getProperties(type, sdim)`              | `getProperties("Rectangle", "2D")`                 | every property of every matching branch, with type and description |
| `getAllowedValues(type, property, sdim)` | `getAllowedValues("Rotate", "axistype", "3D")`     | pipe-separated legal codes                                         |
| `getPhysicsInterfaces(product, sdim)`    | `getPhysicsInterfaces("ACDC", "3D")`               | physics interface strings for that product                         |
| `getPhysicsFeatures(interface, sdim)`    | `getPhysicsFeatures("ConductiveMedia", "2D")`      | feature-type strings available on that interface                   |
| `getMethodDoc(class, method)`            | `getMethodDoc(GeomSequence.class, "absRepairTol")` | HTML documentation strings for matching overloads                  |

```java
import com.comsol.model.util.ModelApiHelper;
System.out.println(ModelApiHelper.getTypes("geom", "2D"));
System.out.println(ModelApiHelper.getAllowedValues("Rotate", "axistype", "3D"));
System.out.println(ModelApiHelper.getPhysicsFeatures("ConductiveMedia", "2D"));
```

- `getProperties` can return several branches with the same type name:
  `Rectangle` matches both `model.func.Rectangle` and `model.geom.Rectangle`.
  Read the branch header and take the one you are creating.
- The registry is static: it proves that a feature or key is known and which
  enum codes are legal. It does not give the feature's live default or prove
  that a setting changes the solution. Read the default with `getString` on a
  newly created feature and use a behavior probe where it matters.
- Product names are the vendor product keys (`ACDC`, `HEATTRANSFER`,
  `STRUCTURALMECHANICS`, `RF`,...). The MCP resource lists the vendor's
  product set.
- `getPhysicsInterfaces` is dimension-specific: `MagneticFieldsCurrentsOnly`,
  for example, appears for ACDC in 3D but not in 2D. Do not move a string to
  another dimension without querying.

Evidence (v2027): `getTypes("geom", "2D")` returns the geometry
branch including `Rectangle`, `Square`, `Union`, `Difference`, `Array`,
`Revolve`; `getProperties("Rectangle", "2D")` returns both branches with their
properties; `getAllowedValues("Rotate", "axistype", "3D")` returns
`x|y|z|cartesian|spherical`; `getPhysicsInterfaces("ACDC", "3D")` and
`("ACDC", "2D")` differ exactly as described above;
`getPhysicsFeatures("ElectromagneticWaves", "3D")` includes `Port` and
`PeriodicCondition`; `getMethodDoc(GeomSequence.class, "absRepairTol")` returns
the getter and setter documentation.

## Query the current model

For an existing model, the active model is cheaper than a registry probe: it
already knows its own feature types, keys, tags, and selections.

```java
System.out.println(model.tag());
System.out.println(java.util.Arrays.toString(model.param().varnames()));
System.out.println(java.util.Arrays.toString(model.component().tags()));
System.out.println(java.util.Arrays.toString(model.component("comp1").physics().tags()));
```

- Read the model branch and the actual tag before querying a feature. A model
  created from a case and a model opened in the Desktop can have different
  tags for the same physics.
- `feature.properties()` lists the keys; `feature.getString(key)` returns the
  live value or default; `feature.getAllowedPropertyValues(key)` returns the
  legal codes for that feature.
- `selection().entities()` reports what a selection actually resolved to. A
  feature that binds a named selection can still resolve to the wrong number
  of entities; check the count and dimension.
- `get-model-java-history` in the MCP shell returns compacted Java for the
  active model. It is a fast way to see the current build sequence, but it is
  only available for the active model (see `mcp.md`).

## COMSOL-generated Java

The next authoritative source is a Java file COMSOL itself generated from a
working model.

| Route                                               | What it gives                                                                                  |
| --------------------------------------------------- | ---------------------------------------------------------------------------------------------- |
| Save as Model File for Java                         | the full build sequence of the open model: geometry, selections, physics, mesh, study, exports |
| Record Code                                         | every GUI operation performed while recording, as Java, in the order the GUI applies it        |
| Record Method                                       | the same calls wrapped as a reusable model method                                              |
| Compact History                                     | removes redundant history entries before an export, so the file reflects the final model state |
| Java shell                                          | execute and immediately test a call against the active model                                   |
| Programming Reference Manual and Java API reference | documented method names, argument types, and call order                                        |

- Build a minimal model in the Desktop, save it as a Model File for Java, and
  read the generated sequence. It carries the property keys and the call order
  the GUI itself uses.
- Record Code is the shortest route for a sequence that depends on earlier
  state (selection before physics, mesh before study); Record Method does the
  same for a method body.
- Compact the history first when the model was edited heavily, or the export
  replays every intermediate operation.
- Generated code is a hypothesis for your own model, not a template: it writes
  absolute tags, GUI defaults, and redundant `set` calls. Compile and run it
  once, then keep only what your case needs.
- These are vendor-documented routes. A generated file that was never compiled
  and run in this environment is not local evidence.

## Jar class listing for existence

When no model or introspection call is available, list the installation jars
to learn which classes and operators exist before spending solve time on a
guessed string.

```powershell
$root = (Get-Command comsolcompile).Source | Split-Path | Split-Path | Split-Path
& "$env:JAVA_HOME/bin/jar.exe" tf "$root/plugins/com.comsol.api_1.0.0.jar" |
 Select-String 'ImageExport|NumericalFeature|SurfacePlot|PlotGroup'
```

- A class proves that a class exists, not that the `op="..."` string you plan
  to write is the registered key. Follow it with `ModelApiHelper` or a probe.
- The listing is the cheapest headless step and is never sufficient on its own.

## Mine an official.mph dmodel.xml for exact strings

An official model is COMSOL serializing its own registry keys, so `dmodel.xml`
inside the `.mph` zip is an authoritative source for the exact string.

```python
import os, re, zipfile
root = os.environ["COMSOL_ROOT"]
z = zipfile.ZipFile(os.path.join(root, "applications",
 "Heat_Transfer_Module", "Applications",
 "forced_air_cooling_with_heat_sink.mph"))
d = z.read("dmodel.xml").decode("utf-8", errors="replace")
print(re.findall(r'<GeomFeature op="([A-Za-z]+)"', d))
print(re.findall(r'<StudyFeature op="([A-Za-z]+)"', d))
print(re.findall(r'op="(PlotGroup[A-Za-z0-9]*)"', d))
```

- Mining produces a hypothesis, not a verdict: a string present in some
  official model still has to be compiled and run to see whether your property
  names and call order are accepted.
- The local v2027 application library contains about 2,300 models; use the
  corpus for the key-name and legal-code distribution of one interface family,
  not as a substitute for defaults and rejection behavior.
- A GUI-serialized feature can carry several ambient or reference keys at once,
  and only one of them is the physical input; do not read the first key you
  find.
- Locate the model branch and the feature first. A cross-section of all
  `applications/**/*.mph` files is useful for existence, not for the live
  default of a feature.

Evidence (v2027): the local application library has 2,296 `.mph`
files; the API jar lists the expected geometry, study, result, and export
classes; the reference cases compile and solve against v2027.

## Temporary probe protocol

A throwaway class compiled against the API and run through `comsolbatch`, or a
snippet in the MCP Java shell, is the way to learn whether a call order and a
property name are accepted.

```java
public class ApiProbes {
 public static void main(String[] args) throws Exception {
 Model model = ModelUtil.create("Model");
 model.component().create("comp1", true);
 model.component("comp1").geom().create("geom1", 3);
 try {
 model.component("comp1").geom("geom1").create("arr1", "Array");
 System.out.println("ARRAY_OK");
 } catch (Throwable t) {
 System.out.println("ARRAY_FAIL: " + t);
 }
 // one probe block per unknown string
 }
}
```

- One probe per string, each catching `Throwable`, each printing its own
  `<NAME>_OK` or `<NAME>_FAIL: <exception>`.
- In the shell, the same block is a snippet; a compile error aborts the whole
  snippet, while a runtime exception stops at the failing statement. Read the
  model tree before retrying.
- Compile with the bundled javac and run once through `comsolbatch`; read the
  verdicts from stdout and the batch log, not from the exit code alone.
- Delete the scratch class once the conclusion is written into the reference;
  it must not enter the case list.
- A fact that will outlive the session belongs in the shared probe suite, which
  runs every probe in one COMSOL process; the probe's conclusion goes into the
  reference topic and the probe may be deleted.

Evidence: the lasting `ProbeSuite` and the temporary probes; COMSOL
2027.0.0.305.

## Contract versus behaviour

`hasProperty`, `properties()`, `getAllowedPropertyValues`, and `getString` prove
that a key exists and what its default is; none of them proves the solver reads
it.

```java
ParameterEntity f = model.component("comp1").physics("ht").feature("hf1");
f.hasProperty("minput_temperature"); // key exists on this feature type
f.properties(); // every legal key for the current type
f.getAllowedPropertyValues("HeatFluxType"); // legal enum values
f.getValueType("Text"); // "String", "Double",...
f.getString("Text"); // current value, default if never set
```

A legal key that accepts a `set` is not necessarily the key the physics reads.
Prove it with a solved behavior check: change one candidate at a time and compare
a scalar that the candidate must move. Set the candidates far apart, otherwise a
mesh or tolerance effect can mimic the answer. `properties()` listing a key, and
`set()` accepting it, are exactly the conditions under which an inert key is
invisible.

## Default-value determination

Read a freshly created feature before writing it: `getString` returns the
interface default, so a `set` of that value is noise that hides which keys
matter.

```java
PhysicsFeature hf = model.component("comp1").physics("ht").create("hf1", "HeatFluxBoundary", 1);
hf.getString("HeatTransferCoefficientType"); // UserDef -> drop the set
hf.getString("HeatFluxType"); // GeneralInwardHeatFlux -> write it
hf.getString("Text"); // 293.15 K -> write it
```

- Re-read after switching an enum key: a default can depend on another key's
  current choice, so a value read before the switch is not the value in force
  after it.
- The per-feature defaults and the sets worth keeping are in `physics.md`; this
  file only establishes how to read them.
- Deleting a `set` needs a behavior run on the analytic case plus the full
  regression; the contract read alone cannot tell an inert property from an
  effective one.

Evidence: default-read probes on the features in `physics.md`; the v2027
regression and `ProbeSuite` re-checked the defaults used by the bundled cases.

## Downgrade when a new string fails

A rejected string downgrades the case to an already validated equivalent
instead of blocking delivery.

| Rejected                             | Fallback                                         | Status                          |
| ------------------------------------ | ------------------------------------------------ | ------------------------------- |
| geometry `Array`                     | N copied bodies plus `Union`                     | validated fallback              |
| `Image` export                       | omit the image, keep the numeric payload         | validated fallback              |
| `result().numerical()` derived value | `PlotGroup1D` plus `Global` plus a `Plot` export | validated fallback              |
| `Eigenfrequency` study               | `"Eigenvalue"`, then re-verify                   | fallback, not triggered locally |

- Record the disproved candidate in the pitfalls list at the same time, so the
  next attempt does not retry it.
- Downgrade the API call, not the acceptance criterion: a fallback still has to
  pass the analytic or physical checks.
- Replace a string only with a locally validated one; "looks equivalent" is not
  evidence.

Evidence: the fallbacks in the bundled cases; the v2027 regression validates
the current accepted strings.

## Trigger conditions that force evidence

Collect evidence before writing the string into a case in any of these
situations.

1. The string appears in no reference case and in no mapping table.
2. The string appears only in the naming table, without a `validated on <Case>`
   marker.
3. Cross-version or cross-module availability is in doubt, since COMSOL strings
   change with version and licensed module.
4. Several candidate names exist for one concept: `Array` versus `Pattern`,
   `Eigenfrequency` versus `Eigenvalue`, `HeatTransfer` versus
   `HeatTransferInSolids`.

- When two candidates are plausible, probe both and record the rejected one as
  a pitfall.
- The cost order is: `ModelApiHelper` and the active model first, then generated
  Java or the manual, then shell probe or temporary batch probe, then jar
  listing and official-model mining; skip a step only when the previous one
  already answered the question.
- A physics fact and an API fact are separate claims: the recipe holds the
  physics, this file holds how the string was established.

Evidence: the v2027 `ProbeSuite`, `ModelApiHelper` queries, and `physics.md`
pitfalls; COMSOL 2027.0.0.305.

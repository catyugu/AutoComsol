# API evidence

A COMSOL API string is a runtime registry key, so it must come from a source
that knows the registry, not from memory. This file covers the cheapest ways to
establish the string and its meaning. The claim levels are defined once in
`verification.md`; `hasProperty`, `properties`, `getAllowedPropertyValues`,
`getString`, compilation and `ModelApiHelper` establish existence and
configuration only, never behavior or numerical correctness.

## Start with ModelApiHelper

`com.comsol.model.util.ModelApiHelper` is in the public API jar and answers
registry questions without creating a model. It works in the Java shell and in a
batch class.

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
- The registry is static. It proves that a feature or key is known and which
  enum codes are legal; it does not give the live default or prove that a
  setting changes the solution. Read the default with `getString` on a newly
  created feature and use a behavior probe where it matters.
- Product names are vendor product keys (`ACDC`, `HEATTRANSFER`,
  `STRUCTURALMECHANICS`, `RF`, ...). The MCP resource lists the vendor product
  set.
- `getPhysicsInterfaces` is dimension-specific. For example,
  `MagneticFieldsCurrentsOnly` appears for ACDC in 3D but not in 2D. Do not move
  a string to another dimension without querying.
- On v2027, `getTypes("geom", "2D")` includes `Rectangle`, `Square`, `Union`,
  `Difference`, `Array` and `Revolve`; `getAllowedValues("Rotate", "axistype",
"3D")` returns `x|y|z|cartesian|spherical`; and
  `getPhysicsFeatures("ElectromagneticWaves", "3D")` includes `Port` and
  `PeriodicCondition`.

## Query the current model

For an existing model, the active model is cheaper than a registry probe: it
already knows its feature types, keys, tags and selections.

```java
System.out.println(model.tag());
System.out.println(java.util.Arrays.toString(model.param().varnames()));
System.out.println(java.util.Arrays.toString(model.component().tags()));
System.out.println(java.util.Arrays.toString(model.component("comp1").physics().tags()));
```

- Read the branch and the actual tag before querying a feature. A model created
  from a case and a model opened in Desktop can have different tags for the same
  physics.
- `feature.properties()` lists the keys; `feature.getString(key)` returns the
  live value or default; `feature.getAllowedPropertyValues(key)` returns the
  legal codes for that feature.
- `selection().entities()` reports what a selection actually resolved to. A
  feature bound to a named selection can still resolve to the wrong number of
  entities; check the count and dimension.
- `get-model-java-history` in the MCP shell returns compacted Java for the
  active model. It is a fast view of the current build sequence and is available
  only for the active model (`mcp.md`).

## COMSOL-generated Java

The next authoritative source is a Java file COMSOL itself generated from a
working model.

| Route                                               | What it gives                                                                                  |
| --------------------------------------------------- | ---------------------------------------------------------------------------------------------- |
| Save as Model File for Java                         | the full build sequence of the open model: geometry, selections, physics, mesh, study, exports |
| Record Code                                         | every GUI operation performed while recording, in the order the GUI applies it                 |
| Record Method                                       | the same calls wrapped as a reusable model method                                              |
| Compact History                                     | removes redundant history entries before an export                                             |
| Java shell                                          | execute and immediately test a call against the active model                                   |
| Programming Reference Manual and Java API reference | documented method names, argument types and call order                                         |

- Build a minimal model in Desktop, save it as a Model File for Java, and read
  the generated sequence. It carries the property keys and call order the GUI
  uses.
- Compact the history first when the model was edited heavily, or the export
  replays every intermediate operation.
- Generated code is a hypothesis for your model, not a template: it writes
  absolute tags, GUI defaults and redundant `set` calls. Compile and run it once,
  then keep only what the case needs.
- These are vendor-documented routes. A generated file that was never compiled
  and run in this environment is not local evidence.

## Other existence sources

- **Jar class listing.** `jar tf` on the public API jar shows which classes
  exist. A class proves a class exists, not that an `op="..."` string or a
  property key is registered. Follow with `ModelApiHelper` or a probe.
- **Official `.mph` mining.** `dmodel.xml` inside an `.mph` zip is COMSOL
  serializing its own registry keys, so it is a good source for exact strings.
  A string present in an official model is still a hypothesis for your model:
  locate the branch and feature, and compile/run your property names and call
  order. The application library is useful for key-name distributions, not for
  live defaults or rejection behavior.

## Temporary probe protocol

A throwaway class compiled against the API and run through `comsolbatch`, or a
snippet in the MCP Java shell, determines whether a call order and property name
are accepted.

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
    }
}
```

- One probe per string, each catching `Throwable`, each printing its own
  `<NAME>_OK` or `<NAME>_FAIL: <exception>`.
- In the shell, a compile error aborts the whole snippet while a runtime
  exception stops at the failing statement. Read the model tree before retrying.
- Compile with the bundled javac and run once through `comsolbatch`; read the
  verdicts from stdout and the batch log, not from the exit code alone.
- Delete the scratch class once the conclusion is written into the reference. A
  fact that will outlive the session belongs in the shared probe suite, which
  runs all probes in one COMSOL process; the conclusion still goes into the
  matching reference topic.

## Contract versus behavior

`hasProperty`, `properties()`, `getAllowedPropertyValues` and `getString` prove
that a key exists and what its current value is; none proves that the solver
reads it.

```java
PhysicsFeature f = model.component("comp1").physics("ht").feature("hf1");
f.hasProperty("minput_temperature");
f.properties();
f.getAllowedPropertyValues("HeatFluxType");
f.getValueType("Text");
f.getString("Text");
```

- A legal key that accepts a `set` is not necessarily the key the physics reads.
  Prove it with a solved behavior check: change one candidate at a time and
  compare a scalar the candidate must move. Set candidates far apart, otherwise
  a mesh or tolerance effect can mimic the answer.
- A property can be listed and accepted yet have no effect. `properties()` and
  `set()` succeeding are exactly the conditions under which an inert key is
  invisible.
- A physics fact and an API fact are separate claims: the physics recipe owns
  the behavior, this file owns how the string was established.

## Determine the default before writing

Read a freshly created feature before writing it: `getString` returns the
interface default, so a `set` of that value is noise that hides which keys
matter.

```java
PhysicsFeature hf = model.component("comp1").physics("ht").create("hf1", "HeatFluxBoundary", 1);
hf.getString("HeatTransferCoefficientType");
hf.getString("HeatFluxType");
hf.getString("Text");
```

- Re-read after switching an enum key: a default can depend on another key's
  current choice, so a value read before the switch is not the value in force
  after it.
- Per-feature defaults are in the physics topics. This file only establishes how
  to read them.
- Removing a `set` needs a behavior run plus the relevant regression; a contract
  read alone cannot separate an inert key from an effective one.

## When to verify an API string

Collect evidence before writing the string into a model when:

1. The string appears in no reference case and in no validated table.
2. It appears only as a name, without a validated example or probe.
3. Cross-version or cross-module availability is in doubt.
4. Several candidate names exist for one concept.

- When two candidates are plausible, probe both and record the rejected one as a
  pitfall.
- Cost order: `ModelApiHelper` and the active model; generated Java or the
  manual; shell or batch probe; jar listing and official-model mining. Skip a
  step only when the previous step already answered the question.
- If a string is rejected, move to the closest locally validated equivalent and
  record the rejected string. Change the API call, not the acceptance criterion,
  and never substitute an unvalidated "looks equivalent" string.

## Provenance

Established on COMSOL v2027: the `ModelApiHelper` queries above, the
active-model queries, the probe protocol and `ProbeSuite`, and the reference
cases compiled and solved against v2027.

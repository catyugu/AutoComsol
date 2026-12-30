# Geometry probing fallback

Use native named selections (`selections.md`) first. Reach for `GeomInfo` only
when no box, ball, cylinder, adjacent or set selection expresses the criterion,
and convert the sampled result into a named explicit selection so the physics
setup never depends on entity numbering.

Create geometry, call `geom.run()`, then derive the entities needed by physics
selections from `GeomInfo`.

## 2D edges

For each edge from `1` to `geom.getNEdges()`, call
`edgeX(edge, new double[] {0.5})`. Classify the sampled midpoint by coordinate
tolerance, then use the resulting edge ids in `selection().set(...)`.

- The inner sketch of a `WorkPlane` is not a finalized geometry:
  `plane.getVertexCoord()` and `plane.getNFaces()` throw "This sequence has no
  finalized geometry" before the 3D sequence is built. This recipe applies to a
  component 2D geometry or a finalized 3D sequence, not the work-plane sketch.
- Validated edge ordering on the square plate happened to be left=1, bottom=2,
  top=3, right=4. That is evidence for `edgeX`, not a numbering convention to
  reuse.

## 3D faces

Call `faceParamRange(face)` before `faceX`. Use the midpoint of each returned
parameter interval, and sample multiple points where a curved or segmented
surface is possible.

- Planar faces: classify a constant x, y or z coordinate.
- Cylindrical walls: classify with `x*x + y*y` near the target radius; a
  cylinder wall may be partitioned into multiple faces.
- Use all matching face ids for a physical boundary such as an inner or outer
  cylindrical wall.

## Domains and exterior faces

- `geom.getUpDown()[1]` provides the face-to-domain relation used in the
  validated multi-domain cases.
- `geom.getAdj(2, 3)` identifies face/domain adjacency: one adjacent domain
  indicates an exterior face, two indicate an interior interface.
- Combine adjacency with face samples or domain-level geometric measures to
  classify materials and contacts.

`EcHtCoaxialCylinderStationary` shows core/shell identification;
`EcHtSmBusbarStationary` shows exterior-face and bolt-end identification.

## GeomInfo limits

- `getVertexDomain()` on a geometry `GeomInfo` returns -1 for every vertex.
  `getVertex()`, `getPVertex()` and `getVtx()` are mesh operations and throw
  "Unsupported operation".
- `getVertexCoord()` is a 3 x N array (rows are x, y, z; columns are vertices).
- `faceParamRange` for a planar face returns percentage bounds such as
  `[-0.6, 100.6, -0.6, 100.6]`; a cylindrical wall returns
  `[angle, 0..100]`. Take the midpoint of each returned interval instead of
  assuming `[0, 1]`.

## Ordering caveat

Face numbering is not consistently ordered across `getAdj(2, 3)`, `getUpDown()`
and `faceX()` enumeration. On some geometries the adjacency array can disagree
with the face samples (validated on the emw slab). When the two conflict,
classify faces by their sampled face-centre coordinates instead of by adjacency
counts; do not trust either ordering to match physics selection numbering.

## Curved and Revolve surfaces

Surfaces produced by `Revolve` may have a non-rectangular parameter domain. A
sampled `faceX` point can fall outside the domain and throw
"Face parameter out of range" (the `geometry.revolve` probe builds such a shell).
When sampling many points across a face, wrap `faceX` in try/catch and skip
out-of-range samples rather than letting one point abort the classification.

Provenance: `ProbeSuite` (`geometry.revolve`), the cylinder and busbar cases and
COMSOL v2027.

import com.comsol.model.GeomObjectSelection;
import com.comsol.model.MeshFeature;
import com.comsol.model.Model;
import com.comsol.model.SelectionFeature;
import com.comsol.model.util.ModelUtil;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * API contract probes, run in one COMSOL process.
 *
 * <p>Each probe builds its own model, asserts a contract fact, and removes the model afterwards.
 * They answer questions that cost a full solve to get wrong: which selection entity a box actually
 * captures, whether a geometry feature publishes its own domain, whether a named selection really
 * drives a boundary condition.
 *
 * <p>The last probe is behavioural: one 3D conduction block with a convective face supplies the
 * boundary average, the volume average and integral, a point value, and both export paths. With
 * hL/k = 1 the convective face sits at the arithmetic mean of the two imposed temperatures and the
 * linear field gives every other expected number in closed form.
 */
public class ProbeSuite {
    interface Probe {
        void run(String tag) throws Exception;
    }

    static int failures = 0;

    static void probe(String name, Probe body) {
        String tag = "probe_" + name.replace('.', '_');
        long started = System.nanoTime();
        try {
            body.run(tag);
            System.out.println(String.format(
                    java.util.Locale.ROOT, "PROBE %s OK (%.1f s)", name, (System.nanoTime() - started) / 1e9));
        } catch (Throwable t) {
            failures++;
            System.out.println("PROBE " + name + " FAIL " + t);
        } finally {
            try {
                ModelUtil.remove(tag);
            } catch (Throwable ignored) {
                // a probe that failed during creation may have nothing to remove
            }
        }
    }

    static void expect(String what, int expected, int[] actual) {
        if (actual.length != expected) {
            throw new IllegalStateException(
                    what + ": expected " + expected + " entities, got " + Arrays.toString(actual));
        }
    }

    /** Asserts a domain count directly; never wraps the count in an array whose length is fixed. */
    static void expectDomains(String what, int expected, Model model) {
        int actual = model.component("comp1").geom("geom1").getNDomains();
        if (actual != expected) {
            throw new IllegalStateException(what + ": expected " + expected + " domains, got " + actual);
        }
    }

    /** A NaN comparison is always false, so negate a true comparison instead of using > tol. */
    static void expectClose(String what, double actual, double expected, double tol) {
        if (!(Math.abs(actual - expected) <= tol)) {
            throw new IllegalStateException(what + ": got " + actual + ", expected " + expected + " +/- " + tol);
        }
    }

    static void expectContains(String what, int[] actual, int value) {
        for (int v : actual) {
            if (v == value) return;
        }
        throw new IllegalStateException(what + ": " + value + " not in " + Arrays.toString(actual));
    }

    static SelectionFeature box(Model model, String tag, int dim, String[] lo, String[] hi) {
        SelectionFeature sel = model.component("comp1").selection().create(tag, "Box");
        sel.set("entitydim", String.valueOf(dim));
        sel.set("xmin", lo[0]);
        sel.set("xmax", hi[0]);
        sel.set("ymin", lo[1]);
        sel.set("ymax", hi[1]);
        sel.set("zmin", lo[2]);
        sel.set("zmax", hi[2]);
        return sel;
    }

    public static void main(String[] args) throws Exception {
        probe("selection.box", ProbeSuite::boxProbe);
        probe("selection.set_algebra", ProbeSuite::setAlgebraProbe);
        probe("selection.geometry_origin", ProbeSuite::geometryOriginProbe);
        probe("selection.cumulative", ProbeSuite::cumulativeProbe);
        probe("selection.named_binding", ProbeSuite::namedBindingProbe);
        probe("selection.parameter_change", ProbeSuite::parameterChangeProbe);
        probe("geometry.array", ProbeSuite::arrayProbe);
        probe("geometry.revolve", ProbeSuite::revolveProbe);
        probe("mesh.named_size", ProbeSuite::meshNamedSizeProbe);
        probe("physics.shape_order", ProbeSuite::shapeOrderProbe);
        probe("thermal.native_results",
                tag
                -> thermalProbe(tag,
                        args.length > 0 ? args[0] : "probe_thermal.csv",
                        args.length > 1 ? args[1] : "probe_thermal.png"));
        probe("axisymmetric.integrals",
                tag -> axisymmetricProbe(tag, args.length > 2 ? args[2] : "probe_axisymmetric.csv"));

        System.out.println(failures == 0 ? "PROBES PASS" : "PROBES FAIL " + failures);
        if (failures > 0) {
            throw new IllegalStateException(failures + " probe(s) failed");
        }
    }

    /** Two separated blocks: a box selects a domain, a plane selects a face, and condition matters. */
    static void boxProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        twoBlocks(model);

        SelectionFeature domain = box(model, "dom", 3, new String[] {"0", "0", "0"}, new String[] {"1", "1", "1"});
        expect("domain box", 1, domain.entities());

        SelectionFeature loose = box(model, "loose", 2, new String[] {"0", "-1", "-1"}, new String[] {"0", "2", "2"});
        expect("plane box with default condition", 5, loose.entities());

        SelectionFeature tight =
                box(model, "tight", 2, new String[] {"-1e-6[m]", "-1", "-1"}, new String[] {"1e-6[m]", "2", "2"});
        tight.set("condition", "inside");
        expect("plane box with inside", 1, tight.entities());

        SelectionFeature other = box(model, "other", 2, new String[] {"2", "-1", "-1"}, new String[] {"2", "2", "2"});
        other.set("condition", "inside");
        expect("plane box at a second block", 1, other.entities());
    }

    /** Spatial types and set algebra on two blocks. */
    static void setAlgebraProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        twoBlocks(model);

        SelectionFeature domain = box(model, "dom", 3, new String[] {"0", "0", "0"}, new String[] {"1", "1", "1"});
        domain.entities();

        SelectionFeature ball = model.component("comp1").selection().create("ball", "Ball");
        ball.set("entitydim", "3");
        ball.set("posx", "0.5");
        ball.set("posy", "0.5");
        ball.set("posz", "0.5");
        ball.set("r", "0.7");
        expect("ball", 1, ball.entities());

        SelectionFeature cyl = model.component("comp1").selection().create("cyl", "Cylinder");
        cyl.set("entitydim", "3");
        cyl.set("pos", new String[] {"0.5", "0.5", "0"});
        cyl.set("axis", new String[] {"0", "0", "1"});
        cyl.set("r", "0.7");
        cyl.set("top", "1");
        cyl.set("bottom", "0");
        expect("cylinder", 1, cyl.entities());

        SelectionFeature adjacent = model.component("comp1").selection().create("adj", "Adjacent");
        adjacent.set("entitydim", "3");
        adjacent.set("outputdim", "2");
        adjacent.set("input", new String[] {"dom"});
        expect("adjacent faces of one block", 6, adjacent.entities());

        SelectionFeature second = box(model, "dom2", 3, new String[] {"2", "0", "0"}, new String[] {"3", "1", "1"});
        second.entities();
        SelectionFeature union = model.component("comp1").selection().create("uni", "Union");
        union.set("entitydim", "3");
        union.set("input", new String[] {"dom", "dom2"});
        expect("union", 2, union.entities());

        SelectionFeature inter = model.component("comp1").selection().create("int", "Intersection");
        inter.set("entitydim", "3");
        inter.set("input", new String[] {"dom", "ball"});
        expect("intersection", 1, inter.entities());

        SelectionFeature complement = model.component("comp1").selection().create("cmp", "Complement");
        complement.set("entitydim", "3");
        complement.set("input", new String[] {"dom"});
        expect("complement", 1, complement.entities());
        expectContains("complement content", complement.entities(), 2);

        SelectionFeature topFace =
                box(model, "topface", 2, new String[] {"-1", "-1", "1"}, new String[] {"1.5", "1.5", "1"});
        topFace.set("condition", "inside");
        expect("top face of the first block", 1, topFace.entities());
        SelectionFeature diff = model.component("comp1").selection().create("dif", "Difference");
        diff.set("entitydim", "2");
        diff.set("add", new String[] {"adj"});
        diff.set("subtract", new String[] {"topface"});
        expect("difference of a face set", 5, diff.entities());

        SelectionFeature fresh = box(model, "exbox", 2, new String[] {"2", "-1", "-1"}, new String[] {"2", "2", "2"});
        fresh.set("condition", "inside");
        SelectionFeature explicit = model.component("comp1").selection().create("ex", "Explicit");
        explicit.geom("geom1", 2).set(fresh.entities());
        expect("explicit", 1, explicit.entities());
    }

    /** A geometry feature publishes its own domain, and selresultshow controls which dimensions. */
    static void geometryOriginProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 3);
        model.component("comp1").geom("geom1").create("blk1", "Block");
        model.component("comp1").geom("geom1").feature("blk1").set("size", new double[] {1, 1, 1});
        model.component("comp1").geom("geom1").feature("blk1").set("selresult", "on");
        model.component("comp1").geom("geom1").run();

        List<String> tags = Arrays.asList(model.component("comp1").selection().tags());
        if (!tags.contains("geom1_blk1_dom")) {
            throw new IllegalStateException("no domain selection published: " + tags);
        }
        if (tags.contains("geom1_blk1_bnd")) {
            throw new IllegalStateException("boundary selection published without selresultshow");
        }

        GeomObjectSelection dom = model.component("comp1").geom("geom1").selection("blk1.dom");
        expect("published domain", 1, dom.entities("blk1"));

        model.component("comp1").geom("geom1").feature("blk1").set("selresultshow", "all");
        model.component("comp1").geom("geom1").run();
        GeomObjectSelection bnd = model.component("comp1").geom("geom1").selection("blk1.bnd");
        expect("published boundaries", 6, bnd.entities("blk1"));
    }

    /** A cumulative selection aggregates features created after it, and binds to a material. */
    static void cumulativeProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 3);
        model.component("comp1").geom("geom1").selection().create("csel", "CumulativeSelection");
        model.component("comp1").geom("geom1").create("blk1", "Block");
        model.component("comp1").geom("geom1").feature("blk1").set("size", new double[] {1, 1, 1});
        model.component("comp1").geom("geom1").create("blk2", "Block");
        model.component("comp1").geom("geom1").feature("blk2").set("pos", new double[] {2, 0, 0});
        model.component("comp1").geom("geom1").feature("blk2").set("size", new double[] {1, 1, 1});
        model.component("comp1").geom("geom1").feature("blk2").set("contributeto", "csel");
        model.component("comp1").geom("geom1").run();

        GeomObjectSelection dim = model.component("comp1").geom("geom1").selection("csel.dom");
        expect("cumulative domain", 1, dim.entities("blk2"));

        model.component("comp1").material().create("mat1", "Common");
        model.component("comp1").material("mat1").selection().named("geom1_csel_dom");
        expect("material from cumulative selection",
                1,
                model.component("comp1").material("mat1").selection().entities());
    }

    /** Physics and material bindings accept a named selection and resolve it. */
    static void namedBindingProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        twoBlocks(model);
        model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
        SelectionFeature top = box(model, "top", 2, new String[] {"-1", "-1", "1"}, new String[] {"3", "3", "1"});
        top.set("condition", "inside");
        model.component("comp1").physics("ht").create("temp", "TemperatureBoundary", 2);
        model.component("comp1").physics("ht").feature("temp").selection().named("top");
        expect("boundary feature from named selection",
                2,
                model.component("comp1").physics("ht").feature("temp").selection().entities());
        if (!"top".equals(model.component("comp1").physics("ht").feature("temp").selection().named())) {
            throw new IllegalStateException("named selection did not read back");
        }
    }

    /** A linear Array replicates a solid; the copies stay separate bodies until unioned. */
    static void arrayProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 3);
        model.component("comp1").geom("geom1").create("blk1", "Block");
        model.component("comp1").geom("geom1").feature("blk1").set("size", new double[] {1, 1, 1});
        model.component("comp1").geom("geom1").create("arr1", "Array");
        model.component("comp1").geom("geom1").feature("arr1").selection("input").set(new String[] {"blk1"});
        model.component("comp1").geom("geom1").feature("arr1").set("size", new String[] {"3", "1", "1"});
        model.component("comp1").geom("geom1").feature("arr1").set("displ", new String[] {"1.5", "0", "0"});
        model.component("comp1").geom("geom1").run();
        expectDomains("linear array of three blocks", 3, model);
    }

    /** Revolve turns a work-plane sketch into a solid of revolution. */
    static void revolveProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 3);
        model.component("comp1").geom("geom1").create("wp1", "WorkPlane");
        model.component("comp1").geom("geom1").feature("wp1").set("quickplane", "xz");
        com.comsol.model.GeomSequence plane = model.component("comp1").geom("geom1").feature("wp1").geom();
        plane.create("r1", "Rectangle");
        plane.feature("r1").set("size", new String[] {"0.1", "0.05"});
        plane.feature("r1").set("pos", new String[] {"0.2", "0"});
        model.component("comp1").geom("geom1").create("rev1", "Revolve");
        model.component("comp1").geom("geom1").feature("rev1").set("revolvefrom", "workplane");
        model.component("comp1").geom("geom1").feature("rev1").set("workplane", "wp1");
        model.component("comp1").geom("geom1").feature("rev1").selection("input").set(new String[] {"wp1"});
        model.component("comp1").geom("geom1").feature("rev1").set("angtype", "full");
        model.component("comp1").geom("geom1").run();
        expectDomains("revolved annulus", 1, model);

        // quickz centres an xy work plane; the inner sketch is not queryable even after the 3D run.
        model.component("comp1").geom().create("geom2", 3);
        com.comsol.model.GeomSequence g2 = model.component("comp1").geom("geom2");
        g2.create("wp1", "WorkPlane");
        g2.feature("wp1").set("quickplane", "xy");
        g2.feature("wp1").set("quickz", "-0.05");
        com.comsol.model.GeomSequence p2 = g2.feature("wp1").geom();
        p2.create("r1", "Rectangle");
        p2.feature("r1").set("size", new String[] {"0.1", "0.05"});
        p2.feature("r1").set("pos", new String[] {"0", "0"});
        p2.run();
        g2.create("ext1", "Extrude");
        g2.feature("ext1").selection("input").set(new String[] {"wp1"});
        g2.feature("ext1").set("distance", "0.1");
        g2.run();
        if (g2.getNDomains() != 1) {
            throw new IllegalStateException("work-plane extrude: expected 1 domain, got " + g2.getNDomains());
        }
        double[] bbox = g2.getBoundingBox();
        expectClose("quickz z min", bbox[4], -0.05, 1e-9);
        expectClose("quickz z max", bbox[5], 0.05, 1e-9);
        try {
            p2.getVertexCoord();
            throw new IllegalStateException("inner work-plane sequence was queryable");
        } catch (Throwable expected) {
            String message = expected.toString();
            if (!message.contains("no finalized geometry")) {
                throw new IllegalStateException("unexpected inner-sequence failure: " + message, expected);
            }
        }

        // intbnd="off" dissolves the seam between two touching 2D rectangles: 2 domains -> 1.
        Model m2 = ModelUtil.create(tag + "_2d");
        m2.component().create("comp1", true);
        m2.component("comp1").geom().create("geom1", 2);
        m2.component("comp1").geom("geom1").create("r1", "Rectangle");
        m2.component("comp1").geom("geom1").feature("r1").set("size", new String[] {"0.1", "0.05"});
        m2.component("comp1").geom("geom1").feature("r1").set("pos", new String[] {"0", "0"});
        m2.component("comp1").geom("geom1").create("r2", "Rectangle");
        m2.component("comp1").geom("geom1").feature("r2").set("size", new String[] {"0.1", "0.05"});
        m2.component("comp1").geom("geom1").feature("r2").set("pos", new String[] {"0.1", "0"});
        m2.component("comp1").geom("geom1").create("uni1", "Union");
        m2.component("comp1").geom("geom1").feature("uni1").selection("input").set(new String[] {"r1", "r2"});
        m2.component("comp1").geom("geom1").run();
        if (m2.component("comp1").geom("geom1").getNDomains() != 2) {
            throw new IllegalStateException("default intbnd should keep 2 domains");
        }
        m2.component("comp1").geom("geom1").feature("uni1").set("intbnd", "off");
        m2.component("comp1").geom("geom1").run();
        if (m2.component("comp1").geom("geom1").getNDomains() != 1) {
            throw new IllegalStateException("intbnd=\"off\" should give 1 domain");
        }
        ModelUtil.remove(tag + "_2d");
    }

    /**
     * A spatial selection written with the parameter follows a geometry rebuild; one written with
     * the current number does not, and silently selects nothing.
     */
    static void parameterChangeProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        model.param().set("w", "0.1[m]", "plate width");
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 2);
        model.component("comp1").geom("geom1").create("r1", "Rectangle");
        model.component("comp1").geom("geom1").feature("r1").set("size", new String[] {"w", "0.1[m]"});
        model.component("comp1").geom("geom1").run();

        SelectionFeature parameterized = box(
                model, "right_param", 1, new String[] {"w-1e-6[m]", "-1", "0"}, new String[] {"w+1e-6[m]", "1", "0"});
        parameterized.set("condition", "inside");
        SelectionFeature literal = box(model,
                "right_literal",
                1,
                new String[] {"0.1-1e-6[m]", "-1", "0"},
                new String[] {"0.1+1e-6[m]", "1", "0"});
        literal.set("condition", "inside");
        expect("parameterized right edge before rebuild", 1, parameterized.entities());
        expect("literal right edge before rebuild", 1, literal.entities());

        model.param().set("w", "0.2[m]");
        model.component("comp1").geom("geom1").run();
        expect("parameterized right edge after rebuild", 1, parameterized.entities());
        expect("literal right edge after rebuild", 0, literal.entities());
    }

    /**
     * A Size child of the mesher accepts a named selection and produces the same mesh as the same
     * explicit face ids. A Size without a selection overrides a selection-bound size created before
     * it, even when that size sits on the mesh sequence.
     */
    static void meshNamedSizeProbe(String tag) throws Exception {
        int base = meshElements(tag + "_base", "base");
        int named = meshElements(tag + "_named", "named");
        int explicit = meshElements(tag + "_explicit", "explicit");
        int overridden = meshElements(tag + "_overridden", "overridden");
        System.out.println(
                "MESH_COUNTS base=" + base + " named=" + named + " explicit=" + explicit + " overridden=" + overridden);
        if (named != explicit) {
            throw new IllegalStateException(
                    "named and explicit local size differ: named=" + named + ", explicit=" + explicit);
        }
        if (!(base < named)) {
            throw new IllegalStateException("local size did not refine: base=" + base + ", named=" + named);
        }
        if (overridden != base) {
            throw new IllegalStateException(
                    "later global size did not override: overridden=" + overridden + ", base=" + base);
        }
    }

    /**
     * Meshes one 0.05 m block. Variant "base" has no local size, "named" and "explicit" add the same
     * 1.5 mm local size on the x = 0 face by name and by ids, "overridden" puts that size on the mesh
     * sequence and then adds a 5 mm global size on the mesher, which wins.
     */
    private static int meshElements(String modelTag, String variant) {
        try {
            Model model = ModelUtil.create(modelTag);
            model.component().create("comp1", true);
            model.component("comp1").geom().create("geom1", 3);
            model.component("comp1").geom("geom1").create("blk1", "Block");
            model.component("comp1").geom("geom1").feature("blk1").set("size", new double[] {0.05, 0.05, 0.05});
            model.component("comp1").geom("geom1").run();

            SelectionFeature wall =
                    box(model, "wall", 2, new String[] {"-1e-6[m]", "-1", "-1"}, new String[] {"1e-6[m]", "1", "1"});
            wall.set("condition", "inside");
            expect("wall face", 1, wall.entities());

            model.component("comp1").mesh().create("mesh1");
            if (variant.equals("overridden")) {
                MeshFeature seq = model.component("comp1").mesh("mesh1").create("size_seq", "Size");
                seq.selection().named("wall");
                seq.set("custom", "on");
                seq.set("hmax", "0.0015[m]");
            }
            MeshFeature ftet = model.component("comp1").mesh("mesh1").create("ftet1", "FreeTet");
            MeshFeature global = ftet.create("size_glob", "Size");
            global.set("custom", "on");
            global.set("hmax", "0.005[m]");
            if (variant.equals("named") || variant.equals("explicit")) {
                MeshFeature local = ftet.create("size_wall", "Size");
                if (variant.equals("named")) {
                    local.selection().named("wall");
                } else {
                    local.selection().geom("geom1", 2).set(wall.entities());
                }
                local.set("custom", "on");
                local.set("hmax", "0.0015[m]");
            }
            model.component("comp1").mesh("mesh1").run();
            return model.component("comp1").mesh("mesh1").getNumElem();
        } finally {
            try {
                ModelUtil.remove(modelTag);
            } catch (Throwable ignored) {
                // nothing to remove
            }
        }
    }

    /**
     * Behaviour, one small 3D solve: a named face carries the hot temperature, a named face is
     * convective, and the native evaluations return the closed-form numbers of the linear field.
     * With L = 0.1 m, k = 10 W/(m*K) and h = 100 W/(m^2*K) the convective face sits at
     * (T_hot + T_amb) / 2 = 323.15 K, the volume average and the centre point at 348.15 K, the
     * volume integral at 0.34815 K*m^3, and the volume at 0.001 m^3.
     */
    static void thermalProbe(String tag, String csv, String png) throws Exception {
        Model model = ModelUtil.create(tag);
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 3);
        model.component("comp1").geom("geom1").create("blk1", "Block");
        model.component("comp1").geom("geom1").feature("blk1").set("size", new double[] {0.1, 0.1, 0.1});
        model.component("comp1").geom("geom1").run();

        SelectionFeature hot =
                box(model, "hot", 2, new String[] {"-1e-6[m]", "-1", "-1"}, new String[] {"1e-6[m]", "1", "1"});
        hot.set("condition", "inside");
        SelectionFeature cold = box(model,
                "cold",
                2,
                new String[] {"0.1[m]-1e-6[m]", "-1", "-1"},
                new String[] {"0.1[m]+1e-6[m]", "1", "1"});
        cold.set("condition", "inside");
        expect("hot face", 1, hot.entities());
        expect("cold face", 1, cold.entities());

        model.component("comp1").material().create("mat1", "Common");
        model.component("comp1").material("mat1").propertyGroup("def").set("thermalconductivity", "10[W/(m*K)]");
        model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
        model.component("comp1").physics("ht").create("temp", "TemperatureBoundary", 2);
        model.component("comp1").physics("ht").feature("temp").selection().named("hot");
        model.component("comp1").physics("ht").feature("temp").set("T0", "373.15[K]");
        model.component("comp1").physics("ht").create("conv", "HeatFluxBoundary", 2);
        model.component("comp1").physics("ht").feature("conv").selection().named("cold");
        model.component("comp1").physics("ht").feature("conv").set("HeatFluxType", "ConvectiveHeatFlux");
        model.component("comp1").physics("ht").feature("conv").set("h", "100[W/(m^2*K)]");
        model.component("comp1").physics("ht").feature("conv").set("Text", "273.15[K]");

        // Created before the solve: EvalGlobal resolves an operator that is part of the solved state.
        model.component("comp1").cpl().create("aveop1", "Average");
        model.component("comp1").cpl("aveop1").selection().named("cold");
        model.component("comp1").cpl().create("aveop2", "Average");
        model.component("comp1").cpl("aveop2").selection().set(new int[] {1});
        model.component("comp1").cpl().create("intop1", "Integration");
        model.component("comp1").cpl("intop1").selection().set(new int[] {1});
        model.component("comp1").cpl().create("intop_cold", "Integration");
        model.component("comp1").cpl("intop_cold").selection().named("cold");
        model.component("comp1").cpl().create("maxop1", "Maximum");
        model.component("comp1").cpl("maxop1").selection().set(new int[] {1});

        model.component("comp1").mesh().create("mesh1");
        model.component("comp1").mesh("mesh1").autoMeshSize(3);
        model.component("comp1").mesh("mesh1").run();
        model.study().create("std1");
        model.study("std1").create("stat", "Stationary");
        model.study("std1").run();

        String[] exprs = {
                "aveop1(T)", "aveop2(T)", "intop1(T)", "intop1(1)", "intop_cold(T)", "intop_cold(1)", "maxop1(T)"};
        model.result().numerical().create("gev1", "EvalGlobal");
        model.result().numerical("gev1").set("data", "dset1");
        model.result().numerical("gev1").set("expr", exprs);
        model.result().numerical("gev1").run();
        double[][] table = model.result().numerical("gev1").getReal();
        if (table.length != exprs.length || table[0].length != 1) {
            throw new IllegalStateException("EvalGlobal shape is not " + exprs.length + " x 1");
        }
        expectClose("convective face average", table[0][0], 323.15, 0.01);
        expectClose("volume average of a linear field", table[1][0], 348.15, 0.05);
        expectClose("volume integral of a linear field", table[2][0], 0.34815, 5e-5);
        expectClose("volume integral of one", table[3][0], 0.001, 1e-6);
        expectClose("boundary integral of the convective face", table[4][0], 3.2315, 1e-3);
        expectClose("boundary area", table[5][0], 0.01, 1e-9);
        expectClose("domain maximum", table[6][0], 373.15, 0.01);

        model.result().dataset().create("cpt1", "CutPoint3D");
        model.result().dataset("cpt1").set("pointx", 0.05);
        model.result().dataset("cpt1").set("pointy", 0.05);
        model.result().dataset("cpt1").set("pointz", 0.05);
        model.result().numerical().create("pt1", "EvalPoint");
        model.result().numerical("pt1").set("data", "cpt1");
        model.result().numerical("pt1").set("expr", new String[] {"T"});
        model.result().numerical("pt1").run();
        double[][] point = model.result().numerical("pt1").getReal();
        if (point.length != 1 || point[0].length != 1) {
            throw new IllegalStateException("EvalPoint shape is not 1 x 1");
        }
        expectClose("point value at the block centre", point[0][0], 348.15, 0.05);

        model.result().export().create("data1", "Data");
        model.result().export("data1").set("data", "dset1");
        model.result().export("data1").set("expr", new String[] {"T"});
        model.result().export("data1").set("filename", csv);
        model.result().export("data1").run();

        List<String> csvLines = Files.readAllLines(Path.of(csv));
        String dataHeader = csvLines.stream()
                                    .filter(line -> line.toLowerCase().startsWith("% x,"))
                                    .findFirst()
                                    .orElseThrow(() -> new IllegalStateException("Data header missing"));
        if (!dataHeader.toLowerCase().contains("x,y,z,t")) {
            throw new IllegalStateException("Data header is not x,y,z,T: " + dataHeader);
        }
        List<String> dataRows = new java.util.ArrayList<>();
        for (String line : csvLines) {
            if (!line.startsWith("%") && !line.isBlank()) {
                dataRows.add(line);
            }
        }
        if (dataRows.isEmpty() || dataRows.get(0).split(",").length != 4) {
            throw new IllegalStateException("Data export is not one vertex per row with 4 columns");
        }
        double csvTMax = 0.0;
        for (String row : dataRows) {
            String[] cells = row.split(",");
            csvTMax = Math.max(csvTMax, Double.parseDouble(cells[3]));
        }
        if (!(table[6][0] >= csvTMax - 1e-6)) {
            throw new IllegalStateException("maxop(T) is below the vertex T maximum");
        }

        model.result().create("pg1", "PlotGroup3D");
        model.result("pg1").create("surf1", "Surface");
        model.result("pg1").feature("surf1").set("expr", "T");
        model.result("pg1").run();
        model.result().export().create("img1", "Image");
        model.result().export("img1").set("plotgroup", "pg1");
        model.result().export("img1").set("filename", png);
        model.result().export("img1").run();
        byte[] head = Files.readAllBytes(Path.of(png));
        if (head.length < 8 || (head[0] & 0xFF) != 0x89 || head[1] != 'P' || head[2] != 'N') {
            throw new IllegalStateException("image export did not write a PNG");
        }
    }

    /** The ShapeProperty entry exposes per-interface element-order codes. */
    static void shapeOrderProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        twoBlocks(model);
        model.component("comp1").physics().create("solid", "SolidMechanics", "geom1");
        model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
        model.component("comp1").physics().create("emw", "ElectromagneticWaves", "geom1");

        String[] solid = model.component("comp1")
                                 .physics("solid")
                                 .prop("ShapeProperty")
                                 .getAllowedPropertyValues("order_displacement");
        String[] heat = model.component("comp1")
                                .physics("ht")
                                .prop("ShapeProperty")
                                .getAllowedPropertyValues("order_temperature");
        String[] emw = model.component("comp1")
                               .physics("emw")
                               .prop("ShapeProperty")
                               .getAllowedPropertyValues("order_electricfield");

        if (!Arrays.asList(solid).contains("2s")) {
            throw new IllegalStateException("no serendipity code for solid: " + Arrays.toString(solid));
        }
        if (!Arrays.asList(emw).contains("2t2")) {
            throw new IllegalStateException("no curl code for emw: " + Arrays.toString(emw));
        }
        if (!Arrays.asList(heat).contains("2")) {
            throw new IllegalStateException("no quadratic code for heat: " + Arrays.toString(heat));
        }

        model.component("comp1").physics("solid").prop("ShapeProperty").set("order_displacement", "2s");
        String readBack =
                model.component("comp1").physics("solid").prop("ShapeProperty").getString("order_displacement");
        if (!"2s".equals(readBack)) {
            throw new IllegalStateException("order_displacement read back as " + readBack);
        }
    }

    /**
     * A 2D axisymmetric model: the topology is 2D, but an integral is only revolved when the
     * coupling operator says so.
     *
     * <p>A rectangle r in [0, 0.1], z in [0, 0.5] carries a uniform Joule density of
     * sigma (V0/L)^2 = 239.92 W/m^3 from 1 mV over 0.5 m. The drawn area is 0.05 m^2, the revolved
     * volume is pi r^2 L = 0.015708 m^3, the lateral edge is 0.5 m long and the revolved lateral
     * area is 2 pi r L = 0.314159 m^2. A plain Integration reproduces the drawn measures, so it
     * reports 11.996 W instead of the 3.7687 W the solver actually dissipates; the same operator
     * with axisym="on" reproduces every revolved measure. Average also honors axisym: with it
     * on, the mean of r is the volume-weighted 2r/3 instead of the drawn-plane r/2.
     */
    static void axisymmetricProbe(String tag, String csv) throws Exception {
        final double r = 0.1;
        final double len = 0.5;
        final double sigma = 5.998e7;
        final double v0 = 1e-3;
        final double planeArea = r * len;
        final double volume = Math.PI * r * r * len;
        final double wallArea = 2 * Math.PI * r * len;
        final double power = sigma * Math.pow(v0 / len, 2) * volume;

        Model model = ModelUtil.create(tag);
        model.param().set("V0", "1[mV]", "applied voltage");
        model.param().set("L_rod", "0.5[m]", "rod length");
        model.param().set("a_rod", "0.1[m]", "rod radius");
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 2);
        model.component("comp1").geom("geom1").axisymmetric(true);
        if (!model.component("comp1").geom("geom1").isAxisymmetric()) {
            throw new IllegalStateException("axisymmetric(true) did not stick");
        }
        model.component("comp1").geom("geom1").create("r1", "Rectangle");
        model.component("comp1").geom("geom1").feature("r1").set("size", new String[] {"a_rod", "L_rod"});
        model.component("comp1").geom("geom1").feature("r1").set("pos", new String[] {"0", "0"});
        model.component("comp1").geom("geom1").run();
        expectDomains("axisymmetric rod", 1, model);

        SelectionFeature bottom = edgeBox(model, "bottom", "-1", "1", "-1e-6[m]", "1e-6[m]");
        SelectionFeature top = edgeBox(model, "top", "-1", "1", "L_rod-1e-6[m]", "L_rod+1e-6[m]");
        SelectionFeature wall = edgeBox(model, "wall", "a_rod-1e-6[m]", "a_rod+1e-6[m]", "-1", "1");
        expect("ground edge", 1, bottom.entities());
        expect("live edge", 1, top.entities());
        expect("lateral edge", 1, wall.entities());

        model.component("comp1").material().create("mat1", "Common");
        model.component("comp1").material("mat1").propertyGroup("def").set(
                "electricconductivity", new String[][] {{"5.998e7[S/m]"}});
        model.component("comp1").material("mat1").propertyGroup("def").set("relpermittivity", new String[][] {{"1"}});
        model.component("comp1").material("mat1").propertyGroup("def").set(
                "thermalconductivity", new String[][] {{"400[W/(m*K)]"}});

        model.component("comp1").physics().create("ec", "ConductiveMedia", "geom1");
        model.component("comp1").physics("ec").create("term1", "Terminal", 1);
        model.component("comp1").physics("ec").feature("term1").selection().named("top");
        model.component("comp1").physics("ec").feature("term1").set("TerminalType", "Voltage");
        model.component("comp1").physics("ec").feature("term1").set("V0", "V0");
        model.component("comp1").physics("ec").create("gnd1", "Ground", 1);
        model.component("comp1").physics("ec").feature("gnd1").selection().named("bottom");

        model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
        model.component("comp1").physics("ht").create("temp1", "TemperatureBoundary", 1);
        model.component("comp1").physics("ht").feature("temp1").selection().named("bottom");
        model.component("comp1").physics("ht").feature("temp1").set("T0", "293.15[K]");
        model.component("comp1").physics("ht").create("hf1", "HeatFluxBoundary", 1);
        model.component("comp1").physics("ht").feature("hf1").selection().named("wall");
        model.component("comp1").physics("ht").feature("hf1").set("HeatFluxType", "ConvectiveHeatFlux");
        model.component("comp1").physics("ht").feature("hf1").set("h", "10[W/(m^2*K)]");
        model.component("comp1").physics("ht").feature("hf1").set("Text", "293.15[K]");

        model.component("comp1").multiphysics().create("emh1", "ElectromagneticHeating");
        model.component("comp1").multiphysics("emh1").set("EMHeat_physics", "ec");
        model.component("comp1").multiphysics("emh1").set("Heat_physics", "ht");

        model.component("comp1").cpl().create("int_plane", "Integration");
        model.component("comp1").cpl("int_plane").selection().set(new int[] {1});
        model.component("comp1").cpl().create("int_rev", "Integration");
        model.component("comp1").cpl("int_rev").selection().set(new int[] {1});
        model.component("comp1").cpl("int_rev").set("axisym", "on");
        model.component("comp1").cpl().create("int_rev_wall", "Integration");
        model.component("comp1").cpl("int_rev_wall").selection().named("wall");
        model.component("comp1").cpl("int_rev_wall").set("axisym", "on");
        model.component("comp1").cpl().create("ave_plane", "Average");
        model.component("comp1").cpl("ave_plane").selection().set(new int[] {1});
        model.component("comp1").cpl().create("ave_rev", "Average");
        model.component("comp1").cpl("ave_rev").selection().set(new int[] {1});
        model.component("comp1").cpl("ave_rev").set("axisym", "on");

        if (!"on".equals(model.component("comp1").cpl("int_rev").getString("axisym"))) {
            throw new IllegalStateException("int_rev did not keep axisym=on");
        }
        System.out.println("AXISYM_AVERAGE_READBACK=" + model.component("comp1").cpl("ave_rev").getString("axisym"));

        model.component("comp1").mesh().create("mesh1");
        model.component("comp1").mesh("mesh1").autoMeshSize(3);
        model.component("comp1").mesh("mesh1").run();
        model.study().create("std1");
        model.study("std1").create("stat", "Stationary");
        model.study("std1").run();

        String[] exprs = {"int_plane(1)",
                "int_plane(ec.Qrh)",
                "int_plane(r)",
                "int_rev(1)",
                "int_rev(ec.Qrh)",
                "int_rev(r)",
                "int_rev_wall(1)",
                "ave_plane(r)",
                "ave_rev(r)"};
        model.result().numerical().create("gev1", "EvalGlobal");
        model.result().numerical("gev1").set("data", "dset1");
        model.result().numerical("gev1").set("expr", exprs);
        model.result().numerical("gev1").run();
        double[][] t = model.result().numerical("gev1").getReal();
        System.out.println(String.format(java.util.Locale.ROOT,
                "AXISYM plane=%.6g/%s rev=%.6g/%s wall=%.6g",
                t[0][0],
                Double.toString(t[1][0]),
                t[3][0],
                Double.toString(t[4][0]),
                t[6][0]));

        expectClose("drawn area", t[0][0], planeArea, 1e-9);
        expectClose("revolved volume", t[3][0], volume, 1e-9);
        expectClose("drawn lateral length", t[6][0], wallArea, 1e-9);
        expectClose("revolved Joule power", t[4][0], power, 1e-6);
        expectClose("drawn r integral", t[2][0], 0.5 * r * planeArea, 1e-9);
        expectClose("revolved r integral", t[5][0], 2.0 / 3.0 * r * volume, 1e-9);
        System.out.println(
                String.format(java.util.Locale.ROOT, "AXISYM_AVERAGE plane_r=%.6g rev_r=%.6g", t[7][0], t[8][0]));
        expectClose("drawn r average", t[7][0], 0.5 * r, 1e-9);
        expectClose("revolved r average", t[8][0], 2.0 / 3.0 * r, 1e-9);

        // A 2D export carries two coordinates, and in an axisymmetric model they are named r,z.
        model.result().export().create("data1", "Data");
        model.result().export("data1").set("data", "dset1");
        model.result().export("data1").set("expr", new String[] {"T"});
        model.result().export("data1").set("filename", csv);
        model.result().export("data1").run();
        List<String> lines = Files.readAllLines(Path.of(csv));
        String header =
                lines.stream()
                        .filter(line -> line.toLowerCase().startsWith("% r,"))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("axisymmetric Data header is not r,z: " + lines));
        if (header.split(",").length != 3) {
            throw new IllegalStateException("2D export is not r,z,T: " + header);
        }
        double xMax = Double.NEGATIVE_INFINITY;
        double yMax = Double.NEGATIVE_INFINITY;
        int rows = 0;
        for (String line : lines) {
            if (line.startsWith("%") || line.isBlank()) {
                continue;
            }
            String[] cells = line.split(",");
            xMax = Math.max(xMax, Double.parseDouble(cells[0]));
            yMax = Math.max(yMax, Double.parseDouble(cells[1]));
            rows++;
        }
        if (rows == 0) {
            throw new IllegalStateException("axisymmetric export wrote no rows");
        }
        expectClose("x column is the radius", xMax, r, 1e-9);
        expectClose("y column is the axis", yMax, len, 1e-9);

        // Axisymmetry is in the weak form, not only in the results: a source-heated half plane
        // with a fixed wall temperature gives a quarter rather than a half of q''' R^2 / k.
        Model radial = ModelUtil.create(tag + "_radial");
        radial.component().create("comp1", true);
        radial.component("comp1").geom().create("geom1", 2);
        radial.component("comp1").geom("geom1").axisymmetric(true);
        radial.component("comp1").geom("geom1").create("r1", "Rectangle");
        radial.component("comp1").geom("geom1").feature("r1").set("size", new String[] {"0.1", "0.5"});
        radial.component("comp1").geom("geom1").feature("r1").set("pos", new String[] {"0", "0"});
        radial.component("comp1").geom("geom1").run();
        SelectionFeature rWall = edgeBox(radial, "wall", "0.1-1e-6[m]", "0.1+1e-6[m]", "-1", "1");
        SelectionFeature rBottom = edgeBox(radial, "bottom", "-1", "1", "-1e-6[m]", "1e-6[m]");
        SelectionFeature rTop = edgeBox(radial, "top", "-1", "1", "0.5-1e-6[m]", "0.5+1e-6[m]");
        radial.component("comp1").material().create("mat1", "Common");
        radial.component("comp1").material("mat1").propertyGroup("def").set(
                "electricconductivity", new String[][] {{"5.998e7[S/m]"}});
        radial.component("comp1").material("mat1").propertyGroup("def").set("relpermittivity", new String[][] {{"1"}});
        radial.component("comp1").material("mat1").propertyGroup("def").set(
                "thermalconductivity", new String[][] {{"400[W/(m*K)]"}});
        radial.component("comp1").physics().create("ec", "ConductiveMedia", "geom1");
        radial.component("comp1").physics("ec").create("term1", "Terminal", 1);
        radial.component("comp1").physics("ec").feature("term1").selection().named("top");
        radial.component("comp1").physics("ec").feature("term1").set("TerminalType", "Voltage");
        radial.component("comp1").physics("ec").feature("term1").set("V0", "1[V]");
        radial.component("comp1").physics("ec").create("gnd1", "Ground", 1);
        radial.component("comp1").physics("ec").feature("gnd1").selection().named("bottom");
        radial.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
        radial.component("comp1").physics("ht").create("temp1", "TemperatureBoundary", 1);
        radial.component("comp1").physics("ht").feature("temp1").selection().named("wall");
        radial.component("comp1").physics("ht").feature("temp1").set("T0", "293.15[K]");
        radial.component("comp1").multiphysics().create("emh1", "ElectromagneticHeating");
        radial.component("comp1").multiphysics("emh1").set("EMHeat_physics", "ec");
        radial.component("comp1").multiphysics("emh1").set("Heat_physics", "ht");
        radial.component("comp1").cpl().create("maxop1", "Maximum");
        radial.component("comp1").cpl("maxop1").selection().set(new int[] {1});
        radial.component("comp1").mesh().create("mesh1");
        radial.component("comp1").mesh("mesh1").autoMeshSize(3);
        radial.component("comp1").mesh("mesh1").run();
        radial.study().create("std1");
        radial.study("std1").create("stat", "Stationary");
        radial.study("std1").run();
        radial.result().numerical().create("gev1", "EvalGlobal");
        radial.result().numerical("gev1").set("data", "dset1");
        radial.result().numerical("gev1").set("expr", new String[] {"maxop1(T)"});
        radial.result().numerical("gev1").run();
        double rise = radial.result().numerical("gev1").getReal()[0][0] - 293.15;
        double expectedRise = sigma * Math.pow(1.0 / len, 2) * r * r / (4 * 400);
        System.out.println(
                String.format(java.util.Locale.ROOT, "AXISYM_RISE axis=%.6g expected=%.6g", rise, expectedRise));
        expectClose("revolved heat equation", rise, expectedRise, 1e-3 * expectedRise);
        ModelUtil.remove(tag + "_radial");
    }

    /** A 2D edge band: x in [xmin, xmax], y in [ymin, ymax], condition inside. */
    static SelectionFeature edgeBox(Model model, String tag, String xmin, String xmax, String ymin, String ymax) {
        SelectionFeature sel = model.component("comp1").selection().create(tag, "Box");
        sel.set("entitydim", "1");
        sel.set("xmin", xmin);
        sel.set("xmax", xmax);
        sel.set("ymin", ymin);
        sel.set("ymax", ymax);
        sel.set("condition", "inside");
        return sel;
    }

    /** Two unit blocks at x = 0 and x = 2. */
    static void twoBlocks(Model model) {
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 3);
        model.component("comp1").geom("geom1").create("blk1", "Block");
        model.component("comp1").geom("geom1").feature("blk1").set("size", new double[] {1, 1, 1});
        model.component("comp1").geom("geom1").create("blk2", "Block");
        model.component("comp1").geom("geom1").feature("blk2").set("pos", new double[] {2, 0, 0});
        model.component("comp1").geom("geom1").feature("blk2").set("size", new double[] {1, 1, 1});
        model.component("comp1").geom("geom1").run();
    }
}

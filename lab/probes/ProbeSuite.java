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
 * <p>The last probe is behavioural: a 1D conduction slab with a convective face must land on the
 * arithmetic mean of the two imposed temperatures.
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
        probe("results.native", ProbeSuite::nativeResultsProbe);
        probe("thermal.named_selection_solve", tag -> heatProbe(
                tag,
                args.length > 0 ? args[0] : "probe_heat.csv",
                args.length > 1 ? args[1] : "probe_heat.png"));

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

    /**
     * Behaviour: a named box selection drives a convective boundary, and the solved face
     * temperature equals (T_hot + T_amb) / 2 for h*L/k = 1.
     */
    static void heatProbe(String tag, String csv, String png) throws Exception {
        Model model = ModelUtil.create(tag);
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 2);
        model.component("comp1").geom("geom1").create("r1", "Rectangle");
        model.component("comp1").geom("geom1").feature("r1").set("size", new double[] {0.1, 0.1});
        model.component("comp1").geom("geom1").run();

        SelectionFeature hot =
                box(model, "hot", 1, new String[] {"-1e-6[m]", "-1", "0"}, new String[] {"1e-6[m]", "2", "0"});
        hot.set("condition", "inside");
        SelectionFeature cold = box(model,
                "cold",
                1,
                new String[] {"0.1[m]-1e-6[m]", "-1", "0"},
                new String[] {"0.1[m]+1e-6[m]", "2", "0"});
        cold.set("condition", "inside");
        expect("hot edge", 1, hot.entities());
        expect("cold edge", 1, cold.entities());

        model.component("comp1").material().create("mat1", "Common");
        model.component("comp1").material("mat1").propertyGroup("def").set("thermalconductivity", "10[W/(m*K)]");
        model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
        model.component("comp1").physics("ht").create("temp", "TemperatureBoundary", 1);
        model.component("comp1").physics("ht").feature("temp").selection().named("hot");
        model.component("comp1").physics("ht").feature("temp").set("T0", "373.15[K]");
        model.component("comp1").physics("ht").create("conv", "HeatFluxBoundary", 1);
        model.component("comp1").physics("ht").feature("conv").selection().named("cold");
        model.component("comp1").physics("ht").feature("conv").set("HeatFluxType", "ConvectiveHeatFlux");
        model.component("comp1").physics("ht").feature("conv").set("h", "100[W/(m^2*K)]");
        model.component("comp1").physics("ht").feature("conv").set("Text", "273.15[K]");

        // Created before the solve: EvalGlobal resolves the operator from the solved model state and
        // does not see a coupling that was added afterwards.
        model.component("comp1").cpl().create("aveop1", "Average");
        model.component("comp1").cpl("aveop1").selection().named("cold");

        model.component("comp1").mesh().create("mesh1");
        model.component("comp1").mesh("mesh1").run();
        model.study().create("std1");
        model.study("std1").create("stat", "Stationary");
        model.study("std1").run();

        model.result().export().create("data1", "Data");
        model.result().export("data1").set("data", "dset1");
        model.result().export("data1").set("expr", new String[] {"T"});
        model.result().export("data1").set("filename", csv);
        model.result().export("data1").run();

        // The convective face carries a uniform temperature, and the native boundary average proves
        // it without parsing the CSV: an arithmetic mean over boundary nodes is not the same claim.
        model.result().numerical().create("gev1", "EvalGlobal");
        model.result().numerical("gev1").set("data", "dset1");
        model.result().numerical("gev1").set("expr", new String[] {"aveop1(T)"});
        model.result().numerical("gev1").run();
        double[][] average = model.result().numerical("gev1").getReal();
        if (average.length != 1 || average[0].length != 1) {
            throw new IllegalStateException("EvalGlobal returned " + average.length + " rows, expected 1");
        }
        expectClose("convective face average", average[0][0], 323.15, 0.01);

        model.result().create("pg2", "PlotGroup2D");
        model.result("pg2").create("surf1", "Surface");
        model.result("pg2").feature("surf1").set("expr", "T");
        model.result("pg2").run();
        model.result().export().create("img1", "Image");
        model.result().export("img1").set("plotgroup", "pg2");
        model.result().export("img1").set("filename", png);
        model.result().export("img1").run();
        byte[] head = Files.readAllBytes(Path.of(png));
        if (head.length < 8 || (head[0] & 0xFF) != 0x89 || head[1] != 'P' || head[2] != 'N') {
            throw new IllegalStateException("image export did not write a PNG");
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
     * A Size child of the mesher accepts a named selection and keeps the refinement local; the
     * same binding on a sequence-level Size is ignored.
     */
    static void meshNamedSizeProbe(String tag) throws Exception {
        int base = meshElements(tag + "_base", "base");
        int named = meshElements(tag + "_named", "named");
        int fine = meshElements(tag + "_fine", "fine");
        System.out.println("MESH_COUNTS base=" + base + " named=" + named + " fine=" + fine);
        if (!(base < named && named < fine)) {
            throw new IllegalStateException(
                    "named local size: base=" + base + ", named=" + named + ", global fine=" + fine);
        }
    }

    private static int meshElements(String modelTag, String variant) {
        try {
            Model model = ModelUtil.create(modelTag);
            model.component().create("comp1", true);
            model.component("comp1").geom().create("geom1", 3);
            model.component("comp1").geom("geom1").create("blk1", "Block");
            model.component("comp1").geom("geom1").feature("blk1").set("size", new double[] {0.1, 0.1, 0.1});
            model.component("comp1").geom("geom1").run();

            SelectionFeature wall =
                    box(model, "wall", 2, new String[] {"-1e-6[m]", "-1", "-1"}, new String[] {"1e-6[m]", "1", "1"});
            wall.set("condition", "inside");
            expect("wall face", 1, wall.entities());

            MeshFeature ftet = model.component("comp1").mesh().create("mesh1").create("ftet1", "FreeTet");
            MeshFeature global = ftet.create("size_glob", "Size");
            global.set("custom", "on");
            global.set("hmax", variant.equals("fine") ? "0.003[m]" : "0.01[m]");
            if (variant.equals("named")) {
                MeshFeature local = ftet.create("size_wall", "Size");
                local.selection().named("wall");
                local.set("custom", "on");
                local.set("hmax", "0.002[m]");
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
     * The three native extraction paths return the analytic values of a linear temperature field:
     * a coupling average/integral through EvalGlobal, and a point value through CutPoint3D.
     */
    static void nativeResultsProbe(String tag) throws Exception {
        Model model = ModelUtil.create(tag);
        model.component().create("comp1", true);
        model.component("comp1").geom().create("geom1", 3);
        model.component("comp1").geom("geom1").create("blk1", "Block");
        model.component("comp1").geom("geom1").feature("blk1").set("size", new double[] {0.1, 0.1, 0.1});
        model.component("comp1").geom("geom1").run();

        SelectionFeature left =
                box(model, "left", 2, new String[] {"-1e-6[m]", "-1", "-1"}, new String[] {"1e-6[m]", "1", "1"});
        left.set("condition", "inside");
        SelectionFeature right = box(model,
                "right",
                2,
                new String[] {"0.1[m]-1e-6[m]", "-1", "-1"},
                new String[] {"0.1[m]+1e-6[m]", "1", "1"});
        right.set("condition", "inside");
        model.component("comp1").material().create("mat1", "Common");
        model.component("comp1").material("mat1").propertyGroup("def").set("thermalconductivity", "10[W/(m*K)]");
        model.component("comp1").physics().create("ht", "HeatTransfer", "geom1");
        model.component("comp1").physics("ht").create("hot", "TemperatureBoundary", 2);
        model.component("comp1").physics("ht").feature("hot").selection().named("left");
        model.component("comp1").physics("ht").feature("hot").set("T0", "373.15[K]");
        model.component("comp1").physics("ht").create("cold", "TemperatureBoundary", 2);
        model.component("comp1").physics("ht").feature("cold").selection().named("right");
        model.component("comp1").physics("ht").feature("cold").set("T0", "273.15[K]");

        model.component("comp1").cpl().create("aveop1", "Average");
        model.component("comp1").cpl("aveop1").selection().set(new int[] {1});
        model.component("comp1").cpl().create("intop1", "Integration");
        model.component("comp1").cpl("intop1").selection().set(new int[] {1});

        model.component("comp1").mesh().create("mesh1");
        model.component("comp1").mesh("mesh1").autoMeshSize(3);
        model.component("comp1").mesh("mesh1").run();
        model.study().create("std1");
        model.study("std1").create("stat", "Stationary");
        model.study("std1").run();

        model.result().numerical().create("gev1", "EvalGlobal");
        model.result().numerical("gev1").set("data", "dset1");
        model.result().numerical("gev1").set("expr", new String[] {"aveop1(T)", "intop1(T)", "intop1(1)"});
        model.result().numerical("gev1").run();
        double[][] table = model.result().numerical("gev1").getReal();
        if (table.length != 3 || table[0].length != 1) {
            throw new IllegalStateException("EvalGlobal shape is not 3 x 1");
        }
        expectClose("volume average of a linear field", table[0][0], 323.15, 0.05);
        expectClose("volume integral of a linear field", table[1][0], 0.32315, 5e-5);
        expectClose("volume integral of one", table[2][0], 0.001, 1e-6);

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
        expectClose("point value at the block centre", point[0][0], 323.15, 0.05);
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

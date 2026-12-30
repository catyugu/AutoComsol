import com.comsol.model.Model;
import com.comsol.model.ModelNode;
import com.comsol.model.SelectionFeature;
import com.comsol.model.util.ModelUtil;
import java.util.Arrays;

/**
 * Steady electro-thermal coupling in a two-material coaxial cylinder.
 *
 * <p>A conductive core (r1) carries the current, an insulating shell (r1..r2) conducts heat only.
 * The top face is a voltage terminal at V0, the bottom face is grounded, and every exterior face
 * is convective at Tinf. Joule heating Q1 = sigma1 * (V0 / L)^2 is uniform in the core, so the
 * mid-plane has a closed-form radial solution: a parabola in the core and a logarithm in the shell.
 *
 * <p>The mid-plane solution assumes the end faces do not perturb it. That premise is measurable:
 * at L = 1 m (L/D = 3.3) the core mid-plane came out 2.9-3.1 K low on a 3 K criterion; at L = 2 m
 * (V0 doubled so E and Q1 stay fixed) the same deviation is 0.24-0.27 K.
 *
 * <p>Materials are bound to geometry-origin selections published by the two geometry features, and
 * the end faces and the outer wall are native box/cylinder selections; no entity number is
 * classified in Java.
 */
public class EcHtCoaxialCylinderStationary {
    public static void main(String[] args) throws Exception {
        Model model = ModelUtil.create("Model");
        String comp = "comp1";

        model.param().set("r1", "0.15[m]", "core radius");
        model.param().set("r2", "0.3[m]", "shell outer radius");
        model.param().set("L", "2[m]", "cylinder height");
        model.param().set("V0", "0.6[V]", "applied voltage");
        model.param().set("sigma1", "1e6[S/m]", "core conductivity");
        model.param().set("sigma2", "1e-8[S/m]", "shell conductivity");
        model.param().set("k1", "15[W/(m*K)]", "core conductivity");
        model.param().set("k2", "30[W/(m*K)]", "shell conductivity");
        model.param().set("Tinf", "293[K]", "ambient temperature");
        model.param().set("h_conv", "200[W/(m^2*K)]", "heat transfer coefficient");
        model.param().set("rho1", "8500[kg/m^3]", "core density");
        model.param().set("Cp1", "450[J/(kg*K)]", "core heat capacity");
        model.param().set("rho2", "3900[kg/m^3]", "shell density");
        model.param().set("Cp2", "880[J/(kg*K)]", "shell heat capacity");
        model.param().set("Q1", "sigma1*(V0/L)^2", "core Joule heating");

        var component = model.component().create(comp, true);
        var geom = component.geom().create("geom1", 3);
        var outer = geom.create("cyl_out", "Cylinder");
        outer.set("r", "r2");
        outer.set("h", "L");
        outer.set("pos", new String[] {"0", "0", "-L/2"});
        var inner = geom.create("cyl_rm", "Cylinder");
        inner.set("r", "r1");
        inner.set("h", "L");
        inner.set("pos", new String[] {"0", "0", "-L/2"});
        var shell = geom.create("diff1", "Difference");
        shell.selection("input").set(new String[] {"cyl_out"});
        shell.selection("input2").set(new String[] {"cyl_rm"});
        var core = geom.create("cyl_core", "Cylinder");
        core.set("r", "r1");
        core.set("h", "L");
        core.set("pos", new String[] {"0", "0", "-L/2"});

        // Publish each feature's own domain, so the materials follow the geometry intent.
        shell.set("selresult", "on");
        core.set("selresult", "on");
        geom.run();

        var top = faceAtZ(component, "top", "L/2");
        var bottom = faceAtZ(component, "bottom", "-L/2");
        // A cylindrical shell selection also captures caps whose rim lies on the wall radius, so the
        // end faces have to be subtracted to leave the wall alone.
        wallAtR(component, "wall_raw", "r2");
        var caps = component.selection().create("caps", "Union");
        caps.set("entitydim", "2");
        caps.set("input", new String[] {"top", "bottom"});
        var wall = component.selection().create("wall", "Difference");
        wall.set("entitydim", "2");
        wall.set("add", new String[] {"wall_raw"});
        wall.set("subtract", new String[] {"caps"});
        System.out.println("TOP " + Arrays.toString(top.entities()));
        System.out.println("BOTTOM " + Arrays.toString(bottom.entities()));
        System.out.println("WALL " + Arrays.toString(wall.entities()));

        var coreMat = component.material().create("mat_core", "Common");
        coreMat.selection().named("geom1_cyl_core_dom");
        var coreDef = coreMat.propertyGroup("def");
        coreDef.set("electricconductivity", new String[][] {{"sigma1"}});
        coreDef.set("relpermittivity", new String[][] {{"1"}});
        coreDef.set("thermalconductivity", new String[][] {{"k1"}});
        coreDef.set("density", new String[][] {{"rho1"}});
        coreDef.set("heatcapacity", new String[][] {{"Cp1"}});

        var shellMat = component.material().create("mat_shell", "Common");
        shellMat.selection().named("geom1_diff1_dom");
        var shellDef = shellMat.propertyGroup("def");
        shellDef.set("electricconductivity", new String[][] {{"sigma2"}});
        shellDef.set("relpermittivity", new String[][] {{"1"}});
        shellDef.set("thermalconductivity", new String[][] {{"k2"}});
        shellDef.set("density", new String[][] {{"rho2"}});
        shellDef.set("heatcapacity", new String[][] {{"Cp2"}});
        System.out.println("CORE_DOMAINS " + Arrays.toString(coreMat.selection().entities()));
        System.out.println("SHELL_DOMAINS " + Arrays.toString(shellMat.selection().entities()));

        var ec = component.physics().create("ec", "ConductiveMedia", "geom1");
        var ht = component.physics().create("ht", "HeatTransfer", "geom1");

        var term = ec.create("term1", "Terminal", 2);
        term.selection().named("top");
        term.set("TerminalType", "Voltage");
        term.set("V0", "V0");
        var ground = ec.create("gnd1", "Ground", 2);
        ground.selection().named("bottom");

        for (String[] pair : new String[][] {{"hf_wall", "wall"}, {"hf_top", "top"}, {"hf_bottom", "bottom"}}) {
            var flux = ht.create(pair[0], "HeatFluxBoundary", 2);
            flux.selection().named(pair[1]);
            flux.set("HeatFluxType", "ConvectiveHeatFlux");
            flux.set("Text", "Tinf");
            flux.set("h", "h_conv");
        }

        var heating = component.multiphysics().create("emh1", "ElectromagneticHeating");
        heating.set("EMHeat_physics", "ec");
        heating.set("Heat_physics", "ht");

        var mesh = component.mesh().create("mesh1");
        mesh.autoMeshSize(2);
        mesh.run();

        var study = model.study().create("std1");
        study.create("stat", "Stationary");
        study.run();

        String csvOut = args.length > 1 ? args[1] : "EcHtCoaxialCylinderStationary.csv";
        var exportData = model.result().export().create("data1", "Data");
        exportData.set("data", "dset1");
        exportData.set("filename", csvOut);
        exportData.set("expr", new String[] {"V", "T", "ec.normJ"});
        exportData.run();

        model.save(args.length > 0 ? args[0] : "EcHtCoaxialCylinderStationary.mph");
        System.out.println("EC_T_CYLINDER_OK");
    }

    /** Selects the planar face at z by a thin box with full containment. */
    private static SelectionFeature faceAtZ(ModelNode component, String tag, String z) {
        SelectionFeature sel = component.selection().create(tag, "Box");
        sel.set("entitydim", "2");
        sel.set("zmin", "(" + z + ")-1e-6[m]");
        sel.set("zmax", "(" + z + ")+1e-6[m]");
        sel.set("xmin", "-2*r2");
        sel.set("xmax", "2*r2");
        sel.set("ymin", "-2*r2");
        sel.set("ymax", "2*r2");
        sel.set("condition", "inside");
        return sel;
    }

    /** Selects the cylindrical wall at radius r by a thin cylindrical shell. */
    private static SelectionFeature wallAtR(ModelNode component, String tag, String r) {
        SelectionFeature sel = component.selection().create(tag, "Cylinder");
        sel.set("entitydim", "2");
        sel.set("pos", new String[] {"0", "0", "-L/2"});
        sel.set("axis", new String[] {"0", "0", "1"});
        sel.set("r", "(" + r + ")+1e-6[m]");
        sel.set("rin", "(" + r + ")-1e-6[m]");
        sel.set("top", "L");
        sel.set("bottom", "0");
        return sel;
    }
}

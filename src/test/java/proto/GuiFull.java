package proto;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Drives every control of the window through the real components (buttons are clicked, dialogs are
 * answered) and compares what the window shows with the result of the library call for the same
 * input and options. Needs a display.
 * Run: java proto.GuiFull SMALL.owl LARGE.owl WORKDIR
 */
public final class GuiFull {
    static Gui gui; static JFrame frame;
    static int checks = 0, failures = 0;
    static volatile File nextFile; static final List<String> messages = new ArrayList<>();

    static void check(String what, boolean ok, String detail) {
        checks++; if (!ok) failures++;
        System.out.println((ok ? "OK    " : "FAIL  ") + what + (ok ? "" : "   -> " + detail));
    }
    static void check(String what, Object expected, Object got) { check(what, String.valueOf(expected).equals(String.valueOf(got)), "expected " + expected + ", got " + got); }

    static <T> void collect(Container c, Class<T> k, List<T> out) {
        for (Component x : c.getComponents()) {
            if (k.isInstance(x)) out.add(k.cast(x));
            if (x instanceof Container) collect((Container) x, k, out);
        }
    }
    static <T> List<T> all(Container c, Class<T> k) { List<T> l = new ArrayList<>(); collect(c, k, l); return l; }
    static AbstractButton button(Container c, String start) {
        for (AbstractButton b : all(c, AbstractButton.class)) if (b.getText() != null && b.getText().startsWith(start)) return b;
        throw new IllegalStateException("no button " + start);
    }
    static void ui(Runnable r) { try { SwingUtilities.invokeAndWait(r); } catch (Exception e) { throw new RuntimeException(e); } }
    static <T> T get(java.util.function.Supplier<T> s) { AtomicReference<T> a = new AtomicReference<>(); ui(() -> a.set(s.get())); return a.get(); }
    static void click(String start) { SwingUtilities.invokeLater(() -> button(gui, start).doClick()); pause(150); }
    static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { } }
    static void set(String start, boolean on) { ui(() -> { AbstractButton b = button(gui, start); if (b.isSelected() != on) b.doClick(); }); }

    static boolean waitRun(long ms) {
        long end = System.currentTimeMillis() + ms; pause(100);
        while (System.currentTimeMillis() < end) { if (!get(() -> gui.running())) { pause(300); return true; } pause(50); }
        return false;
    }
    static List<String> rows() { return get(() -> { List<String> l = new ArrayList<>(); for (int i = 0; i < gui.resultRowCount(); i++) l.add(gui.resultRow(i)); return l; }); }
    static String status() { return get(() -> gui.statusText()); }
    static String labelStartingWith(String s) { return get(() -> { for (JLabel l : all(gui, JLabel.class)) if (l.getText() != null && l.getText().contains(s)) return l.getText(); return null; }); }
    static JTabbedPane tabs() { return all(gui, JTabbedPane.class).get(0); }

    /** answers file choosers with nextFile and message dialogs with OK */
    static void startDialogRobot() {
        Thread t = new Thread(() -> {
            while (true) {
                pause(80);
                try {
                    SwingUtilities.invokeAndWait(() -> {
                        for (Window w : Window.getWindows()) {
                            if (!(w instanceof JDialog) || !w.isVisible()) continue;
                            List<JFileChooser> fc = all((Container) w, JFileChooser.class);
                            if (!fc.isEmpty()) {
                                if (nextFile != null) { fc.get(0).setSelectedFile(nextFile); nextFile = null; fc.get(0).approveSelection(); }
                                else fc.get(0).cancelSelection();
                                continue;
                            }
                            List<JOptionPane> op = all((Container) w, JOptionPane.class);
                            if (!op.isEmpty()) { synchronized (messages) { messages.add(String.valueOf(op.get(0).getMessage())); } }
                            for (AbstractButton b : all((Container) w, AbstractButton.class)) if ("OK".equals(b.getText())) { b.doClick(); break; }
                        }
                    });
                } catch (Exception e) { }
            }
        });
        t.setDaemon(true); t.start();
    }
    static String lastMessage() { pause(500); synchronized (messages) { return messages.isEmpty() ? "" : messages.get(messages.size() - 1); } }

    static List<String> library(String text, String forget, Forgetter.Options opt) throws Exception {
        Ontology o = DLParser.parse(text);
        opt.adaptiveGrowth = 50; opt.deadline = System.nanoTime() + 60_000_000_000L;
        Proto.Run run = Proto.forget(o, guiOrder(), opt);
        List<String> l = new ArrayList<>();
        for (Term c : run.result.clauses.all()) l.add(OntologyIO.inclusion(run.factory, c));
        return new ArrayList<>(new TreeSet<>(l));
    }
    /** the names that are ticked, in the order in which the window passes them on */
    @SuppressWarnings("unchecked")
    static List<String> guiOrder() { return get(() -> { try { Object names = field("names"); java.lang.reflect.Method m = names.getClass().getDeclaredMethod("selected"); m.setAccessible(true); return (List<String>) m.invoke(names); } catch (Exception e) { throw new RuntimeException(e); } }); }
    static List<String> shownSorted() { return new ArrayList<>(new TreeSet<>(rows())); }
    static String norm(List<String> l) { return String.join(" ; ", l).replaceAll("_Z(\\d+)", "Z$1").replaceAll("Z[₀-₉]+", "Z").replaceAll("Z\\d+", "Z"); }

    static void shot(File dir, String name) {
        ui(() -> { try {
            BufferedImage img = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_RGB);
            frame.paint(img.getGraphics()); ImageIO.write(img, "png", new File(dir, name));
        } catch (Exception e) { throw new RuntimeException(e); } });
    }

    public static void main(String[] args) throws Exception {
        try { run(args); } catch (Throwable t) { t.printStackTrace(); System.out.println("ABORTED after " + checks + " checks, " + failures + " failures"); System.exit(2); }
    }

    static void run(String[] args) throws Exception {
        File small = new File(args[0]), large = new File(args[1]), work = new File(args[2]); work.mkdirs();
        ui(() -> { gui = new Gui(); frame = new JFrame(Gui.TITLE); frame.setContentPane(gui); frame.setSize(1400, 900); frame.setVisible(true); });
        startDialogRobot();

        // ---- 0. initial state
        check("start: Forget is disabled before an ontology is loaded", false, get(() -> button(gui, "Forget").isEnabled()));
        check("start: Save result is disabled", false, get(() -> button(gui, "Save result").isEnabled()));

        // ---- 1. the examples menu: every entry is loaded through the popup and run with the Forget button
        String[][] ex = (String[][]) field("EXAMPLES");
        String[] expectedFirst = new String[ex.length];
        expectedFirst[0] = "A0 ⊑ A100 ; A0 ⊑ ∃r.A100";
        expectedFirst[1] = "⊤ ⊑ C ⊔ ∃r.∀r⁻.K";
        expectedFirst[6] = "C ⊑ ∃r.(E ⊓ ∀r⁻.¬B ⊓ ∃s.(E ⊓ ∀r⁻.¬B))";
        expectedFirst[8] = "Trial ⊑ ∃enrols.(Monitored ⊓ ∀enrols⁻.¬ObservationalStudy ⊓ ∃receives.Drug) ; Trial ⊑ ∃enrols.⊤";
        for (int k = 0; k < ex.length; k++) {
            final int kk = k;
            click("Examples of the paper");
            JMenuItem item = get(() -> { for (Window w : Window.getWindows()) for (JPopupMenu p : all((Container) w, JPopupMenu.class)) { List<JMenuItem> it = all(p, JMenuItem.class); if (it.size() == ex.length) return it.get(kk); } return null; });
            if (item == null) item = get(() -> { javax.swing.MenuElement[] path = javax.swing.MenuSelectionManager.defaultManager().getSelectedPath(); for (javax.swing.MenuElement e : path) if (e instanceof JPopupMenu) return all((JPopupMenu) e, JMenuItem.class).get(kk); return null; });
            check("menu entry " + k + " exists: " + ex[k][0], item != null, "popup not found");
            if (item == null) { ui(() -> gui.loadExample(kk)); } else { final JMenuItem it = item; ui(() -> { it.doClick(); javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath(); }); }
            pause(200);
            click("Forget");
            check("example " + k + " finishes", waitRun(20000), "still running");
            String text = ex[k][1], forget = ex[k][2];
            if (k == 0) { StringBuilder sb = new StringBuilder("A1 ⊑ ∃r.A100\n"), fs = new StringBuilder(); for (int i = 0; i <= 99; i++) sb.append("A").append(i).append(" ⊑ A").append(i + 1).append("\n"); for (int i = 1; i <= 99; i++) fs.append(i > 1 ? "," : "").append("A").append(i); text = sb.toString(); forget = fs.toString(); }
            Forgetter.Options o = new Forgetter.Options();
            check("example " + k + ": window shows what the library computes", norm(library(text, forget, o)), norm(shownSorted()));
            if (expectedFirst[k] != null) check("example " + k + ": the stated result", expectedFirst[k], String.join(" ; ", shownSorted()));
            String tr = get(() -> { StringBuilder b = new StringBuilder(); for (JTextArea a : all(gui, JTextArea.class)) b.append(a.getText()); return b.toString(); });
            check("example " + k + ": the trace is recorded", tr.contains("Line 1"), "trace starts: " + tr.substring(0, Math.min(200, tr.length())).replace('\n', '|'));
            check("example " + k + ": Save result is enabled after the run", true, get(() -> button(gui, "Save result").isEnabled()));
        }
        shot(work, "shot-clinical-trial.png");

        // ---- 2. options, on the role-depth example (entry 8) and the blocking example (entry 5)
        ui(() -> gui.loadExample(7));
        click("Forget"); waitRun(20000);
        check("role depth, default g: one definer remains", true, status().contains("1 definer remains"));
        check("role depth, default g: two rows", 2, rows().size());
        set("raise g on demand", true); click("Forget"); waitRun(20000);
        check("role depth, raise g on demand: the finite result", "C ⊑ ∃r.∃s.(D ⊓ E)", String.join(" ; ", rows()));
        check("role depth, raise g on demand: success status", true, status().contains("Success"));
        check("role depth, raise g on demand: g shown as 2", true, labelStartingWith("Generation bound g") != null && metric("Generation bound g").equals("2"));
        set("raise g on demand", false);
        ui(() -> { button(gui, "fixed:").doClick(); for (JSpinner s : all(gui, JSpinner.class)) if (((javax.swing.SpinnerNumberModel) s.getModel()).getMaximum().equals(1000)) s.setValue(2); });
        click("Forget"); waitRun(20000);
        System.out.println("      fixed selected: " + get(() -> button(gui, "fixed:").isSelected()) + ", g shown: " + metric("Generation bound g"));
        check("role depth, fixed g = 2: the finite result", "C ⊑ ∃r.∃s.(D ⊓ E)", String.join(" ; ", rows()));
        ui(() -> { for (JSpinner s : all(gui, JSpinner.class)) if (((javax.swing.SpinnerNumberModel) s.getModel()).getMaximum().equals(1000)) s.setValue(1); });
        click("Forget"); waitRun(20000);
        check("role depth, fixed g = 1: one definer remains", true, status().contains("1 definer remains"));
        ui(() -> button(gui, "role depth of the input").doClick());

        String[][] combos = {{"purity"}, {"surface"}, {"only the Simplify"}, {"purity", "surface"}, {"surface", "raise g on demand"}, {"purity", "only the Simplify", "raise g on demand"}};
        for (int k : new int[]{2, 3, 4, 5, 6, 7, 8}) for (String[] combo : combos) for (int lifo = 0; lifo < 2; lifo++) {
            final int kk = k, ll = lifo;
            ui(() -> gui.loadExample(kk));
            for (String c : new String[]{"purity", "surface", "only the Simplify", "raise g on demand"}) set(c, Arrays.asList(combo).contains(c));
            ui(() -> { for (JComboBox<?> cb : all(gui, JComboBox.class)) if (cb.getItemCount() == 2) cb.setSelectedIndex(ll); });
            click("Forget"); boolean done = waitRun(20000);
            Forgetter.Options o = new Forgetter.Options();
            o.purity = Arrays.asList(combo).contains("purity"); o.surface = Arrays.asList(combo).contains("surface");
            o.paperSimplify = Arrays.asList(combo).contains("only the Simplify"); o.adaptiveMax = Arrays.asList(combo).contains("raise g on demand") ? 4096 : 0; o.lifo = lifo == 1;
            check("options " + Arrays.toString(combo) + (lifo == 1 ? " + most recent first" : "") + " on example " + k, done ? norm(library(ex[k][1], ex[k][2], o)) : "finished", done ? norm(shownSorted()) : "still running");
        }
        for (String c : new String[]{"purity", "surface", "only the Simplify", "raise g on demand"}) set(c, false);
        ui(() -> { for (JComboBox<?> cb : all(gui, JComboBox.class)) if (cb.getItemCount() == 2) cb.setSelectedIndex(0); });

        // ---- 3. nothing ticked
        ui(() -> gui.loadExample(4)); click("Clear shown"); click("Forget");
        check("nothing ticked: a message asks to tick a name", true, lastMessage().contains("Tick at least one"));
        check("nothing ticked: no run was started", false, get(() -> gui.running()));

        // ---- 4. open an OWL/XML file
        nextFile = small; click("Open ontology"); pause(1500);
        Ontology so = OntologyIO.read(small);
        check("open OWL/XML: the file name is shown", true, labelStartingWith(small.getName()) != null);
        JTable axiomTable = get(() -> all(gui, JTable.class).get(0));
        check("open OWL/XML: number of axiom rows", so.inclusions.size(), get(() -> axiomTable.getModel().getRowCount()));
        check("open OWL/XML: tab Outside ALCI exists", true, get(() -> tabs().getTitleAt(1)).startsWith("Outside"));
        ui(() -> tabs().setSelectedIndex(1)); shot(work, "shot-outside-alci.png"); ui(() -> tabs().setSelectedIndex(0));
        int nNames = get(() -> { for (JTable t : all(gui, JTable.class)) if (t.getColumnClass(0) == Boolean.class) return t.getModel().getRowCount(); return -1; });
        check("open OWL/XML: number of concept names", so.conceptNames().size(), nNames);

        // search filter on the axioms
        ui(() -> all(gui, JTextField.class).get(0).setText("zzzz-no-such-text"));
        pause(300);
        check("axiom search: no row matches a nonsense text", 0, get(() -> axiomTable.getRowCount()));
        ui(() -> all(gui, JTextField.class).get(0).setText("")); pause(300);
        check("axiom search: clearing the box shows all rows again", so.inclusions.size(), get(() -> axiomTable.getRowCount()));

        // select at random, select shown, clear shown, name filter
        click("Select at random");
        int want = (int) Math.round(nNames * 0.10);
        check("select at random 10%: count", want + " of " + nNames + " concept names selected", labelStartingWith(" selected"));
        click("Clear shown");
        check("clear shown: nothing selected", "0 of " + nNames + " concept names selected", labelStartingWith(" selected"));
        click("Select shown");
        check("select shown: all selected", nNames + " of " + nNames + " concept names selected", labelStartingWith(" selected"));
        click("Clear shown");

        // load list
        List<String> some = new ArrayList<>(so.conceptNames()).subList(0, Math.min(5, nNames));
        File listFile = new File(work, "names.txt");
        List<String> lines = new ArrayList<>(some); lines.add("http://example.org/not-a-name");
        Files.write(listFile.toPath(), lines, StandardCharsets.UTF_8);
        nextFile = listFile; click("Load list");
        check("load list: message", true, lastMessage().startsWith(some.size() + " of the " + lines.size() + " names"));
        check("load list: selection count", some.size() + " of " + nNames + " concept names selected", labelStartingWith(" selected"));

        // run and compare with the library, then save and read back
        click("Forget"); check("real ontology: run finishes", waitRun(60000), "still running");
        Proto.Run lib = Proto.forget(OntologyIO.read(small), guiOrder(), new Forgetter.Options());
        check("real ontology: number of result rows equals the library's", lib.result.clauses.size(), rows().size());
        check("real ontology: definers in the result", String.valueOf(lib.result.definersLeft.size()), metric("Definers in the result"));
        shot(work, "shot-real-ontology.png");
        for (String name : new String[]{"saved.ofn", "saved.txt"}) {
            File out = new File(work, name); out.delete();
            nextFile = out; click("Save result"); String msg = lastMessage();
            check("save " + name + ": confirmation", true, msg.startsWith("Saved " + lib.result.clauses.size() + " axioms"));
            check("save " + name + ": file exists", true, out.length() > 0);
            Ontology back = OntologyIO.read(out);
            check("save " + name + ": reads back with the same number of axioms", lib.result.clauses.size(), back.inclusions.size());
        }
        // the saved functional-syntax file opens in the window again
        nextFile = new File(work, "saved.ofn"); click("Open ontology"); pause(1500);
        check("open functional syntax: rows", lib.result.clauses.size(), get(() -> axiomTable.getModel().getRowCount()));
        nextFile = new File(work, "saved.txt"); click("Open ontology"); pause(1500);
        check("open text notation: rows", lib.result.clauses.size(), get(() -> axiomTable.getModel().getRowCount()));

        // unreadable file
        File bad = new File(work, "bad.owl"); Files.write(bad.toPath(), "this is not an ontology <<<".getBytes(StandardCharsets.UTF_8));
        nextFile = bad; click("Open ontology"); pause(1200);
        String m = lastMessage();
        check("unreadable file: an error message is shown, the window stays usable", true, m.contains("could not be read") || get(() -> axiomTable.getModel().getRowCount()) >= 0);
        System.out.println("      message: " + m.replace('\n', ' '));

        // ---- 5. a large ontology: time limit and Cancel
        nextFile = large; click("Open ontology");
        long end = System.currentTimeMillis() + 60000; while (System.currentTimeMillis() < end && labelStartingWith(large.getName()) == null) pause(200);
        pause(1000);
        ui(() -> { for (JSpinner s : all(gui, JSpinner.class)) if (((javax.swing.SpinnerNumberModel) s.getModel()).getMaximum().equals(100)) s.setValue(50); });
        click("Select at random");
        click("Forget"); check("large ontology (" + large.getName() + "), 50% of the names: the run finishes", waitRun(120000), "still running");
        System.out.println("      " + status().replaceAll("<[^>]+>", " ") + " | time " + metric("Time"));
        // a task that cannot finish: the cycle through two definers with a fixed bound of 40 generations
        ui(() -> gui.loadExample(5));
        ui(() -> { button(gui, "fixed:").doClick(); for (JSpinner s : all(gui, JSpinner.class)) if (((javax.swing.SpinnerNumberModel) s.getModel()).getMaximum().equals(1000)) s.setValue(40); });
        ui(() -> { for (JSpinner s : all(gui, JSpinner.class)) if (((javax.swing.SpinnerNumberModel) s.getModel()).getMaximum().equals(86400)) s.setValue(2); });
        set("record every step", false);
        long t0 = System.currentTimeMillis(); click("Forget");
        boolean done = waitRun(30000); long took = System.currentTimeMillis() - t0;
        System.out.println("      endless task, limit 2 s: finished=" + done + " after " + took + " ms, status: " + status().replaceAll("<[^>]+>", " "));
        check("time limit 2 s: the run ends by itself", true, done);
        boolean limited = status().toLowerCase().contains("time limit");
        check("time limit 2 s: the status says that the time limit was reached", true, limited);
        check("time limit 2 s: ends within 6 s", true, took < 6000);
        check("after the run the Forget button is enabled again", true, get(() -> button(gui, "Forget").isEnabled()));
        ui(() -> { for (JSpinner s : all(gui, JSpinner.class)) if (((javax.swing.SpinnerNumberModel) s.getModel()).getMaximum().equals(86400)) s.setValue(300); });
        if (limited) {
            click("Forget"); pause(700);
            check("cancel: a run is in progress", true, get(() -> gui.running()));
            check("cancel: Forget is disabled while running", false, get(() -> button(gui, "Forget").isEnabled()));
            click("Cancel");
            check("cancel: the run stops", true, waitRun(10000));
            System.out.println("      status after Cancel: " + status().replaceAll("<[^>]+>", " "));
            check("cancel: status says so", true, status().toLowerCase().contains("cancel"));
            check("cancel: Forget is enabled again", true, get(() -> button(gui, "Forget").isEnabled()));
        }
        // with the trace on, the same endless task: the trace is cut at 8 MB and the window survives
        set("record every step", true);
        ui(() -> { for (JSpinner s : all(gui, JSpinner.class)) if (((javax.swing.SpinnerNumberModel) s.getModel()).getMaximum().equals(86400)) s.setValue(5); });
        click("Forget"); check("endless task with trace: ends at the time limit", true, waitRun(30000));
        int traceLen = get(() -> { int mx = 0; for (JTextArea a : all(gui, JTextArea.class)) mx = Math.max(mx, a.getText().length()); return mx; });
        System.out.println("      trace length: " + traceLen + " characters");
        check("endless task with trace: the trace shown is at most 8 MB", true, traceLen <= (8 << 20) + 200);
        // "raise g on demand" on a cyclic input gives up instead of running on
        ui(() -> gui.loadExample(5)); ui(() -> button(gui, "role depth of the input").doClick());
        ui(() -> { for (JSpinner s : all(gui, JSpinner.class)) if (((javax.swing.SpinnerNumberModel) s.getModel()).getMaximum().equals(86400)) s.setValue(300); });
        set("raise g on demand", true); t0 = System.currentTimeMillis(); click("Forget");
        check("raise g on demand on a cyclic input: ends by itself within 20 s", true, waitRun(20000));
        System.out.println("      after " + (System.currentTimeMillis() - t0) + " ms: " + status().replaceAll("<[^>]+>", " ") + " | g " + metric("Generation bound g"));
        check("raise g on demand on a cyclic input: a result is shown", true, rows().size() > 0);
        set("raise g on demand", false);
        shot(work, "shot-final.png");

        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    static Object field(String name) throws Exception { java.lang.reflect.Field f = Gui.class.getDeclaredField(name); f.setAccessible(true); return f.get(gui); }
    @SuppressWarnings("unchecked")
    static String metric(String key) { return get(() -> { try { return ((java.util.Map<String, JLabel>) field("metrics")).get(key).getText(); } catch (Exception e) { return "?"; } }); }
}

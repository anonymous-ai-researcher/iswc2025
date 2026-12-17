package proto;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;

/**
 * The window of Proto: open an ontology, tick the concept names to forget, run Algorithm 1, look at
 * the result and save it. Uses only Swing, which is part of every Java runtime, so the same
 * proto.jar runs on Windows, macOS and Linux.
 */
public final class Gui extends JPanel {
    private static final long serialVersionUID = 1L;
    static final String TITLE = "Proto: signature-based modules by concept forgetting (ALCI)";

    public static void launch() {
        SwingUtilities.invokeLater(() -> {
            try {
                String laf = UIManager.getSystemLookAndFeelClassName();
                if (laf.contains("Metal") || laf.contains("GTK")) {
                    for (UIManager.LookAndFeelInfo i : UIManager.getInstalledLookAndFeels()) if (i.getName().equals("Nimbus")) laf = i.getClassName();
                }
                UIManager.setLookAndFeel(laf);
            } catch (Exception e) { /* the default look is kept */ }
            JFrame frame = new JFrame(TITLE);
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setContentPane(new Gui());
            frame.setSize(1400, 860);
            frame.setMinimumSize(new Dimension(1000, 640));
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        });
    }

    // ---------------------------------------------------------------- state

    private Ontology onto;
    private Map<String, String> labels = new HashMap<>();
    private Proto.Run lastRun;
    private SwingWorker<Proto.Run, int[]> worker;
    private AtomicBoolean cancel;
    private long started;
    private volatile String currentName = "";
    private final Font mathFont;

    // ---------------------------------------------------------------- widgets

    private final JLabel fileLabel = new JLabel("No ontology loaded. Open a file or choose an example.");
    private final JLabel countsLabel = new JLabel(" ");
    private final RowsModel axiomRows = new RowsModel("Concept inclusion");
    private final RowsModel droppedRows = new RowsModel("Reason", "Axioms");
    private final RowsModel resultRows = new RowsModel("Concept inclusion of the result");
    private final JTextArea traceArea = new JTextArea();
    private final JTabbedPane tabs = new JTabbedPane();
    private final JTextField search = new JTextField();
    private final List<TableRowSorter<RowsModel>> rowSorters = new ArrayList<>();

    private final NamesModel names = new NamesModel();
    private final JTextField nameFilter = new JTextField();
    private TableRowSorter<NamesModel> nameSorter;
    private final JLabel selectedLabel = new JLabel("0 of 0 selected");
    private final JSpinner percent = new JSpinner(new SpinnerNumberModel(10, 1, 100, 1));
    private final JSpinner seed = new JSpinner(new SpinnerNumberModel(1, 0, 1_000_000, 1));

    private final JRadioButton gDefault = new JRadioButton("role depth of the input (default)", true);
    private final JRadioButton gFixed = new JRadioButton("fixed:");
    private final JSpinner gValue = new JSpinner(new SpinnerNumberModel(2, 1, 1000, 1));
    private final JComboBox<String> order = new JComboBox<>(new String[]{"in the order of introduction (default)", "most recent first"});
    private final JCheckBox purity = new JCheckBox("purity check (Section 5.2 of the paper)");
    private final JCheckBox surface = new JCheckBox("surface ∀R.Y (extension, not in the paper)");
    private final JCheckBox adaptive = new JCheckBox("raise g on demand (correct for every g, Theorem 1)");
    private final JCheckBox taut = new JCheckBox("only the Simplify rules of the paper");
    private final JCheckBox recordTrace = new JCheckBox("record every step (tab Trace)");
    private final JSpinner timeLimit = new JSpinner(new SpinnerNumberModel(300, 0, 86400, 10));
    private final JButton forgetButton = new JButton("Forget");
    private final JButton cancelButton = new JButton("Cancel");
    private final JButton saveButton = new JButton("Save result…");
    private final JLabel[] steps = new JLabel[4];
    private final JProgressBar bar = new JProgressBar(0, 1000);
    private final JLabel currentLabel = new JLabel(" ");
    private final JLabel status = new JLabel(" ");
    private final Map<String, JLabel> metrics = new LinkedHashMap<>();
    private final Timer clock;

    private static final String[] STEP_TEXT = {
            "1  Clausify and simplify", "2  Eliminate the selected names", "3  Eliminate the definers", "4  Result"};

    public Gui() {
        super(new BorderLayout(8, 8));
        setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        mathFont = loadFont();
        add(header(), BorderLayout.NORTH);
        JSplitPane right = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, namesPane(), runPane());
        right.setResizeWeight(1.0);
        right.setBorder(null);
        JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, axiomsPane(), right);
        main.setResizeWeight(0.7);
        main.setBorder(null);
        add(main, BorderLayout.CENTER);
        clock = new Timer(200, e -> tick());
        setLoaded(false);
    }

    private Font loadFont() {
        try (InputStream in = Gui.class.getResourceAsStream("/proto/DejaVuSans.ttf")) {
            if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(13f);
        } catch (Exception e) { /* fall through */ }
        return new Font(Font.SANS_SERIF, Font.PLAIN, 13);
    }

    // ---------------------------------------------------------------- layout

    private JPanel header() {
        JPanel p = new JPanel(new BorderLayout(10, 2));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton open = new JButton("Open ontology…");
        open.addActionListener(e -> chooseOntology());
        JButton examples = new JButton("Examples of the paper ▾");
        examples.addActionListener(e -> examplesMenu().show(examples, 0, examples.getHeight()));
        buttons.add(open); buttons.add(examples);
        p.add(buttons, BorderLayout.WEST);
        JPanel text = new JPanel(new GridLayout(2, 1));
        fileLabel.setFont(fileLabel.getFont().deriveFont(Font.BOLD));
        text.add(fileLabel); text.add(countsLabel);
        p.add(text, BorderLayout.CENTER);
        return p;
    }

    private JTable table(RowsModel model) {
        JTable t = new JTable(model);
        t.setFont(mathFont);
        t.setRowHeight(24);
        t.setFillsViewportHeight(true);
        TableRowSorter<RowsModel> s = new TableRowSorter<>(model);
        t.setRowSorter(s);
        rowSorters.add(s);
        return t;
    }

    private JPanel axiomsPane() {
        JPanel p = new JPanel(new BorderLayout(4, 6));
        p.setBorder(BorderFactory.createTitledBorder("Ontology"));
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.add(new JLabel("Search:"), BorderLayout.WEST);
        top.add(search, BorderLayout.CENTER);
        p.add(top, BorderLayout.NORTH);
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabs.addTab("Axioms", new JScrollPane(table(axiomRows)));
        JTable dropped = table(droppedRows);
        tabs.addTab("Outside ALCI", new JScrollPane(dropped));
        tabs.addTab("Result", new JScrollPane(table(resultRows)));
        traceArea.setEditable(false);
        traceArea.setFont(mathFont);
        tabs.addTab("Trace", new JScrollPane(traceArea));
        p.add(tabs, BorderLayout.CENTER);
        p.setPreferredSize(new Dimension(560, 600));
        p.setMinimumSize(new Dimension(320, 300));
        onChange(search, () -> {
            String q = search.getText().trim();
            RowFilter<RowsModel, Integer> f = q.isEmpty() ? null : RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(q));
            for (TableRowSorter<RowsModel> s : rowSorters) s.setRowFilter(f);
        });
        return p;
    }

    private JPanel namesPane() {
        JPanel p = new JPanel(new BorderLayout(4, 6));
        p.setBorder(BorderFactory.createTitledBorder("Concept names to forget"));
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.add(new JLabel("Filter:"), BorderLayout.WEST);
        top.add(nameFilter, BorderLayout.CENTER);
        p.add(top, BorderLayout.NORTH);
        JTable t = new JTable(names);
        t.setFont(mathFont);
        t.setRowHeight(24);
        t.setFillsViewportHeight(true);
        t.getColumnModel().getColumn(0).setMaxWidth(40);
        t.getColumnModel().getColumn(2).setMaxWidth(80);
        t.removeColumn(t.getColumnModel().getColumn(3));       // the full name is kept for filtering only
        nameSorter = new TableRowSorter<>(names);
        t.setRowSorter(nameSorter);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        onChange(nameFilter, () -> {
            String q = nameFilter.getText().trim();
            nameSorter.setRowFilter(q.isEmpty() ? null : RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(q), 1, 3));
        });
        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton all = new JButton("Select shown"), none = new JButton("Clear shown"), load = new JButton("Load list…");
        all.addActionListener(e -> setShown(true));
        none.addActionListener(e -> setShown(false));
        load.addActionListener(e -> loadNameList());
        row1.add(all); row1.add(none);
        JPanel row1b = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row1b.add(load); row1b.add(new JLabel("one name per line"));
        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton random = new JButton("Select at random");
        random.addActionListener(e -> selectRandom());
        row2.add(random); row2.add(percent); row2.add(new JLabel("%"));
        JPanel row2b = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        ((JSpinner.DefaultEditor) seed.getEditor()).getTextField().setColumns(6);
        row2b.add(new JLabel("seed of the random choice:")); row2b.add(seed);
        JPanel row3 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row3.add(selectedLabel);
        bottom.add(row1); bottom.add(row1b); bottom.add(row2); bottom.add(row2b); bottom.add(row3);
        p.add(bottom, BorderLayout.SOUTH);
        names.onToggle = this::updateSelected;
        p.setPreferredSize(new Dimension(330, 600));
        p.setMinimumSize(new Dimension(300, 300));
        return p;
    }

    private JPanel runPane() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));

        JPanel run = new JPanel(new GridBagLayout());
        run.setBorder(BorderFactory.createTitledBorder("Run"));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.gridy = 0; c.anchor = GridBagConstraints.WEST; c.insets = new Insets(2, 4, 2, 4); c.gridwidth = 2;
        run.add(new JLabel("Generation bound g:"), c);
        ButtonGroup bg = new ButtonGroup(); bg.add(gDefault); bg.add(gFixed);
        c.gridy++; run.add(gDefault, c);
        JPanel fixed = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0)); fixed.add(gFixed); fixed.add(gValue);
        c.gridy++; run.add(fixed, c);
        c.gridy++; run.add(new JLabel("Definers are processed:"), c);
        c.gridy++; run.add(order, c);
        c.gridy++; run.add(purity, c);
        c.gridy++; run.add(surface, c);
        c.gridy++; run.add(adaptive, c);
        c.gridy++; run.add(taut, c);
        c.gridy++; run.add(recordTrace, c);
        JPanel limit = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        limit.add(new JLabel("Time limit:")); limit.add(timeLimit); limit.add(new JLabel("s (0: none)"));
        c.gridy++; run.add(limit, c);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        forgetButton.setFont(forgetButton.getFont().deriveFont(Font.BOLD));
        forgetButton.addActionListener(e -> startRun());
        cancelButton.addActionListener(e -> { if (cancel != null) cancel.set(true); });
        buttons.add(forgetButton); buttons.add(cancelButton);
        c.gridy++; c.weightx = 1; run.add(buttons, c);
        p.add(left(run));

        JPanel progress = new JPanel();
        progress.setLayout(new BoxLayout(progress, BoxLayout.Y_AXIS));
        progress.setBorder(BorderFactory.createTitledBorder("Progress"));
        for (int i = 0; i < 4; i++) { steps[i] = new JLabel(STEP_TEXT[i]); steps[i].setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 4)); progress.add(left(steps[i])); }
        bar.setStringPainted(true);
        progress.add(Box.createVerticalStrut(4));
        progress.add(left(bar));
        progress.add(left(currentLabel));
        p.add(left(progress));

        JPanel outcome = new JPanel(new BorderLayout(4, 6));
        outcome.setBorder(BorderFactory.createTitledBorder("Outcome"));
        status.setFont(status.getFont().deriveFont(Font.BOLD));
        outcome.add(status, BorderLayout.NORTH);
        JPanel grid = new JPanel(new GridLayout(0, 2, 8, 2));
        for (String m : new String[]{"Names forgotten", "Generation bound g", "Definers introduced", "Definers eliminated",
                "Blocked by the test Blocked", "Blocked by the generation bound", "Definers in the result",
                "Steps with ∃R.X and ∃R.¬X", "Clauses: input, result", "Symbols: input, result",
                "Role depth: input, result", "Inverse restrictions in the result", "Time"}) {
            JLabel v = new JLabel("–");
            v.setFont(mathFont);
            metrics.put(m, v);
            JLabel k = new JLabel(m + ":");
            k.setFont(mathFont);
            grid.add(k); grid.add(v);
        }
        outcome.add(grid, BorderLayout.CENTER);
        JPanel save = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        saveButton.addActionListener(e -> saveResult());
        save.add(saveButton);
        outcome.add(save, BorderLayout.SOUTH);
        p.add(left(outcome));
        p.add(Box.createVerticalGlue());
        JPanel wrap = new JPanel(new BorderLayout());
        JScrollPane sp = new JScrollPane(p, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        sp.setBorder(null);
        wrap.add(sp, BorderLayout.CENTER);
        wrap.setPreferredSize(new Dimension(500, 600));
        wrap.setMinimumSize(new Dimension(440, 300));
        return wrap;
    }

    private static <T extends javax.swing.JComponent> T left(T c) { c.setAlignmentX(Component.LEFT_ALIGNMENT); return c; }

    private static void onChange(JTextField f, Runnable r) {
        f.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { r.run(); }
            public void removeUpdate(DocumentEvent e) { r.run(); }
            public void changedUpdate(DocumentEvent e) { r.run(); }
        });
    }

    // ---------------------------------------------------------------- examples

    private static final String[][] EXAMPLES = {
            {"Example 1 (Section 1): a chain of 101 concept names", null, null},
            {"Section 1: the result needs an inverse role", "C ⊔ ∃r.A\nK ⊔ ∀r.¬A", "A"},
            {"Example 2 (Section 4): normalization", "B ⊑ ∃r.(A ⊓ ∀s.A)", "A"},
            {"Example 3 (Section 5): the combination rule", "B ⊔ A\nC ⊔ ∃r.A\nE ⊔ ¬A\nK ⊔ ∀w.¬A\nF ⊔ ∃u.¬A", "A"},
            {"Section 5.2: blocking", "B ⊔ A\n¬A ⊔ ∃r.A", "A"},
            {"Section 5.2: a cycle through two definers", "B ⊔ A\n¬A ⊔ ∃r.A ⊔ ∃s.A", "A"},
            {"Appendix B: a complete run", "C ⊑ ∃r.(A ⊓ ∃s.A)\nA ⊑ E\nB ⊑ ∀r.¬A", "A"},
            {"Role depth: g = 1 keeps a definer, raising g on demand does not", "C ⊑ ∃r.B\nB ⊑ ∃s.(A ⊓ D)\nA ⊑ E", "A,B"},
            {"Blinding a clinical trial: forget Treated", "Trial ⊑ ∃enrols.Treated\nTrial ⊑ ∃enrols.¬Treated\nTreated ⊑ Monitored\nTreated ⊑ ∃receives.Drug\nObservationalStudy ⊑ ∀enrols.¬Treated", "Treated"},
    };

    private JPopupMenu examplesMenu() {
        JPopupMenu m = new JPopupMenu();
        for (int i = 0; i < EXAMPLES.length; i++) {
            final int k = i;
            JMenuItem item = new JMenuItem(EXAMPLES[i][0]);
            item.addActionListener(e -> loadExample(k));
            m.add(item);
        }
        return m;
    }

    /** Loads a built-in example of the paper and ticks the names that the paper forgets. */
    public void loadExample(int k) {
        String text = EXAMPLES[k][1], forget = EXAMPLES[k][2];
        if (k == 0) {
            StringBuilder sb = new StringBuilder("A1 ⊑ ∃r.A100\n"), fs = new StringBuilder();
            for (int i = 0; i <= 99; i++) sb.append("A").append(i).append(" ⊑ A").append(i + 1).append("\n");
            for (int i = 1; i <= 99; i++) fs.append(i > 1 ? "," : "").append("A").append(i);
            text = sb.toString(); forget = fs.toString();
        }
        setOntology(DLParser.parse(text), EXAMPLES[k][0]);
        Set<String> f = new HashSet<>(java.util.Arrays.asList(forget.split(",")));
        names.select(f);
        recordTrace.setSelected(true);
    }

    // ---------------------------------------------------------------- loading

    private JFileChooser chooser;

    private JFileChooser chooser() {
        if (chooser == null) chooser = new JFileChooser(new File("."));
        return chooser;
    }

    private void chooseOntology() {
        if (chooser().showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = chooser().getSelectedFile();
        fileLabel.setText("Reading " + f.getName() + " …");
        new SwingWorker<Ontology, Void>() {
            @Override protected Ontology doInBackground() throws Exception { return OntologyIO.read(f); }
            @Override protected void done() {
                try { setOntology(get(), f.getName()); }
                catch (Exception e) {
                    fileLabel.setText("No ontology loaded.");
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(Gui.this, "The file could not be read:\n" + t.getMessage(), "Open ontology", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** Shows an ontology in the window. */
    public void setOntology(Ontology o, String title) {
        onto = o;
        lastRun = null;
        // short names for display: the part of an IRI after # or the last /, unless two names would look the same
        Set<String> all = new java.util.LinkedHashSet<>(o.conceptNames());
        Set<String> roles = o.roleNames();
        labels = new HashMap<>();
        Map<String, Integer> seen = new HashMap<>();
        for (String n : all) seen.merge(shortForm(n), 1, Integer::sum);
        for (String n : all) labels.put(n, seen.get(shortForm(n)) == 1 ? shortForm(n) : n);
        Map<String, Integer> seenRoles = new HashMap<>();
        for (String n : roles) seenRoles.merge(shortForm(n), 1, Integer::sum);
        for (String n : roles) if (!labels.containsKey(n)) labels.put(n, seenRoles.get(shortForm(n)) == 1 ? shortForm(n) : n);

        Function<String, String> lab = this::label;
        List<String[]> rows = new ArrayList<>();
        Map<String, Integer> uses = new HashMap<>();
        for (Raw[] ci : o.inclusions) {
            rows.add(new String[]{ci[0].show(lab) + " ⊑ " + ci[1].show(lab)});
            Set<String> cs = new HashSet<>(), rs = new HashSet<>();
            ci[0].collect(cs, rs); ci[1].collect(cs, rs);
            for (String c : cs) uses.merge(c, 1, Integer::sum);
        }
        axiomRows.setRows(rows);
        List<String[]> dropped = new ArrayList<>();
        for (Map.Entry<String, Integer> e : o.dropped.entrySet()) dropped.add(new String[]{e.getKey(), String.valueOf(e.getValue())});
        droppedRows.setRows(dropped);
        resultRows.setRows(new ArrayList<>());
        traceArea.setText("");
        List<Object[]> nameRows = new ArrayList<>();
        for (String n : all) nameRows.add(new Object[]{Boolean.FALSE, label(n), uses.getOrDefault(n, 0), n});
        names.setRows(nameRows);
        tabs.setTitleAt(0, "Axioms (" + rows.size() + ")");
        tabs.setTitleAt(1, "Outside ALCI (" + o.droppedTotal() + ")");
        tabs.setTitleAt(2, "Result");
        tabs.setSelectedIndex(0);
        fileLabel.setText(title);
        countsLabel.setText(all.size() + " concept names, " + roles.size() + " role names, " + o.inclusions.size()
                + " concept inclusions, role depth " + o.roleDepth()
                + (o.droppedTotal() > 0 ? ", " + o.droppedTotal() + " axioms outside ALCI were left out" : ""));
        gValue.setValue(Math.max(1, o.roleDepth()));
        resetOutcome();
        setLoaded(true);
        updateSelected();
    }

    private static String shortForm(String iri) {
        int i = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return i >= 0 && i < iri.length() - 1 ? iri.substring(i + 1) : iri;
    }

    private static final String SUBSCRIPTS = "₀₁₂₃₄₅₆₇₈₉";

    /** the name shown for a concept or role name; definers _Z12 are shown as Z with a subscript, as in the paper */
    private String label(String name) {
        if (name.startsWith(TermFactory.DEFINER_PREFIX) && !labels.containsKey(name)) {
            StringBuilder sb = new StringBuilder("Z");
            for (char ch : name.substring(TermFactory.DEFINER_PREFIX.length()).toCharArray())
                sb.append(ch >= '0' && ch <= '9' ? SUBSCRIPTS.charAt(ch - '0') : ch);
            return sb.toString();
        }
        String l = labels.get(name);
        return l == null ? name : l;
    }

    private void setLoaded(boolean on) {
        forgetButton.setEnabled(on);
        cancelButton.setEnabled(false);
        saveButton.setEnabled(false);
    }

    private void updateSelected() {
        selectedLabel.setText(names.selectedCount() + " of " + names.getRowCount() + " concept names selected");
    }

    private void setShown(boolean on) {
        for (int v = 0; v < nameSorter.getViewRowCount(); v++) names.set(nameSorter.convertRowIndexToModel(v), on);
        names.fireTableDataChanged();
        updateSelected();
    }

    private void selectRandom() {
        int n = names.getRowCount();
        int k = (int) Math.round(n * ((Integer) percent.getValue()) / 100.0);
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < n; i++) idx.add(i);
        Collections.shuffle(idx, new Random(((Number) seed.getValue()).longValue()));
        for (int i = 0; i < n; i++) names.set(idx.get(i), i < k);
        names.fireTableDataChanged();
        updateSelected();
    }

    private void loadNameList() {
        if (chooser().showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            Set<String> wanted = new HashSet<>();
            for (String line : Files.readAllLines(chooser().getSelectedFile().toPath(), StandardCharsets.UTF_8)) {
                String s = line.trim();
                if (s.startsWith("<") && s.endsWith(">")) s = s.substring(1, s.length() - 1);
                if (!s.isEmpty()) wanted.add(s);
            }
            int found = names.select(wanted);
            JOptionPane.showMessageDialog(this, found + " of the " + wanted.size() + " names in the file are concept names of the ontology and were selected.");
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "The list could not be read:\n" + e.getMessage(), "Load list", JOptionPane.ERROR_MESSAGE);
        }
    }

    // ---------------------------------------------------------------- running

    private void resetOutcome() {
        status.setText(" ");
        status.setForeground(UIManager.getColor("Label.foreground"));
        for (JLabel v : metrics.values()) v.setText("–");
        for (int i = 0; i < 4; i++) steps[i].setText(STEP_TEXT[i]);
        bar.setValue(0); bar.setString("");
        currentLabel.setText(" ");
    }

    /** Starts Algorithm 1 on the selected names. */
    public void startRun() {
        if (onto == null || worker != null) return;
        final List<String> forget = names.selected();
        if (forget.isEmpty()) { JOptionPane.showMessageDialog(this, "Tick at least one concept name to forget."); return; }
        resetOutcome();
        resultRows.setRows(new ArrayList<>());
        traceArea.setText("");
        final Forgetter.Options opt = new Forgetter.Options();
        opt.generationBound = gFixed.isSelected() ? (Integer) gValue.getValue() : 0;
        opt.lifo = order.getSelectedIndex() == 1;
        opt.purity = purity.isSelected();
        opt.surface = surface.isSelected();
        opt.adaptiveMax = adaptive.isSelected() ? 4096 : 0;
        opt.adaptiveGrowth = 50;    // a later round that only makes the clause set grow is given up
        opt.paperSimplify = taut.isSelected();
        cancel = new AtomicBoolean(false);
        opt.cancel = cancel;
        int limit = (Integer) timeLimit.getValue();
        final boolean[] traceCut = {false};
        final java.io.ByteArrayOutputStream traceBytes = new java.io.ByteArrayOutputStream() {
            static final int LIMIT = 8 << 20;      // the tab Trace shows at most 8 MB
            @Override public synchronized void write(int b) { if (count < LIMIT) super.write(b); else traceCut[0] = true; }
            @Override public synchronized void write(byte[] b, int off, int len) { if (count < LIMIT) super.write(b, off, Math.min(len, LIMIT - count)); else traceCut[0] = true; }
        };
        final boolean trace = recordTrace.isSelected();
        final Ontology input = onto;
        forgetButton.setEnabled(false); cancelButton.setEnabled(true); saveButton.setEnabled(false);
        started = System.nanoTime();
        clock.start();
        worker = new SwingWorker<Proto.Run, int[]>() {
            double seconds;
            @Override protected Proto.Run doInBackground() throws Exception {
                if (trace) opt.trace = new PrintStream(traceBytes, false, "UTF-8");
                opt.listener = (phase, done, total, current) -> { currentName = current == null ? "" : current; publish(new int[]{phase, done, total}); };
                long t0 = System.nanoTime();
                if (limit > 0) opt.deadline = t0 + limit * 1_000_000_000L;
                try { return Proto.forget(input, forget, opt); }
                finally { seconds = (System.nanoTime() - t0) / 1e9; }
            }
            @Override protected void process(List<int[]> chunks) {
                int[] last = chunks.get(chunks.size() - 1);
                showProgress(last[0], last[1], last[2]);
            }
            @Override protected void done() {
                clock.stop();
                worker = null;
                forgetButton.setEnabled(true); cancelButton.setEnabled(false);
                if (trace) traceArea.setText(relabel(new String(traceBytes.toByteArray(), StandardCharsets.UTF_8)) + (traceCut[0] ? "\n[the trace is longer than 8 MB and is cut here; use --trace on the command line for all of it]\n" : ""));
                else traceArea.setText("");
                traceArea.setCaretPosition(0);
                try { finish(get(), seconds); }
                catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    String why = t instanceof Forgetter.Timeout ? "Stopped: the time limit was reached."
                            : t instanceof Forgetter.Cancelled ? "Cancelled."
                            : t instanceof OutOfMemoryError ? "<html>Stopped: out of memory. Start the program<br>with more memory (see the README).</html>"
                            : "<html>Error: " + t + "</html>";
                    status.setText(why);
                    status.setForeground(new Color(0xB3261E));
                    metrics.get("Time").setText(String.format("%.3f s", seconds));
                }
            }
        };
        worker.execute();
    }

    /** definer names in the trace are shown as in the result */
    private String relabel(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(TermFactory.DEFINER_PREFIX) + "[0-9]+").matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(label(m.group())));
        m.appendTail(sb);
        return sb.toString();
    }

    private void tick() {
        if (worker != null) currentLabel.setText(String.format("%.1f s   %s", (System.nanoTime() - started) / 1e9, currentName.isEmpty() ? "" : "eliminating " + label(currentName)));
    }

    private void showProgress(int phase, int done, int total) {
        for (int i = 0; i < 4; i++)
            steps[i].setText((i < phase || phase == 3 ? "✓ " : i == phase ? "▶ " : "   ") + STEP_TEXT[i]);
        if (phase == 1 || phase == 2) {
            bar.setValue(total == 0 ? 0 : (int) (1000L * done / total));
            bar.setString((phase == 1 ? "name " : "definer ") + (done + 1) + " of " + total);
        } else if (phase == 3) { bar.setValue(1000); bar.setString("done"); }
    }

    private void finish(Proto.Run run, double seconds) {
        lastRun = run;
        Forgetter.Result r = run.result;
        TermFactory f = run.factory;
        f.labeler = this::label;
        List<String[]> rows = new ArrayList<>();
        int depth = 0; long inverse = 0;
        for (Term c : r.clauses.all()) {
            rows.add(new String[]{OntologyIO.inclusion(f, c)});
            depth = Math.max(depth, c.depth); inverse += Main.inverseRestrictions(c);
        }
        Collections.sort(rows, (a, b) -> a[0].compareTo(b[0]));
        resultRows.setRows(rows);
        tabs.setTitleAt(2, "Result (" + rows.size() + ")");
        tabs.setSelectedIndex(2);
        showProgress(3, 1, 1);
        if (r.definerFree()) {
            status.setText("<html>Success: the result contains no definer<br>and is a signature-based module.</html>");
            status.setForeground(new Color(0x1B7F3B));
        } else {
            status.setText("<html>Finished with blocking: " + r.definersLeft.size() + " definer" + (r.definersLeft.size() == 1 ? " remains" : "s remain") + "<br>in the result.</html>");
            status.setForeground(new Color(0x9A6700));
        }
        metrics.get("Names forgotten").setText(r.namesEliminated + " of " + names.selectedCount() + " selected");
        metrics.get("Generation bound g").setText(String.valueOf(r.g));
        metrics.get("Definers introduced").setText(r.definersIntroduced + (r.definersFromClausification > 0 ? " (" + r.definersFromClausification + " by clausification)" : ""));
        metrics.get("Definers eliminated").setText(String.valueOf(r.definersEliminated));
        metrics.get("Blocked by the test Blocked").setText(String.valueOf(r.blockedByTest));
        metrics.get("Blocked by the generation bound").setText(String.valueOf(r.blockedByGeneration));
        metrics.get("Definers in the result").setText(String.valueOf(r.definersLeft.size()));
        metrics.get("Steps with ∃R.X and ∃R.¬X").setText(r.mixedSteps + " of " + r.eliminationSteps);
        metrics.get("Clauses: input, result").setText(r.clausesAfterClausification + ", " + r.clauses.size());
        metrics.get("Symbols: input, result").setText(r.symbolsAfterClausification + ", " + r.clauses.symbolCount());
        metrics.get("Role depth: input, result").setText(r.inputRoleDepth + ", " + depth);
        metrics.get("Inverse restrictions in the result").setText(String.valueOf(inverse));
        metrics.get("Time").setText(String.format("%.3f s", seconds));
        saveButton.setEnabled(true);
    }

    private void saveResult() {
        if (lastRun == null) return;
        JFileChooser ch = chooser();
        ch.setSelectedFile(new File("result.ofn"));
        if (ch.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = ch.getSelectedFile();
        try {
            Function<String, String> keep = lastRun.factory.labeler;
            lastRun.factory.labeler = null;       // files carry the full names
            try {
                if (f.getName().endsWith(".txt") || f.getName().endsWith(".dl")) OntologyIO.writeText(lastRun.factory, lastRun.result.clauses, f);
                else OntologyIO.writeFunctional(lastRun.factory, lastRun.result.clauses, onto.iri, f);
            } finally { lastRun.factory.labeler = keep; }
            JOptionPane.showMessageDialog(this, "Saved " + lastRun.result.clauses.size() + " axioms to\n" + f.getAbsolutePath());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "The file could not be written:\n" + e.getMessage(), "Save result", JOptionPane.ERROR_MESSAGE);
        }
    }

    // for tests
    boolean running() { return worker != null; }
    int resultRowCount() { return resultRows.getRowCount(); }
    String statusText() { return status.getText(); }
    String resultRow(int i) { return (String) resultRows.getValueAt(i, 0); }

    // ---------------------------------------------------------------- table models

    static final class RowsModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private final String[] headers;
        private List<String[]> rows = new ArrayList<>();
        RowsModel(String... headers) { this.headers = headers; }
        void setRows(List<String[]> r) { rows = r; fireTableDataChanged(); }
        public int getRowCount() { return rows.size(); }
        public int getColumnCount() { return headers.length; }
        @Override public String getColumnName(int c) { return headers[c]; }
        public Object getValueAt(int r, int c) { return rows.get(r)[c]; }
    }

    static final class NamesModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private List<Object[]> rows = new ArrayList<>();      // selected, label, uses, full name
        Runnable onToggle = () -> { };
        void setRows(List<Object[]> r) { rows = r; fireTableDataChanged(); }
        public int getRowCount() { return rows.size(); }
        public int getColumnCount() { return 4; }
        @Override public String getColumnName(int c) { return new String[]{"", "Concept name", "Axioms", "Full name"}[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : c == 2 ? Integer.class : String.class; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0; }
        public Object getValueAt(int r, int c) { return rows.get(r)[c]; }
        @Override public void setValueAt(Object v, int r, int c) { rows.get(r)[0] = v; fireTableCellUpdated(r, c); onToggle.run(); }
        void set(int r, boolean on) { rows.get(r)[0] = on; }
        int selectedCount() { int n = 0; for (Object[] r : rows) if ((Boolean) r[0]) n++; return n; }
        /** the full names of the selected rows, in the order of the ontology */
        List<String> selected() { List<String> out = new ArrayList<>(); for (Object[] r : rows) if ((Boolean) r[0]) out.add((String) r[3]); return out; }
        int select(Set<String> full) {
            int n = 0;
            for (Object[] r : rows) { boolean on = full.contains(r[3]); r[0] = on; if (on) n++; }
            fireTableDataChanged(); onToggle.run();
            return n;
        }
    }
}

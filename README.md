# Proto: signature-based modules of ALCI ontologies by concept forgetting

This repository contains the implementation of Algorithm 1 of the paper: normalization into
A-reduced form (Section 4), the one-step combination rule (R1) to (R8) (Section 5.1), and the
forgetting procedure with the test Blocked and the generation bound g (Section 5.2). It comes with a
window (GUI), a command line, a batch runner for experiments, and tests that check every example of
the paper.

**Scope of this release.** This release replaces the code that was in this repository before. The
earlier code base shared its code paths between several input and output languages. This release is
restricted strictly to ALCI, the logic of the paper: the input is reduced to its ALCI fragment
(Section 6 below says exactly how), and the output is an ALCI ontology. The program is a single
file, `proto.jar`, and uses nothing outside the Java runtime: no OWL API, no reasoner, no other
library. The same jar runs on Windows, macOS and Linux with Java 8 or later.

## 0. What you need to install

**To run the program (window, command line, `reproduce` script): only a Java runtime, version 8 or
later.** Nothing else: no build tool, no library, no reasoner, no Python, no internet connection.
`proto.jar` is already built and is included.

| What you want to do | What must be installed |
|---|---|
| Open the window, run the examples, run `reproduce.sh` / `reproduce.bat`, use the command line | Java runtime (JRE or JDK) 8 or later |
| Rebuild `proto.jar` from the sources, run `run-tests.sh` / `run-tests.bat` | JDK 9 or later (the `javac` and `jar` commands) |
| Run the batch experiments with `proto.Experiment` | Java 8 or later; 9 GB of free memory for the largest ontologies |
| `scripts/run-full.sh`, `scripts/run-experiments.sh` | Java, and a POSIX shell (Linux, macOS, or WSL / Git Bash on Windows) |
| `scripts/summarize.py` | Python 3.6 or later (standard library only, no package to install) |
| `scripts/compare_tools.py` (comparison with LETHE, validation with HermiT) | Python 3.6 or later, and a jar with LETHE 0.8 and HermiT, which are third-party tools and not part of this repository |
| `GuiFull`, `GuiSmoke` (tests of the window) | JDK 9 or later and a display |
| Build a stand-alone application with `packaging/` | JDK 17 or later (`jpackage`) |

`proto.jar` is compiled to Java 8 bytecode, so every Java from 8 on runs it; it was run with
Java 17 and Java 21 on Linux. Any vendor works (Temurin, Oracle, OpenJDK, Zulu, Corretto).
Memory: the examples need less than 100 MB; for ontologies with thousands of axioms start with
`java -Xmx8g -jar proto.jar`. Disk: 1 MB.

**Check whether Java is installed.** Open a terminal (Windows: press Win+R, type `cmd`, Enter;
macOS: Terminal; Linux: any terminal) and type:

```
java -version
```

If a version number of 1.8 or higher is printed (for example `openjdk version "17.0.9"`), nothing
has to be installed. If the command is not found, install Java:

| System | How to install Java |
|---|---|
| Windows | download the `.msi` installer of Temurin from https://adoptium.net, run it with the default settings, then open a new terminal |
| macOS | download the `.pkg` installer of Temurin from https://adoptium.net and run it; or `brew install --cask temurin` |
| Ubuntu, Debian | `sudo apt install default-jre` (to rebuild or run the tests: `sudo apt install default-jdk`) |
| Fedora, RHEL | `sudo dnf install java-17-openjdk` (to rebuild: `java-17-openjdk-devel`) |

After installing, `java -version` must print a version number. Then continue with Section 1.

## 1. Thirty-second check: reproduce Example 1

You need only Java 8 or later (Section 0). No compilation is needed. Unpack the archive first; do
not run the files from inside the zip.

| System | Command |
|---|---|
| Linux, macOS | `./reproduce.sh` |
| Windows | double-click `reproduce.bat` |
| any | `java -jar proto.jar examples/example-1.dl examples/example-1.forget.txt - --print` |

Example 1 of the paper is the ontology `A0 ⊑ A1, A1 ⊑ A2, ..., A99 ⊑ A100, A1 ⊑ ∃r.A100`
(`examples/example-1.dl`); the names A1 to A99 are forgotten (`examples/example-1.forget.txt`).
Expected output, as stated in the paper:

```
A0 ⊑ A100
A0 ⊑ ∃r.A100
```

`reproduce.sh` prints the result and compares it with `examples/example-1.expected.txt`; it ends
with `MATCH`. The JSON line printed by the third command shows `"definers_introduced":0`: no
auxiliary name is needed for this example. Add `--trace` to see every step.

Entry point: `proto.Main` (the `Main-Class` of `proto.jar`). Dependencies: none.

## 2. Start the window

| System | Start | Notes |
|---|---|---|
| Windows | double-click `Proto.bat` | or `java -jar proto.jar` in a terminal |
| macOS | double-click `Proto.command` | first time: right-click, Open, Open (the file is not signed); if needed run `chmod +x Proto.command` once |
| Linux | `./proto.sh` | or `java -jar proto.jar` |

If Java is missing, install a runtime of version 8 or later, for instance Temurin from
https://adoptium.net, or on Linux `sudo apt install default-jre`. For large ontologies give Java
more memory: `java -Xmx8g -jar proto.jar`.

## 3. Try it in the window, step by step

1. Click **Examples of the paper** and choose an example. The ontology appears on the left, and the
   names that the paper forgets are already ticked in the middle.
2. Click **Forget** on the right.
3. The tab **Result** shows the output; the tab **Trace** shows every step (clausification,
   normalization, premises, Γ⁻, Γ⁺, conclusions, definers). **Outcome** shows whether the result is
   free of definers, how many definers were introduced, eliminated and blocked, and the time.

| Menu entry | Forget | Result |
|---|---|---|
| Example 1 (Section 1) | A1, ..., A99 | `A0 ⊑ A100`, `A0 ⊑ ∃r.A100` |
| Section 1: the result needs an inverse role | A | `C ⊔ ∃r.∀r⁻.K` |
| Example 2 (Section 4): normalization | A | see tab Trace |
| Example 3 (Section 5): the combination rule | A | see tab Trace |
| Section 5.2: blocking | A | one definer is kept (blocked) |
| Appendix B: a complete run | A | `C ⊑ ∃r.(E ⊓ ∀r⁻.¬B ⊓ ∃s.(E ⊓ ∀r⁻.¬B))` |
| Role depth | A, B | with the default g = 1: `C ⊑ ∃r.Z`, `Z ⊑ ∃s.(D ⊓ E)`; with **raise g on demand** ticked: `C ⊑ ∃r.∃s.(D ⊓ E)` |
| Blinding a clinical trial | Treated | `Trial ⊑ ∃enrols.(Monitored ⊓ ∀enrols⁻.¬ObservationalStudy ⊓ ∃receives.Drug)` |

Your own ontology: **Open ontology** reads OWL/XML, OWL 2 functional syntax and the text notation
of Section 6. The tab **Outside ALCI** lists how many axioms were left out and why. Tick names in
the middle column (or **Select at random**: a percentage of the concept names with a seed, as in
the experiments; the ticked names are eliminated in the order of the table), choose the options on the right, and click **Forget**. **Save result** writes
functional syntax (`.ofn`) or the text notation (`.txt`).

Options on the right:

| Option | Meaning |
|---|---|
| generation bound g | the role depth of the input (default, as in the paper) or a fixed number |
| raise g on demand | when a definer is blocked only by g, g is doubled and the definer is processed again; correct for every g by Theorem 1. A round that only makes the clause set grow (a cyclic input) is given up and the previous result is shown |
| surface ∀R.Y | rewrites `C ⊔ ∀R.Y` into `Y ⊔ ∀R⁻.C` instead of introducing a definer for Y (the equivalence of Section 4, applied to every role) |
| purity check | Section 5.2 of the paper |
| only the Simplify rules of the paper | switches the additional syntactic simplifications off |
| record every step | fills the tab Trace |
| time limit | in seconds |

In the window, IRIs are shortened to the part after `#` or the last `/`, and a definer `_Z3` is
shown as Z₃. Saved files carry full IRIs; definers get the IRI `http://proto.example/definer#_Z3`.

## 4. Command line

```
java -jar proto.jar ONTOLOGY SYMBOLS OUT [options]
java -jar proto.jar ONTOLOGY --forget A,B,C OUT [options]
```

`SYMBOLS` is a file with one concept name (full IRI) per line; the names are eliminated in this
order. `OUT` is written in functional syntax, or in the text notation if it ends in `.txt` or `.dl`;
`-` writes no file.

| Option | Meaning |
|---|---|
| `--print` | print the result to standard output |
| `--trace` | print every step to standard error |
| `--g N` | fixed generation bound (default: role depth of the input) |
| `--adaptive-g M` | raise g on demand, up to M (for instance 4096) |
| `--adaptive-growth F` | with `--adaptive-g`: give up a later round, and return the previous result, once the clause set has more than F times the symbols it had after the first round (the window uses 50) |
| `--surface` | surface `∀R.Y` as described above |
| `--purity` | purity check of Section 5.2 |
| `--paper-simplify` | only the Simplify rules listed in the paper |
| `--lifo` | process definers most recent first (default: in order of introduction) |
| `--timeout S`, `--max-symbols N` | limits; a task that exceeds them ends with status `timeout` or `limit` |

Recommended for real ontologies: `--surface --adaptive-g 4096 --timeout 300`.

Commands for the examples:

```
java -jar proto.jar examples/example-1.dl      examples/example-1.forget.txt      - --print
java -jar proto.jar examples/appendix-b.dl     examples/appendix-b.forget.txt     - --print --trace
java -jar proto.jar examples/blocking.dl       examples/blocking.forget.txt       - --print
java -jar proto.jar examples/role-depth.dl     examples/role-depth.forget.txt     - --print
java -jar proto.jar examples/role-depth.dl     examples/role-depth.forget.txt     - --print --adaptive-g 4096
java -jar proto.jar examples/clinical-trial.dl examples/clinical-trial.forget.txt - --print
```

One line of JSON is printed after each run: `status` (`success`, `timeout`, `limit`,
`out_of_memory`, `error`), `definer_free`, `result_definers`, `definers_introduced`,
`definers_eliminated`, `blocked_by_test`, `blocked_by_generation`, `g`, `adaptive_rounds`,
`result_clauses`, `result_symbols`, `result_role_depth`, `result_inverse_restrictions`,
`input_dropped_axioms`, and the times described in Section 5.

Simplification is always syntactic and never calls a reasoner. Besides the rules of the paper
(`∃r.⊥ = ⊥`, `∀r.⊤ = ⊤`, `⊤ ⊔ C = ⊤`, `⊥ ⊔ C = C`, their duals, repeated members, clauses with `B`
and `¬B`), the default also applies `B ⊔ ¬B = ⊤` and `B ⊓ ¬B = ⊥` at every nesting depth, treats a
disjunction that contains a role restriction and its complement (such as `∀r.B ⊔ ∃r.¬B`) as `⊤`, and
deletes a clause whose literals include all literals of another clause. `--paper-simplify` switches
these additions off. On every example of the paper both settings give the stated output.

## 5. Experiments, timing and validation

**Batch runner.**

```
java -Xmx9g -cp proto.jar proto.Experiment CORPUS_DIR OUT.csv --ratios 10,30,50 --tasks 100 --timeout 300 [options of Section 4]
```

For every ontology below `CORPUS_DIR` and every ratio, forgetting signatures are drawn at random
(reproducibly from `--seed`): the concept names are shuffled and a prefix of the required length is
taken. One line per task is appended to `OUT.csv`; an interrupted run continues when started again
with the same arguments. Further options: `--select paper` (10 to 10,000 CIs, at least one role
restriction, no cyclic concept definitions), `--select cyclic` (the same with cyclic definitions),
`--list FILE` (only the listed files), `--save DIR` (writes for every task `X.result.ofn` and
`X.forget.txt`, and for every ontology its ALCI fragment `X.input.ofn`), `--stats-only` (statistics
of every ontology, no forgetting). `scripts/run-full.sh` splits a run over many processes and
merges the parts; `scripts/summarize.py OUT.csv` prints the summary tables.

**What is timed.** One forgetting task has five steps:

| Step | Reported as |
|---|---|
| 1. JVM start-up | part of the wall time only |
| 2. loading and parsing the ontology file | `parse_time` |
| 3. translation into clauses | part of `time` |
| 4. forgetting: normalization, combination rule, definer loop | part of `time` |
| 5. translation back and writing the result | part of the wall time only |

`time` is steps 3 and 4; `time_to_result` is the moment at which the returned result was complete
(it differs from `time` only when a later round of `--adaptive-g` was cut off by a limit). The
end-to-end time of steps 1 to 5 is the wall time of the process, which `scripts/compare_tools.py`
measures by starting one JVM per task.

**Validation with a reasoner.** The files written by `--save` are in functional syntax and can be
loaded with the OWL API. A result is validated by checking, with HermiT, that `X.input.ofn` entails
every axiom of `X.result.ofn`. `scripts/compare_tools.py --saved DIR ...` runs Proto and LETHE on
the same saved tasks (both read `X.input.ofn`), one process per task, and runs this entailment
check for both tools and between their outputs. It needs a jar that contains LETHE 0.8, HermiT and
two small wrapper classes (a runner for LETHE and an entailment checker); these third-party tools
are not part of this repository.

## 6. Input and the restriction to ALCI

- Formats: OWL/XML and OWL 2 functional syntax. RDF/XML, Turtle and Manchester syntax are not read;
  convert such files first (Protégé: *Save as*, OWL/XML).
- Text notation, one axiom per line: `C <= some r.(A and some s.A)`, `B <= all r.not A`,
  `A == B or all r-.C`; a line without `<=` is a clause. The symbols ⊑ ≡ ⊓ ⊔ ¬ ∃ ∀ ⊤ ⊥ ⁻ are
  accepted too. A name with other characters, such as an IRI, is written in angle brackets:
  `<http://example.org/a#Person> <= some <http://example.org/a#hasPart>.Body`. Results saved as
  `.txt` use this form and can be opened again. `#` starts a comment.

Translated exactly: SubClassOf, EquivalentClasses, DisjointClasses, DisjointUnion,
ObjectPropertyDomain (`∃r.⊤ ⊑ C`), ObjectPropertyRange (`⊤ ⊑ ∀r.C`), with at-least-0 read as ⊤,
at-least-1 as ∃, and at-most-0 and exactly-0 as `∀r.¬C`. Every other axiom (role inclusions and
other role axioms, number restrictions, nominals, self restrictions, datatypes, assertions about
individuals) is outside ALCI. It is left out, and the number of such axioms is reported by reason
(tab *Outside ALCI*, JSON field `input_dropped_axioms`). The output never contains a construct
outside ALCI.

## 7. How the code corresponds to the paper

| Paper | Code |
|---|---|
| Clausify, structural transformation (Section 2) | `Clausifier` |
| Simplify (Section 5.2) | constructors of `TermFactory`, `ClauseSet.add` |
| A-reduced form, normalization rule, rewriting of ∀r⁻ (Section 4) | `Normalizer` |
| Combination rule, Γ⁻, Γ⁺, (R1) to (R8) (Figure 1) | `Eliminator` |
| Algorithm 1, Def, Blocked, generations, parents | `Forgetter`, `ClauseSet.definition` |
| purity check (Section 5.2, optional) | `Forgetter.pureValue` |

Where the paper leaves a choice open, the program fixes it so that runs are reproducible:

- The names of F are eliminated in the order given. Definers are processed in the order of their
  introduction (`--lifo`: most recent first).
- The normalization rule is applied first to restrictions whose filler is neither X nor ¬X; then,
  if X still occurs in several literals, all but one are replaced, keeping the literal X or ¬X if
  there is one. This introduces the fewest definers per clause among the orders the paper allows.
- Every application of the normalization rule introduces a new definer.
- g defaults to the role depth of the input (1 if there is no role restriction).

## 8. Tests

`./run-tests.sh` (Windows: `run-tests.bat`) needs a JDK and runs three programs; each must
report no failure (`0 failures` or `ALL PASS`).

- `PaperExamples`: 78 checks. Every example of the paper with the output that the paper states:
  Example 1 (also in reverse order), the example of Section 1 with the inverse role, Example 2,
  Example 3, all eight premise forms at once, the blocking examples of Section 5.2, the purity
  example, the run of Appendix B step by step (premises, Γ⁻, Γ⁺, H(Z₁), result), the nested family
  and Table 5 of Appendix C, and the role-depth example.
- `SemanticChecks`: random inputs and finite interpretations with up to three elements, checked
  with an evaluator that shares no code with the algorithm. Clausification and normalization
  preserve the models up to the fresh names; every model of the premises of the combination rule
  satisfies its conclusions; for every model of the conclusions, the two-copy interpretation from
  the proof of Lemma 3 is a model of the premises; the output of Algorithm 1 holds in the models of
  the input. Deliberately wrong variants of the rule are each refuted by these checks.
- `SimplifyChecks`: every simplification preserves the models.

The window itself is tested by `GuiFull` (181 checks; it needs a display): every menu entry is
loaded and run through the real buttons and the rows shown are compared with the library call for
the same input and options; all option combinations; opening OWL/XML, functional syntax and text
files; an unreadable file; search and filter; select at random, select and clear shown, load list;
saving as `.ofn` and `.txt` and reading both back; the time limit; Cancel; the cap on the trace.
`java -cp build/main:build/test proto.GuiFull SMALL.owl LARGE.owl WORKDIR`

These are finite checks of the implementation against the definitions, not a proof, and they use
no description logic reasoner; Section 5 describes the validation with HermiT.

## 9. Build

`./build.sh` or `build.bat` compiles the sources with a JDK 9 or later into `proto.jar` (bytecode
for Java 8). The scripts in `packaging/` build an application that needs no installed Java
(`jpackage`, JDK 17 or later; each script has to be run on the system it is for). The font DejaVu
Sans, used for the logical symbols, is included with its licence.

## 10. If something does not work

| Symptom | Cause and remedy |
|---|---|
| `Java was not found` | install a Java runtime, version 8 or later |
| the ontology does not load | the file is RDF/XML or Turtle: save it as OWL/XML or functional syntax first |
| fewer axioms than expected | axioms outside ALCI are left out; the tab *Outside ALCI* gives the counts |
| the result contains names `_Z...` | definers were kept by blocking; tick **raise g on demand** (`--adaptive-g 4096`) and **surface** (`--surface`). If definers still remain, the test Blocked applied; the result is then still Σ-inseparable from the input (Theorem 1) |
| `OutOfMemoryError` | start with more memory: `java -Xmx8g -jar proto.jar` |
| logical symbols show as `?` in a Windows terminal | run `chcp 65001` first, or write the result to a file |

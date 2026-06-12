<h1 align="center">Breaking the Complexity Barrier</h1>
<h3 align="center">Efficient Computation of Modules for Scalable Ontological Knowledge Management</h3>

<p align="center">
  <img src="https://img.shields.io/badge/Logic-ALCI-blue" alt="Logic">
  <img src="https://img.shields.io/badge/Language-Java-orange" alt="Java">
  <img src="https://img.shields.io/badge/JDK-1.8-red" alt="JDK">
  <img src="https://img.shields.io/badge/Status-Under%20Review-yellow" alt="Status">
  <img src="https://img.shields.io/badge/License-MIT-green" alt="License">
</p>

---

## 📄 Extended Version with Full Proofs

> **The extended version of this paper, including all omitted proofs, additional experimental analyses, and supplementary material, is available in this repository:**
> 
> 📥 **[`extended-version.pdf`](./extended-version.pdf)**
> 
> This document contains the complete proofs of all lemmas and theorems referenced in the main paper, including the soundness proof (Theorem 1), the $\mathcal{F}$-acyclicity completeness result, and auxiliary lemmas on normalization and combination rule correctness.

---

## 🔍 Overview

This repository provides the implementation, experimental data, and extended materials for our paper on **signature-restricted module computation** via concept forgetting in $\mathcal{ALCI}$ ontologies.

**Key idea:** We replace the iterative resolution-saturation loop of prior approaches with two controlled phases:

| Phase                      | Description                                  | Complexity                    |
|:--------------------------:| -------------------------------------------- |:-----------------------------:|
| **① Normalization**        | Rewrites the ontology into $A$-reduced form  | $O(\|\mathcal{O}\|)$ definers |
| **② One-shot Elimination** | Pairs positive/negative occurrences directly | No definer re-introduction    |

This avoids the exponential definer propagation that has limited forgetting-based modularization, achieving **10–50× speedup** over the state of the art.

---

## 📁 Repository Structure

```
.
├── 📄 extended-version.pdf        # Full paper with all proofs
├── 📂 src/                        # Java source code
│   ├── concepts/                  # Concept representations
│   ├── convertion/                # OWL ↔ internal format conversion
│   ├── forgetting/                # Core forgetting algorithms
│   ├── formula/                   # Formula data structures
│   ├── roles/                     # Role representations
│   └── evaluation/                # Evaluation scripts & demo
├── 📂 Dependency/                 # Required JAR libraries
├── 📂 test_forgetting.zip         # Benchmark datasets
│   ├── Oxford-ISG/                # 177 ontologies
│   └── BioPortal/                 # 76 ontologies
└── 📄 README.md
```

---

## ⚙️ Environment Requirements

| Requirement      | Version                          |
| ---------------- | -------------------------------- |
| **JDK**          | 1.8                              |
| **IDE**          | IntelliJ IDEA (recommended)      |
| **Dependencies** | All JARs in `Dependency/` folder |

---

## 🚀 Getting Started

### 1. Setup

```bash
# Clone or download this repository
# Unzip the project
```

### 2. Import into IntelliJ IDEA

1. Open IDEA → **File** → **Open** → select the project folder
2. Right-click `src/` → **Mark Directory as** → **Sources Root**
3. **File** → **Project Structure** → **Libraries** → **+** → add all JARs from `Dependency/`

### 3. Prepare Datasets

Unzip `test_forgetting.zip` to access the **Oxford-ISG** (177 ontologies) and **BioPortal** (76 ontologies) benchmarks.

---

## 💻 Usage

### Computing Concept Forgetting

The following template demonstrates how to compute a signature-restricted module by forgetting selected concept names from an $\mathcal{ALCI}$ ontology:

```java
package evaluation;

import concepts.AtomicConcept;
import convertion.BackConverter;
import convertion.Converter;
import forgetting.Fame;
import formula.Formula;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.io.IRIDocumentSource;
import org.semanticweb.owlapi.io.OWLXMLOntologyFormat;
import org.semanticweb.owlapi.model.*;
import roles.AtomicRole;

import java.io.*;
import java.util.*;

public class Demo {

    public static void main(String[] args) throws Exception {

        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();

        // ── Input / Output paths ──────────────────────────
        String filePath   = "path/to/input-ontology.owl";
        String outputPath = "path/to/output-module.owl";

        // ── Load ontology ─────────────────────────────────
        File file = new File(filePath);
        IRI iri = IRI.create(file);
        OWLOntology ontology = manager.loadOntologyFromOntologyDocument(
            new IRIDocumentSource(iri),
            new OWLOntologyLoaderConfiguration().setLoadAnnotationAxioms(true)
        );

        // ── Convert to internal representation ────────────
        Converter converter = new Converter();
        converter.CReset();
        Fame fame = new Fame();

        List<AtomicRole> roleList =
            converter.getRolesInSignature_ShortForm(ontology);

        // ── Select names to forget ────────────────────────
        // TODO: Implement your selection strategy
        // Set<AtomicRole> r_sig = select(roleList);
        Set<AtomicRole> r_sig = new HashSet<>();

        // ── Run forgetting ────────────────────────────────
        List<Formula> formulaList =
            converter.OntologyConverter_ShortForm(ontology);
        List<Formula> resultList =
            fame.FameCR(r_sig, formulaList);

        // ── Convert back and save ─────────────────────────
        BackConverter backConverter = new BackConverter();
        OWLOntology ontoSol = backConverter.toOWLOntology(resultList);

        File outFile = new File(outputPath);
        OutputStream os = new FileOutputStream(outFile);
        manager.saveOntology(ontoSol, new OWLXMLOntologyFormat(), os);

        System.out.println("Module saved to: " + outputPath);
    }
}
```

---

## 📊 Experimental Results (Summary)

Evaluated on **253 real-world ontologies** from two benchmark repositories:

| Metric           | vs. LETHE                 | vs. Subset modules |
| ---------------- | ------------------------- | ------------------ |
| **Speed**        | 10–50× faster             | Competitive        |
| **Memory**       | Significantly lower       | Competitive        |
| **Definers**     | Orders of magnitude fewer | N/A                |
| **Module size**  | Comparable                | More compact       |
| **Success rate** | 100% under our criterion  | —                  |

---

## 📖 Citation

```
Paper under review.
```

---

<p align="center"><i>Anonymous submission — CIKM 2026</i></p>

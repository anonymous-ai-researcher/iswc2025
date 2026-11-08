<h1 align="center">Signature-Based Ontology Modules at Practical Cost</h1>
<h3 align="center">Efficient Concept Forgetting for ALCI Ontologies</h3>

<p align="center">
  <img src="https://img.shields.io/badge/Logic-ALCI-blue" alt="Logic">
  <img src="https://img.shields.io/badge/Language-Java-orange" alt="Java">
  <img src="https://img.shields.io/badge/JDK-1.8-red" alt="JDK">
  <img src="https://img.shields.io/badge/OWL%20API-5.1.7-lightgrey" alt="OWL API">
  <img src="https://img.shields.io/badge/Status-Under%20Review-yellow" alt="Status">
  <img src="https://img.shields.io/badge/License-MIT-green" alt="License">
</p>

---

## 🔍 Overview

This repository contains the implementation (**Proto**) and the benchmark data for our paper on computing **signature-based modules** of $\mathcal{ALCI}$ ontologies by **concept forgetting**.

Given an ontology $\mathcal{O}$ and a target signature $\Sigma$, a signature-based module uses only the names in $\Sigma$ and preserves all consequences of $\mathcal{O}$ over $\Sigma$. Unlike a subset module, it never retains auxiliary vocabulary from the source ontology. We compute it by forgetting the concept names outside $\Sigma$; role names are retained.

**Key idea.** Auxiliary concept names, called *definers*, are needed only to move the name $A$ being forgotten into a few fixed syntactic positions. Once $A$ is there, inverse roles allow the result of forgetting $A$ to be written down in a single step. Each concept name is therefore eliminated in two phases:

| Phase | What it does | Cost |
|:--|:--|:--|
| **① Normalization** | Rewrites the ontology into $A$-reduced form, in which $A$ occurs at most once per clause, either as a literal or as the entire filler of a role restriction | Linearly many definers, all introduced in this one pass |
| **② One-shot elimination** | Combines all occurrences of $A$ at once with a single combination rule | Exact, no definers, no fixpoints, no reasoner calls |

This avoids the definer cascade of resolution-based saturation, in which every combination of role restrictions introduces a fresh definer that must itself be eliminated later.

**Guarantees.** The procedure always terminates, and its output preserves all consequences over the target signature. Every definer-free output is a signature-based module. Definers can remain only when elimination is blocked, either because a definer repeats the definition of an ancestor or because it exceeds a generation bound (set to the role depth of the input); this cannot be avoided in general, since finite results of forgetting need not exist in $\mathcal{ALCI}$.

---

## 📁 Repository Structure

```
.
├── 📂 src/                        # Java source code
│   ├── concepts/                  # Concept representations
│   ├── convertion/                # OWL ↔ internal format conversion
│   ├── forgetting/                # Normalization, combination rule, and forgetting loop
│   ├── formula/                   # Formula data structures
│   ├── roles/                     # Role representations
│   └── evaluation/                # Evaluation scripts and demo
├── 📂 Dependency/                 # Required JAR libraries
├── 📦 test_forgetting.zip         # Benchmark ontologies
│   ├── Oxford-ISG/                # 177 ontologies
│   └── BioPortal/                 # 76 ontologies
└── 📄 README.md
```

---

## ⚙️ Requirements

| Requirement | Version |
| --- | --- |
| **JDK** | 1.8 |
| **OWL API** | 5.1.7 (included in `Dependency/`) |
| **IDE** | IntelliJ IDEA (recommended) |
| **Other dependencies** | All JARs in `Dependency/` |

---

## 🚀 Getting Started

### 1. Download

Download and unzip this repository.

### 2. Import into IntelliJ IDEA

1. Open IDEA → **File** → **Open** → select the project folder.
2. Right-click `src/` → **Mark Directory as** → **Sources Root**.
3. **File** → **Project Structure** → **Libraries** → **+** → add all JARs from `Dependency/`.

### 3. Prepare the benchmarks

Unzip `test_forgetting.zip` to obtain the **Oxford-ISG** (177 ontologies) and **BioPortal** (76 ontologies) benchmarks.

---

## 💻 Usage

The template below loads an ontology, forgets a set of names, and saves the resulting module in OWL/XML format.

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

        // ── Input / output paths ──────────────────────────
        String filePath   = "path/to/input-ontology.owl";
        String outputPath = "path/to/output-module.owl";

        // ── Load the ontology ─────────────────────────────
        File file = new File(filePath);
        IRI iri = IRI.create(file);
        OWLOntology ontology = manager.loadOntologyFromOntologyDocument(
            new IRIDocumentSource(iri),
            new OWLOntologyLoaderConfiguration().setLoadAnnotationAxioms(true)
        );

        // ── Convert to the internal representation ────────
        Converter converter = new Converter();
        converter.CReset();
        Fame fame = new Fame();

        List<AtomicRole> roleList =
            converter.getRolesInSignature_ShortForm(ontology);

        // ── Select the names to forget ────────────────────
        // TODO: implement your selection strategy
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

## 🧪 Experimental Setup

| Item | Setting |
| --- | --- |
| **Corpora** | 177 Oxford-ISG and 76 BioPortal ontologies, acyclic, reduced to their $\mathcal{ALCI}$-fragments, each with at most 10,000 CIs |
| **Partitions** | Part I (10 to 999 CIs), Part II (1,000 to 4,999 CIs), Part III (5,000 to 10,000 CIs) |
| **Forgetting ratios** | 10%, 30%, and 50% of the concept names, with 100 random forgetting signatures per ontology and ratio |
| **Success criterion** | All names in the forgetting signature eliminated, no definers left, at most 300 s, at most 9 GB |
| **Baselines** | LETHE and FAME (forgetting); TOP, BOT, STAR, AMEX, and PrisM (subset modules) |
| **Hardware** | Intel Core i7-9750H (6 cores, 2.60 GHz), 12 GB RAM, Java heap limit 9 GB |

---

## 📊 Results Summary

| Metric | vs. LETHE | vs. model-theoretic subset modules |
| --- | --- | --- |
| **Success rate** | 100% vs. 60.60% to 92.42% | n/a |
| **Time** | 17 to 53 times faster per partition | Under 1 s per task on average; 5 to 12 times slower than the fastest tools |
| **Memory** | 30% to 47% less | Higher than locality-based extraction |
| **Definers** | 305 to 471 times fewer on average | n/a |
| **Module size** | Same average size where both succeed | Far more concise |

On every benchmark task, our method returned a definer-free output, that is, a signature-based module.

---

## 📖 Citation

```
Paper under review at The Web Conference 2027.
```

---

<p align="center"><i>Anonymous submission to The Web Conference 2027</i></p>

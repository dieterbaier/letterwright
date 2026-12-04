# letterwright

Embeddable library (Spring Boot starter and React components) for letter
templates: templates for letterheads and letters that business users maintain
themselves, an accessible preview with current domain data, and stored PDF/A
documents for download. Background: issue #1.

**Architecture documentation:** https://dieterbaier.github.io/letterwright/

## Quality goals

The ranked quality goals drive every architecture decision; a higher-ranked
goal wins a conflict ([ranking](https://dieterbaier.github.io/letterwright/#quality-goals)). Each goal links to its
section in the [quality tree](https://dieterbaier.github.io/letterwright/#quality-tree), which states what it means for
letterwright and which quality scenarios check it:

1. Accessibility and standards conformance ([QG-001](https://dieterbaier.github.io/letterwright/#qg-001-accessibility-and-standards-conformance))
2. Fidelity of preview and PDF ([QG-002](https://dieterbaier.github.io/letterwright/#qg-002-fidelity))
3. Integrability into host applications ([QG-004](https://dieterbaier.github.io/letterwright/#qg-004-integrability))
4. **Sustainability: resource consumption ([QG-006](https://dieterbaier.github.io/letterwright/#qg-006-sustainability))**
5. Maintainability by business users ([QG-003](https://dieterbaier.github.io/letterwright/#qg-003-maintainability-by-business-users))

Subordinate goals: traceability to template versions
([QG-005](https://dieterbaier.github.io/letterwright/#qg-005-traceability-to-template-versions)), security
([QG-007](https://dieterbaier.github.io/letterwright/#qg-007-security)), usability with missing data
([QG-008](https://dieterbaier.github.io/letterwright/#qg-008-usability-with-missing-data)) and efficiency
([QG-009](https://dieterbaier.github.io/letterwright/#qg-009-efficiency)).

Sustainability means that every letter costs as little memory, CPU time and
transferred data as possible: in the host's JVM, in the clerk's browser and in
the build. Like every quality goal, it is to be checked automatically. Decided
(QS-015 to QS-019, ADR-027 to ADR-029): the pipeline measures allocated bytes,
CPU time, heap, browser CPU, transferred bytes and the bundle size against the
baseline of `main` and fails a pull request that exceeds its tolerance or
budget; every run on `main` that measures reports a model-based carbon
estimate per letter life cycle; template versions that nothing refers to any
more are cleaned up (ADR-028). The measurements are being built; epic #110
shows what the pipeline already checks. Already in place: changes of only
code build no documentation (ADR-029).

## Language

The base language of the domain is **German**. The library comes from German
correspondence (DIN 5008, form A and B), and the domain experts speak German.
Code, features and documentation are English so that host developers and
contributors without German can read them (ADR-024). The glossary
(`src/docs/arc42/doc-12000-glossary.adoc`) names the German term for every
domain term next to the binding English term in the code. Some of the English
terms are translations that do not fit perfectly; *letter template* for
*Standardschreiben* is the most obvious one.

The architecture documentation was written in German and translated to English
with #85. Artifact IDs, anchors and file names kept their German-derived names
so that links stay stable, for example `adr-021-hoechstens-ein-schreiben-je-snapshot`.

## Status

Early implementation, no release. The domain model, the use cases, the SPI to
the host application and the Java API exist and are tested against fakes of the
ports. Nothing runs end to end yet: persistence (#6), rendering with conformance
checks (#7) and REST plus the wiring in the starter (#10) are missing.

As of December 2026:

| Epic | Area | State |
| --- | --- | --- |
| #4 | Project skeleton and quality gates | ✅ Done: Gradle and npm builds, CI, coverage gate, ArchUnit |
| #3 | Prototype: template format and rendering | 🟡 Mostly done: reference letters rebuilt, fonts decided (ADR-017), renderer accepted (ADR-004); open are two axesCheck warnings, the NVDA criteria of the preview and the acceptance of ADR-003, ADR-005 and ADR-014 |
| #5 | Domain model and ports to the host | 🟡 Mostly done: domain model, SPI, use cases (preview, save, list, download, delete, publish and withdraw template versions), saving in the host's transaction (ADR-023), PDFs in the host's DMS via `DocumentStorage` (ADR-025, ADR-026); open are #100, #92, #93, #78 and #32 |
| #6 | Persistence with JDBC and Liquibase | ⏳ Next |
| #7 | Rendering pipeline with PDF/A and PDF/UA | ⏳ Not started |
| #10 | Preview, save, list, download, delete (REST, UI, starter wiring) | ⏳ Not started |
| #8 | Letterhead maintenance by business users | ⏳ Not started |
| #9 | Letter template maintenance with placeholders and blocks | ⏳ Not started |
| #11 | Example application, integration docs and release | ⏳ Not started (wireframe done) |
| #110 | Sustainability: measure and check resource consumption | 🟡 Started: quality goal QG-006, scenarios QS-015 to QS-019 and ADR-027 to ADR-029 accepted; measurements (#115 to #118) and budgets (#119) open |

The issues on GitHub carry the details; the progress of the active topics is in
`progress/`.

## Roadmap

The order follows the dependencies, not a date plan.

1. **Finish the storage in the host's DMS (#60):** query for orphaned PDFs in
   the Java API (#100).
2. **Persistence (#6):** JDBC and Liquibase for PostgreSQL and MariaDB, database
   storage as fallback without `DocumentStorage`. The storage decisions shape
   its schema, so it comes after #60.
3. **Missing PDFs and deletion in the DMS (#92, #93):** hide and clean up
   missing PDFs, prove the database rollback when the DMS deletes. Both need #6.
4. **Rendering pipeline (#7):** merging, paginated preview, PDF/A and PDF/UA
   with conformance checks, building on the prototype (#3).
5. **REST, UI and starter wiring (#10):** the use cases end to end, including the
   Java API bean (#78) and listing across reference types (#72). First version
   that runs end to end.
6. **Maintenance by business users:** letterheads (#8) and letter templates with
   placeholders and blocks (#9).
7. **Example application, integration documentation and first release (#11)**,
   with a narrow Spring Boot BOM (#32).

Later: multiple languages, enclosures, DOCX import for text content, an object
storage adapter (`src/docs/doc-004-roadmap.adoc`).

## Architecture documentation

The documentation follows the
[architecture-knowledge-toolkit](https://github.com/docs-as-code-toolkit/architecture-knowledge-toolkit),
which is included as a Git submodule.

```sh
git submodule update --init
./build.sh validate      # check metadata (Docker/Podman or DOCS_TOOLBOX_LOCAL=1)
./build.sh generate      # generate indexes and traceability
./build.sh build         # HTML under build/architecture
```

Entry point: `src/docs/doc-001-arc42.adoc`. The pipeline
`.github/workflows/architekturdoku.yml` publishes the state of `main` on GitHub
Pages. ADRs are under `src/docs/arc42/09-architecture-decisions/`, quality
scenarios under `src/docs/arc42/10-quality-requirements/`, risks under
`src/docs/arc42/11-risks-and-technical-debt/`.

Notes for AI agents are in `AGENTS.md`.

## Building the backend

```sh
./gradlew build   # compiles, tests, checks coverage (≥ 80 % lines and branches per module) and the ArchUnit rules
```

The modules are under `src/application/backend/`, the shared conventions in the
convention plugin under `gradle/build-logic/`, the versions in
`gradle/libs.versions.toml`. The behaviour is specified in Gherkin under
`features/`; each scenario has a test of the same name.

## Building the frontend

See `src/application/frontend/README.adoc`.

## License

MIT

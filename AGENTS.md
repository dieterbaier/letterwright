# Project Agent Instructions

This project uses architecture-knowledge-toolkit for architecture work and
software-development-lifecycle tasks that are not described more specifically
in this repository.

Apply instructions in this order:

1. User instruction
2. This project `AGENTS.md`
3. Relevant toolkit skill, for example `skills/bootstrap-project/SKILL.md`,
   `skills/implement-issue-workflow/SKILL.md`, `skills/commit-message/SKILL.md`,
   `skills/pr-review/SKILL.md`, `skills/slice-issues/SKILL.md`,
   `skills/post-merge-sync/SKILL.md`,
   `skills/adr/SKILL.md`, `skills/quality-scenario/SKILL.md`, or
   `skills/risk/SKILL.md`
4. Toolkit `general-semantic-contracts.md`

Before analysis, implementation, review or convergence, apply
[the project pilot policy](#proportionate-specification-and-review-pilot) below.

Use the toolkit for:

- product clarification
- arc42 documentation
- ADRs
- quality scenarios
- risks and technical debt
- runtime scenarios
- traceability metadata
- templates
- validation
- generated include fragments
- issue slicing
- issue implementation workflow
- commit messages
- pull request reviews
- post-merge synchronization
- traceability reviews

If an SDLC task is requested and this repository does not describe the task
explicitly, look up the corresponding toolkit skill or contract before acting.
Do not invent a project-local workflow when the toolkit provides one.

Toolkit source of truth:

https://github.com/docs-as-code-toolkit/architecture-knowledge-toolkit

Preferred lookup order for the toolkit:

1. `$ARCHITECTURE_KNOWLEDGE_TOOLKIT` if it is set.
2. Otherwise the nearest local `architecture-knowledge-toolkit` checkout found by
   searching upward from this project directory:
   `../architecture-knowledge-toolkit`, then the same directory name in each
   parent directory up to the filesystem root. Do not assume the toolkit is a
   direct sibling; this project may live outside the toolkit's parent folder.
3. Otherwise a project-local recorded toolkit reference such as a submodule,
   vendored copy, or pinned path.
4. Otherwise the public repository above, preferably at a stable release tag or
   commit SHA, for example
   `docs-as-code-toolkit/architecture-knowledge-toolkit@v1.2.3`.

Use the public repository as the fallback source for missing contracts, skills,
templates, schemas, validators, and generators only after the local lookup
fails.

Before architecture or SDLC workflow work:

- inspect existing `src/docs/`, `metamodel/`, `templates/`, `scripts/`, and `skills/`
- use reviewed source files as architecture context; do not use derived output
  such as `generated/`, `build/`, `dist/`, `target/`, `out/`, rendered
  HTML/PDF, generated indexes, traceability views, or assembled documentation
  as evidence
- verify that referenced toolkit skill paths exist before copying or linking
  them into project guidance
- inspect the toolkit skills before issue implementation, commit message,
  pull request review, issue slicing, post-merge synchronization, ADR,
  quality scenario, risk, or traceability-review work when local instructions
  are missing
- preserve stable artifact IDs
- use AsciiDoc as the default documentation format
- mark AI-created architecture content as `draft` or `proposed`
- set `reviewed: false` unless human acceptance is already recorded
- do not manually maintain generated fragments when a generator exists
- copy missing toolkit templates, schemas, validators, and generator scripts from the toolkit instead of inventing alternatives

## Reference, Don't Copy

Treat the architecture-knowledge-toolkit as the single source of truth for
architecture skills, contracts, and features. Do not copy toolkit
`skills/**/SKILL.md`, `features/`, or contract text into this repository;
resolve them from the toolkit through the lookup order above. Only executable
tooling that must run here — metamodel schemas under `metamodel/`, templates
under `templates/`, and validator/generator scripts under `scripts/` — is copied
or vendored and kept in sync with the toolkit.

Any local `skills/**/SKILL.md` or task contract covers project-specific work
only. Local skills and contracts extend the toolkit — their bodies read the
toolkit baseline first, then add the project-specific steps — or explicitly
override a specific toolkit rule; they never silently duplicate toolkit rules.

## Agent Adapters

Keep runtime-specific integration under `adapters/<agent>/` and generate the
thin routing wrappers instead of hand-writing them:

- Copy the generic generator from the toolkit's
  `templates/scripts/build-agent-adapters.js` and
  `templates/scripts/check-agent-adapters.js` into this project's `scripts/`. Do
  not copy the toolkit's own `scripts/build-agent-adapters.js`; it is wired to the
  toolkit itself.
- The generator derives the project name (from `AGENT_ADAPTER_PROJECT`, an
  optional `adapters/agent-adapters.config.json` `project` field, or the
  repository directory name) and names the Cursor rule
  `adapters/cursor/rules/<project>.mdc`.
- Run `node scripts/build-agent-adapters.js` to generate
  `adapters/codex/AGENTS.md`, `adapters/vibe/AGENTS.md`,
  `adapters/github-copilot/copilot-instructions.md`, and the Cursor rule that
  route agents to this file, `general-semantic-contracts.md`, and the relevant
  skills.
- The generator auto-detects routing: with local `skills/**/SKILL.md` it lists
  them and delegates the rest to the toolkit; with none it routes to the toolkit.
- Keep `.github/copilot-instructions.md` as an entry point only that points to
  `adapters/github-copilot/copilot-instructions.md`.
- Put OpenAI skill UI metadata under `adapters/openai/<skill-name>/openai.yaml`.
- Run `node scripts/check-agent-adapters.js` in CI to fail on stale adapters.

## Proportionate specification and review pilot

Apply this policy before analysis, implementation, PR review and convergence.
Tracking and observations: https://github.com/dieterbaier/letterwright/issues/159.
Upstream consolidation: https://github.com/docs-as-code-toolkit/architecture-knowledge-toolkit/issues/118.

This is an explicit temporary project override of the toolkit's ADR skill,
ADR writing guide, semantic contract and `templates/adr.adoc` **only for
mandatory Pugh matrices**, including repetitions in bootstrap guidance, prompts
and examples: a concise qualitative comparison may replace the matrix when it
preserves the decision rationale; explain that choice in the ADR. In a new ADR,
replace the template's `Pugh Matrix` section with `Qualitative Comparison` when
using the exception. Keep genuine alternatives and their trade-offs; do not
invent alternatives to fill a template. All other toolkit rules continue to apply.

- Assess architecture impact on every relevant change. Create or extend an
  artifact only for a concrete affected concern; cite existing coverage when
  sufficient. This does not waive mandatory artifacts for significant decisions.
- Resolve architecture-shaping constraints and high-risk unknowns before the
  affected implementation. Defer reversible implementation details until that
  slice; record any material open question and its decision trigger in the issue.
- Keep an ADR's current decision, reasons, alternatives and consequences directly
  readable. Maintained technical contracts belong in concepts, work steps in
  issues, and review history in linked discussions. Preserve lifecycle rules:
  do not rewrite an accepted decision or relax requirements to make a check pass.
- Classify each review finding as **blocker**, **improvement**, or **new
  requirement**, separately from severity and convergence disposition. A blocker
  cites an existing requirement/contract or an evidenced correctness, security
  or regression risk. Newly discovered serious defects may block even when the
  acceptance criteria omitted them. Map blockers to P0/P1 with that evidence;
  an unsupported P0/P1 claim must be corrected, not used to block. Improvements
  are P2/P3 and do not block by themselves.
- A new requirement needs an explicit owner scope decision. Do not silently add
  it to acceptance criteria or implement it merely to end successive reviews.
  Defer out-of-scope new requirements to a linked follow-up issue. If an owner
  scope decision is necessary to judge this change, report `blocked` with kind
  `pending` and name the decision. Existing unmet obligations remain blockers.
  Use the toolkit's convergence result states, dispositions and kinds unchanged.
- Distinguish a quality target from its evidence: implemented, partially verified
  or outstanding. Name the check and its next verification step where missing;
  neither an unexecuted check nor a green unrelated test proves fulfillment.
- Preserve quality gates, behavioral specifications/test bridges, traceability,
  human acceptance and independent review requirements.

Use the first three eligible implementation PRs opened after this policy merges
as the observation sample; this policy PR does not count. Eligible means product
feature, behavior-changing fix or refactoring. Register each PR in the tracking
issue at opening, use the earliest three registrations, and add one short note
at completion about review rounds, errors prevented or discovered late, and
documentation rework/effort, whether an ADR was created or amended, and whether
the Pugh exception was used (yes/no/not applicable, with rationale). Review rounds
count substantive reviewer assessments, including re-reviews; exclude author
responses and standalone convergence reports. For comparison, record the last
three comparable merged implementation PRs before the pilot, using the same
definition; mark unavailable evidence as unknown rather than zero. Record
review-driven documentation rework separately from final documentation scope;
do not infer elapsed effort from a diff. Use the existing issue; create no
reporting file. These small, nonrandom samples support learning, not a causal
claim of improvement.

After the third PR, summarize there and request the owner's retain/adjust/stop
decision. The policy continues pending that decision. Remove this temporary
override only after equivalent upstream rules are verified at the recorded Git
submodule pin under `tools/architecture-knowledge-toolkit`, including alignment
of the vendored ADR template, or when the owner explicitly ends it. A newer
environment-variable or local-checkout resolution alone is insufficient. Do not
silently change the submodule pin or vendored tooling as part of this pilot.

## Projektspezifische Regeln (letterwright)

- Das Toolkit ist als Git-Submodule unter `tools/architecture-knowledge-toolkit`
  eingebunden und auf einen festen Commit gepinnt. Das ist Schritt 3 der
  Lookup-Reihenfolge. Nach dem Klonen: `git submodule update --init`.
- Toolkit-Pfade wie `skills/…`, `templates/…` oder
  `general-semantic-contracts.md` beziehen sich auf das
  Toolkit-Wurzelverzeichnis, hier `tools/architecture-knowledge-toolkit/`.
  Ausnahme sind die projektlokalen Skills unter `skills/` im
  Repository-Wurzelverzeichnis: derzeit nur `skills/code-stil/SKILL.md` für
  den Code-Stil im Backend (Lösungsstrategie, ADR-018, ADR-019).
- Claude Code findet die Toolkit-Skills über Symlinks unter `.claude/skills`.
  Sie werden mit
  `tools/architecture-knowledge-toolkit/adapters/shared/install-skills.sh install claude`
  angelegt. Lokale Skills verlinkt das Skript nicht; dafür einmal
  `ln -s ../../skills/code-stil .claude/skills/code-stil`.
- Nach einer Änderung unter `skills/` die Adapter mit
  `node scripts/build-agent-adapters.js` neu erzeugen;
  `node scripts/check-agent-adapters.js` prüft, dass sie aktuell sind.
- Sprache nach ADR-024: Code, Gherkin-Features, README, Integrationsdoku,
  Architekturdoku und ADRs sind **Englisch**. Das Fachglossar
  (`src/docs/arc42/doc-12000-glossary.adoc`) ist zweisprachig und nennt zu jedem
  deutschen Fachbegriff verbindlich den englischen Begriff im Code. Seit #85
  entsteht neue Architekturdoku nur noch auf Englisch.
  Artefakt-IDs, Anker und Dateinamen bleiben stabil und folgen dem
  Toolkit-Schema (ASCII, Kleinbuchstaben, ohne Umlaute).
- Architekturdokumentation einschließlich ADRs kommt als Pull Request auf
  einem Feature-Branch. Epics und Stories werden als GitHub-Issues mit
  Sub-Issues geführt.
- Die Dokumentation wird mit `./build.sh validate`, `./build.sh generate` und
  `./build.sh build` geprüft und gebaut. Ohne Container-Engine geht es mit
  `DOCS_TOOLBOX_LOCAL=1`. Alles unter `generated/` und `build/` wird erzeugt
  und nicht eingecheckt.
- Die Pipeline `.github/workflows/architekturdoku.yml` prüft und baut die
  Architekturdoku bei jedem Pull Request. Auf GitHub Pages veröffentlicht wird
  nur der Stand von `main`.
- Das Label `accepted-regression` hebt nicht den Ressourcen-Gate als Ganzes
  auf, sondern nur die Verletzungen, die der Owner ausdrücklich freigegeben hat
  (ADR-029). Technische Fehler und fehlende Messwerte lassen sich nie
  übersteuern.
  Agenten setzen es nur nach ausdrücklicher Einzelfreigabe des menschlichen
  Owners für genau diesen Pull Request. Die Freigabe nennt den Head-Commit
  (SHA), die betroffenen Messgrößen und eine nachvollziehbare Begründung mit
  einem höherrangigen Qualitätsziel. Ein neuer Commit macht sie ungültig; dann
  ist eine neue Freigabe nötig. Keine autonome Freigabe, keine pauschale
  Delegation. Agenten simulieren nie eine Freigabe des Owners, auch nicht als
  Kommentar unter dessen Konto ohne seine Anweisung.
- Die Pfadfilter in `build.yml` und `architekturdoku.yml` (umgesetzt mit
  #130 und #115 bis #117) schließen bei unbekannten Pfaden nie etwas aus. Ein Gate entfällt nur für Pfade auf der
  geprüften Liste irrelevanter Pfade (ADR-029). Deshalb prüft jedes Review
  eines Pull Requests jede Änderung an diesen Pfadlisten und jede neue Datei
  unterhalb eines als irrelevant gelisteten Pfads darauf, ob sie wirklich
  irrelevant ist. Im Zweifel den Workflow manuell starten
  (`workflow_dispatch`), um alles zu bauen.
- Commit-Nachrichten, Pull Requests, Issue- und Review-Kommentare enthalten
  **keine Links auf KI-Sessions** (z. B. `claude.ai/code/session_...`) und
  keinen `Claude-Session:`-Trailer.
- Sitzungen beginnen und enden mit den Toolkit-Skills `clock-in` und
  `clock-out`. Das Projekttagebuch liegt in `diary/<JJJJ-MM-TT>.adoc`. Ein Eintrag
  pro Tag, nach Abschluss des Tages nicht mehr geändert. Pro Thema gibt es eine
  Fortschrittsdatei `progress/<thema>.adoc` nach der Vorlage des Toolkits.
  Langlebige offene Fragen stehen in `src/docs/doc-005-questions-and-answers.adoc`.
- Tagebuch- und Fortschrittscommits des Clock-outs gehören auf den Branch
  `session-diary`, nie auf einen Issue-Branch. Sonst landet der Eintrag in einem
  Pull Request zu einem anderen Thema und wartet auf dessen Review. Der Clock-out
  integriert `session-diary` per Fast-Forward in `main` und lässt den Branch für
  die nächste Sitzung stehen.
- Git-Worktrees liegen neben dem Projektordner unter
  `../worktree/letterwright/<branch>`, nie in einem temporären Verzeichnis
  oder Scratchpad des Agenten. Anlegen aus dem Projektordner mit
  `git worktree add ../worktree/letterwright/<branch> <branch>`, nach dem
  Merge mit `git worktree remove` entfernen. Grund: Ein lokaler `pre-push`-Hook
  sperrt Pushes aus Pfaden unter `/private/`, wo unter macOS die temporären
  Verzeichnisse liegen. Ein Worktree dort lässt sich auch vom Owner nicht pushen.

## PR-Historie und Archiv

- Bei der Recherche zur PR-Historie auch geschlossene Issues mit dem Label
  `archiv:pr` durchsuchen (`gh issue list --label archiv:pr --state closed`).
  Das Archiv enthält die früheren Pull Requests #2 bis #42 mit Beschreibung,
  Reviews und Inline-Kommentaren (Datei und Zeile). `gh pr view` findet sie
  nicht. Beispiel: `gh issue view 42 --comments` zeigt das Archiv zu PR #42.
- Die Nummer des archivierten PRs und die des Arbeitsissues sind verschieden.
  Die Commits auf `main` tragen das Präfix des Quellbranches, den der Kopf des
  Archiv-Issues nennt. Beispiel: PR #42 kam von Branch `issue_31`, die Commits
  findet `git log main --grep='^issue_31:'`.
- Kurz-SHAs und CI-Links in den Archiven, die sich nicht auflösen lassen,
  gehörten zu früheren PR-Branches und sind nicht mehr vorhanden.

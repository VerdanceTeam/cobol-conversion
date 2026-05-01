# Metrics by Phase

Modernization is easy to staff and hard to measure. Teams that don't pick
metrics up front tend to fall back on story points and burndowns, neither
of which tells a program sponsor whether the investment is actually moving
the system toward "easier to change safely." This document outlines metrics
worth tracking for each of the three phases, separated into **progress**
metrics (*how far through the work are we?*) and **impact** metrics
(*what are we getting out of it?*).

Progress metrics are cheap to report but easy to game. Impact metrics are
the ones that justify the program's existence — track both, and when they
disagree, trust the impact side.

---

## Phase 1 — Rewrite (COBOL → Java)

### Progress

| Metric | Source | Notes |
|---|---|---|
| Programs converted / total               | `programs.csv`                              | Count where `converted_to` is non-blank. |
| Programs under parallel testing          | `programs.csv`                              | `parallel_test_mode` in (`live`, `pit`). |
| Programs passing parallel testing        | `programs.csv`                              | `parallel_test_status=passing`. |
| Programs cut over to Java in production  | `programs.csv`                              | `deployed_release` non-blank. |
| Converted LOC / total LOC                | `cloc` or similar over `cbl/` vs. `java/`   | Crude — one Java LOC is worth several COBOL — but useful as a trajectory. |
| Unit-test line coverage (business logic) | Java coverage tool (JaCoCo, JCov)           | Target ≥90% on `programs/` and `model/` packages; lower on I/O plumbing is acceptable. |
| Unit-test branch coverage                | Same                                        | Branch coverage is what catches bracket-boundary defects; hold it close to line coverage. |
| Parallel-test pass rate (over N runs)    | SUPERC / equivalence test history           | 100% is the goal; anything else is a latent defect. |

### Impact

| Metric | Why it matters |
|---|---|
| Mean time to verify a candidate change   | Before: hours of manual testing per change. After: seconds of `mvn test`. The gap is the core value proposition of Phase 1. |
| Change-failure rate (prod defects per N releases) | Tests should catch regressions the COBOL process never would. |
| Developer onboarding time to first safe merge | A new engineer can be productive against Java + unit tests in days instead of months. |
| Number of "untouchable" programs (no one will change them without the original author) | Should trend to zero as parallel-tested Java replaces tribal-knowledge COBOL. |
| Defects caught by parallel testing before cutover | Direct evidence the safety net is working. |

### Pitfalls

- **Coverage ≠ test quality.** 100% line coverage with no boundary tests is
  worse than 85% with deliberate bracket-edge cases. Pair coverage numbers
  with a review of what the tests actually assert.
- **LOC-as-progress misleads.** Translating the easy programs first inflates
  the LOC number; the hardest 20% of programs often hold 80% of the risk.
  Weight by risk tier if you can.
- **Cutover lag.** A Java program that passes parallel testing but sits
  uncut over for months is still dual-maintenance cost. Track time between
  `converted_on` and `deployed_release`.

---

## Phase 2 — Replatform (z/OS → Cloud)

### Progress

| Metric | Source | Notes |
|---|---|---|
| Jobs running off z/OS / total            | `jobs.csv`                      | `phase=replatform` or `platform != z/OS`. |
| Steps still calling into z/OS            | `jobs.csv` + `jobs-flow.csv`    | Cross-platform connective tissue. Should trend down. |
| Data domains replatformed                | Inventory of datasets / VSAM clusters | Often lags program replatforming and becomes the long tail. |
| Cloud deployment frequency               | CI/CD pipeline                  | Should rise sharply vs. the mainframe release cadence. |

### Impact

| Metric | Why it matters |
|---|---|
| Deployment frequency                     | A proxy for how "soft" the system has become. |
| Lead time for changes (commit → prod)    | The DORA metric most directly tied to modernization ROI. |
| Mean time to recover (MTTR)              | Cloud infrastructure + observability should make this faster; track it to confirm. |
| End-to-end batch cycle time              | Replatforming can regress this — cross-platform API calls add latency. Measure before and after. |
| Infrastructure cost trajectory           | Cloud spend grows before mainframe spend shrinks. Track both; expect a hump. |
| DR / HA readiness                        | Multi-region redundancy is often an early cloud payoff. Score maturity (RPO/RTO) against the mainframe baseline. |

### Pitfalls

- **Latency regressions.** A sub-millisecond local call becomes a 50ms API
  call; at batch scale this can blow the nightly window. Measure per-step
  wall time as steps move off-platform.
- **Cost double-counting.** The mainframe bill does not drop the day a job
  moves; capacity reductions lag by quarters or years. Don't promise
  savings before the lease/MIPS contract allows them to materialise.
- **Hybrid complexity.** Each temporary integration component (MQ bridges,
  replication feeds, dual-write adapters) is technical debt with a
  deadline. Track them in `jobs.csv` as their own steps so they can be
  retired on purpose, not forgotten.

---

## Phase 3 — Rearchitect

Measurement in this phase is highly context-dependent — the work is
whatever the team believes will most improve maintainability or unlock new
capability. A generic starter set:

- **Cyclomatic complexity** trend on the rearchitected modules.
- **Change-failure rate** on the rearchitected modules vs. the rest of the
  codebase — rearchitecture should *reduce* defects, not just shuffle
  them.
- **Feature lead time** on top of the rearchitected modules — if
  rearchitecting isn't making new features faster, its value is unclear.
- **Test pyramid health** — unit/integration/end-to-end ratios should
  improve as boundaries become sharper.

---

## Cross-phase metrics

A handful of metrics matter in every phase and are worth tracking on a
single dashboard alongside the phase-specific ones:

- **Parallel-test success rate** — continues to matter after Rewrite as
  replatforming or rearchitecting can introduce regressions.
- **Production incident rate** — modernization should not increase this;
  if it does, slow down.
- **Developer NPS / "safe to change" survey score** — qualitative but
  important; the real end goal of Phase 1 is the team's *confidence* to
  make changes, and that shows up in a survey before it shows up in
  deployment frequency.
- **Time from "bug reported" to "verified fix in prod"** — an end-to-end
  measure of system malleability. The number that should drop the
  furthest, fastest.

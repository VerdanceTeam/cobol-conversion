# inventory/

Project-level tracking artifacts for this modernization example. The files
here are intended to be editable by hand as programs and jobs move through
the three phases (Rewrite, Replatform, Rearchitect), and to stay useful for
a real modernization program scaled up to hundreds of jobs and thousands of
programs.

## Files

| File | Purpose |
|---|---|
| [`programs.csv`](programs.csv)   | One row per original program, tracking its conversion state. |
| [`jobs.csv`](jobs.csv)           | One row per job step, tracking what program the step runs and where. |
| [`jobs-flow.csv`](jobs-flow.csv) | Edge list of job-to-job triggers (cron, success, dataset, manual). |
| [`metrics.md`](metrics.md)       | Progress and impact metrics per phase. |

## `programs.csv` schema

| Column | Meaning |
|---|---|
| `program_id`            | Original-language identifier (e.g. `EMPTAXPR`, `FEDTAXCA`). |
| `language`              | Source language of the original (`COBOL`, `Java`, `Assembler`, …). |
| `converted_to`          | Target implementation's identifier (e.g. `EmployeeTaxProcessor`). Blank if not yet converted. |
| `converted_on`          | Date the Java translation passed its first parallel test (ISO 8601). Blank if not yet converted. |
| `parallel_test_mode`    | `live` (ongoing production parallel), `pit` (point-in-time historical comparison), `na` (not applicable). |
| `parallel_test_start`   | Date parallel testing began. |
| `parallel_test_status`  | `passing`, `failing`, `suspended`, `na`. |
| `deployed_release`      | Release tag in which the converted program was cut over to production. Blank until cutover. |
| `platform`              | Current runtime platform (`z/OS`, `unix`, `cloud`, etc.). |
| `owner`                 | Person or team accountable for this program. |
| `notes`                 | Free-form context. Keep short; move long-form context into linked docs. |

## `jobs.csv` schema

| Column | Meaning |
|---|---|
| `job_name`          | Job identifier (matches the JCL member name or equivalent). |
| `step_order`        | 1-based ordinal within the job. |
| `step_name`         | Name of the step (e.g. `COBOL`, `JAVA`, `COMPARE`). |
| `program`           | Program or utility invoked by the step. Cross-references `programs.csv`. |
| `program_language`  | Language of the program as it runs in this step. |
| `platform`          | Platform the step runs on. |
| `phase`             | One of `native`, `rewrite`, `replatform`, `rearchitect`. |
| `notes`             | Free-form context. |

**Deriving "is this step converted?":** join `jobs.csv.program` to
`programs.csv.program_id`. A step is "converted" when the row it references
has a non-blank `converted_to` and `parallel_test_status=passing`.

## `jobs-flow.csv` schema

Edge list. Each row describes something that causes `to_job` to start.

| Column | Meaning |
|---|---|
| `from_job`     | Predecessor job. Blank when the trigger is external (cron, manual, dataset arrival). |
| `to_job`       | Job that starts. |
| `trigger_type` | `cron`, `success` (from_job completed OK), `failure` (from_job failed), `dataset` (a dataset arrived), `manual`. |
| `schedule`     | Cron expression, dataset name, or free-form condition, depending on `trigger_type`. |
| `notes`        | Free-form context. |

## Heatmap convention

Once this inventory grows, a render script (out of scope for this commit)
can generate a system-map diagram from `jobs-flow.csv` and colour each job
node using the phase data derived from `jobs.csv` + `programs.csv`:

- **green**  — every step's program is converted and parallel-testing passes
- **yellow** — at least one step is converted; mixed-language job
- **red**    — all steps still run the original-language programs

This turns the three CSVs into a live modernization heatmap without
maintaining a separate source of truth.

## Editing discipline

- Keep one fact per row; don't pack multiple states into `notes`.
- Use ISO 8601 dates so the files sort and diff cleanly.
- Prefer adding columns over stringifying structured data; if a new
  dimension shows up (e.g. `batch_window`, `risk_tier`), add a column and
  backfill.
- When a program cuts over and the COBOL is retired, **keep** the COBOL
  row — set `parallel_test_status=suspended` and note the retirement date.
  These files are historical records as well as planning artifacts.

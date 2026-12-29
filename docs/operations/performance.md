# Performance

The first section compares 2.6.2 with 2.6.1. Everything from [The v1.4 numbers](#the-v14-numbers) on
was measured with v1.4 and is kept for reference. Do not compare figures of the two parts: the
documents and the way of measuring differ.

## 2.6.2 against 2.6.1

Tables, and documents that use one font file for several styles, are drawn faster in 2.6.2 and
allocate less memory. The other documents measured here showed no difference in speed. One use got
slower: many CVs in one session.

### How it was measured

- **Machine:** a laptop with an Intel Core i7-9750H (12 logical processors) and Windows 11. Java
  21.0.10, the G1 collector, a maximum heap of 1 GiB.
- **Versions:** 2.6.1 from Maven Central and a build of 2.6.2 made before its release, both with PDFBox
  3.0.8 and `graph-compose-fonts` 1.1.0.
- **Runs:** three for each version, in turn, each in a new JVM and after a warm-up of the same length
  for both versions. The speed tables give the median of the three.
- **When a difference counts:** all three rounds point the same way, the ranges of the two versions do
  not overlap, and the difference is larger than that between two sets of runs of 2.6.1, at most 2.33 %.
  Anything else is "no difference shown".

These figures hold for these documents on this machine. Measure your own before you rely on them.

### Speed, drawn in process

| Document | Threads | 2.6.1, documents/s | 2.6.2, documents/s | Change | Lowest and highest round | p95, ms |
|---|---:|---:|---:|---:|---:|---:|
| Shipping labels | 8 | 632.3 | 751.0 | +18.8 % | +18.6 to +19.8 % | 22.9 → 17.6 |
| Shipping labels | 1 | 140.4 | 162.1 | +15.5 % | +14.9 to +15.5 % | 10.7 → 9.0 |
| Table of 500 rows, Helvetica | 1 | 41.9 | 48.4 | +15.5 % | +13.6 to +15.8 % | 30.7 → 26.7 |
| Table of 500 rows, Lato | 1 | 38.3 | 45.6 | +18.4 % | +16.3 to +22.7 % | 33.9 → 29.6 |
| Invoice, `ModernInvoice` | 1 | 997.0 | 1,086.5 | +9.0 % | +7.1 to +11.2 % | 1.52 → 1.38 |
| CV, `BlueBanner` | 1 | 161.9 | 161.6 | no difference shown | −1.1 to 0.0 % | 8.2 → 8.3 |
| Text in six styles, each with its own font file | 1 | 124.2 | 123.6 | no difference shown | −2.0 to +2.0 % | 10.9 → 11.0 |
| Markdown document | 1 | 78.9 | 79.3 | no difference shown | −0.3 to +1.1 % | 17.9 → 17.8 |

More than half of the shipping labels use one font file for two styles. That file is embedded once now,
which is where their gain comes from. The tables have five columns of left-aligned text; the width of
such a line is no longer measured while it is drawn, and the colours of a cell are written in a shorter
form.

### Speed over HTTP

A label service in one process and its client in another:

| Clients | 2.6.1, documents/s | 2.6.2, documents/s | Change | Lowest and highest round | p95, ms |
|---:|---:|---:|---:|---:|---:|
| 1 | 212.6 | 211.8 | no difference shown | −0.5 to +1.3 % | 6.4 → 6.4 |
| 8 | 1,076.5 | 1,078.9 | no difference shown | −1.3 to +0.4 % | 10.4 → 10.6 |

This is another label than the one in the table above. It has no table and uses no font file twice, so
2.6.2 has nothing to save there. Do not read the two tables as the cost of HTTP.

### Memory allocated for each document

| Document | 2.6.1, MiB | 2.6.2, MiB | Change |
|---|---:|---:|---:|
| Shipping label | 8.35 | 6.33 | −24.2 % |
| Table of 500 rows, Helvetica | 14.29 | 10.37 | −27.5 % |
| Table of 500 rows, Lato | 20.77 | 13.43 | −35.3 % |
| Invoice, `ModernInvoice` | 0.675 | 0.619 | −8.2 % |
| Markdown document | 7.65 | 7.61 | −0.5 % |
| CV, `BlueBanner` | 5.32 | 5.32 | 0.0 % |
| Text in six styles, each with its own font file | 11.23 | 11.23 | 0.0 % |
| The label of the HTTP service, drawn in process | 3.13 | 3.13 | 0.0 % |

This is everything allocated while a document is drawn, not the heap it needs. It was counted with the
JVM's escape analysis off (`-XX:-DoEscapeAnalysis`), which makes the count nearly the same in every
run: two runs for each version, the mean of both. A JVM with its usual settings allocates less.

### What got slower: many CVs in one session

80 sample CVs of one page each, composed into one session and laid out, without writing a PDF. Each
time is the median of three runs. Each run is the first work of a new JVM, so loading classes and fonts
is included:

| Template | 2.6.1, s | 2.6.2, s |
|---|---:|---:|
| `Panel` | 1.2 | 7.2 |
| `CharcoalGold` | 1.9 | 6.9 |
| `OrangeOps` | 1.9 | 6.7 |
| `MidnightNavy` | 1.7 | 4.7 |
| `NavySidebar` | 1.4 | 4.6 |
| `SidebarPortrait` | 1.2 | 3.4 |
| `SlateOrange` | 2.0 | 2.0 |

`SlateOrange` gets slower too when the session holds a CV of it that is longer than a page or has a
header taller than usual. With a session for each CV the two versions take about the same time.
[Many CVs in one job](./production-rendering.md#many-cvs-in-one-job) says why, and what to do.

## The v1.4 numbers

> **Historical snapshot (v1.4).** The numbers and suite list below are frozen
> as captured for v1.4 and are kept for reference. The pipeline has since
> changed: the `core-engine`, `full-cv`, and `scalability` suites were retired,
> and current numbers come from the `current-speed` / `comparative` / `stress`
> pipeline plus the JMH suite. See [docs/operations/benchmarks.md](./benchmarks.md).

All numbers below were captured from `scripts/run-benchmarks.ps1` — the full
local benchmark workflow that built the test classpath once and ran
`current-speed`, `comparative`, `core-engine`, `full-cv`, `scalability`,
and `stress` suites in sequence. They were captured on a developer
laptop; CI machines are typically 1.5–2× slower. The benchmark
methodology, profiles, GC stabilisation, percentile rule, and how to
compare two runs locally are documented in
[docs/operations/benchmarks.md](./benchmarks.md).

## End-to-end latency

`current-speed` full profile — 12 warmup + 40 measurement iterations.

| Scenario          | Avg ms | p50 ms | p95 ms | Docs/sec |
|-------------------|-------:|-------:|-------:|---------:|
| engine-simple     |   3.00 |   2.73 |   4.86 |   333.83 |
| invoice-template  |  17.74 |  17.44 |  25.13 |    56.38 |
| cv-template       |  10.16 |   9.91 |  14.08 |    98.46 |
| proposal-template |  18.21 |  16.93 |  23.57 |    54.91 |
| feature-rich      |  36.02 |  34.18 |  41.79 |    27.76 |

### Per-stage breakdown (median ms per stage)

| Scenario          | Compose | Layout | Render | Total |
|-------------------|--------:|-------:|-------:|------:|
| invoice-template  |   0.33  |  2.55  |  5.76  |  8.63 |
| cv-template       |   0.27  |  2.77  |  1.60  |  4.72 |
| proposal-template |   0.34  |  9.54  |  5.66  | 15.65 |

Render time is dominated by PDFBox serialization (36–67 % of total),
so engine-side optimisations look smaller in the end-to-end avg than
they do in the layout column. Page-background injection is a constant
1 fragment per page; column spans, layer stacks, and themes do not
change the number of fragments emitted.

## Parallel throughput

Invoice template, 12 docs per thread.

| Threads | Total docs | Throughput | Avg doc ms |
|--------:|-----------:|-----------:|-----------:|
| 1       |        12  |    89.56/s |     11.17  |
| 2       |        24  |   143.53/s |      6.97  |
| 4       |        48  |   245.26/s |      4.08  |
| 8       |        96  |   328.78/s |      3.04  |

Near-linear scaling through 4 cores, ~2.7× throughput by 8 threads on
a hyper-threaded CPU.

## Linear scalability

`scalability` suite, simple docs.

| Threads | Total docs | Throughput   |
|--------:|-----------:|-------------:|
| 1       |       100  |     807.41/s |
| 2       |       200  |   1,960.75/s |
| 4       |       400  |   3,839.64/s |
| 8       |       800  |   7,394.56/s |
| 16      |     1,600  |  11,164.76/s |

13.8× throughput at 16 threads — the locks that renders share are
held briefly, for cache lookups and for reads from a shared font. The
longer wait is for a font file that is not cached yet: it is parsed
once, and the threads that need it wait for it.

## Stress test

50-thread pool, 5,000 documents, single run:

```text
Successful: 5000
Errors:     0
Time:       2499 ms
```

~2,000 docs/sec sustained under contention, **zero failures**.

## Comparative benchmark

Simple invoice-class document, 100 measurement iterations.

| Library                | Avg ms | Avg heap MB | Notes                       |
|------------------------|-------:|------------:|-----------------------------|
| iText 5                |   1.57 |        0.16 | low-level page primitives   |
| **GraphCompose v1.4**  |   2.45 |        0.16 | **semantic DSL + pagination** |
| JasperReports          |   4.45 |        0.19 | XML-template based engine   |

GraphCompose sits between low-level PDF generators (iText 5) and
template engines (JasperReports): close to iText latency on a per-doc
basis while exposing a fully semantic Java DSL with deterministic
snapshots.

## Engine-only timings

_The `GraphComposeBenchmark` and `FullCvBenchmark` mains below were retired
after v1.4. Equivalent timings now come from the `CurrentSpeedBenchmark`
`engine-simple` scenario and the JMH `TemplateCvJmhBenchmark`._

- `GraphComposeBenchmark` (engine-only, no PDF render): avg **1.04 ms**, p50 **0.97 ms**, p95 **1.64 ms**.
- `FullCvBenchmark` (full CV template, including render): avg **4.14 ms**, p50 **3.80 ms**, p95 **6.37 ms**.

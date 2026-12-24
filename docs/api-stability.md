# API Stability Policy

GraphCompose follows **Semantic Versioning** (major.minor.patch). This
page is the user-facing contract for which parts of the public surface
that promise covers, what breaking changes are allowed in each release
type, and how sealed hierarchies, deprecations, and unannounced
internal changes are handled.

The mechanism side of the same decision — how `@Internal` is wired up
and which guard tests enforce it — lives in
[ADR-0003](adr/0003-api-stability-and-internal-marker.md). This page is
the **policy** that ADR's mechanism enforces.

---

## 1. Stability tiers

Every public class, method, field, and annotation that lives under
`com.demcha.compose.*` falls into exactly one of six tiers. The tier
is signalled by the package it lives in (with one exception, `@Internal`,
which can appear on individual elements too) and by an explicit
annotation marker where one exists.

The **Supported** and **Legacy** tiers mirror the same labels used in
[`docs/templates/which-template-system.md` § 1](templates/which-template-system.md):
this page is the package-wide version of that template-only status
matrix.

| Tier | Marker | Used for | Breaking changes allowed in |
|---|---|---|---|
| **Stable** | _(default — no annotation)_ | The canonical authoring surface that user code is meant to call: `GraphCompose.document(...)`, `DocumentSession`, `DocumentDsl`, `RowBuilder` / `SectionBuilder` / `ParagraphBuilder` and friends, `DocumentInsets` / `DocumentColor` / `DocumentTextStyle`, the `BrandTheme` factories, and the layered template presets (`templates.cv.*`, `templates.coverletter.*`, `templates.invoice.*`, `templates.proposal.*`). | **Major releases only.** |
| **Supported** | _(no annotation; called out in the page's Javadoc)_ | A canonical surface that ships through a major line but won't be in the next one — its replacement is already the Stable path. Bug fixes + behaviour-preserving refactors only. *(No package holds this tier on the 2.0 line; the classic `cv.presets.*` CV surface held it through 1.x and was removed in 2.0 per [`which-template-system.md`](templates/which-template-system.md).)* | **Minor releases for behaviour-preserving refactors; removed wholesale in the next major.** |
| **Extension SPI** | [`@Beta`](../core/src/main/java/com/demcha/compose/document/api/Beta.java) | Public extension points that authors are expected to **implement**, not only call: render-handler interfaces, [`NodeDefinition`](../core/src/main/java/com/demcha/compose/document/layout/NodeDefinition.java), custom `Theme` subtype contracts, fragment payload interfaces designed for extension. | Minor releases, with a one-minor deprecation window where possible. |
| **Experimental** | [`@Beta`](../core/src/main/java/com/demcha/compose/document/api/Beta.java) _(same annotation as Extension SPI; the distinction lives in the docstring on the annotated element)_ | A brand-new public type shipping in its first minor release before its contract has stabilised. The contract is in active flux. | Any minor release, including removal. No deprecation window. |
| **Internal** | [`@Internal`](../core/src/main/java/com/demcha/compose/document/api/Internal.java) (per-element or per-package) | Engine surface: everything in `com.demcha.compose.document.layout.*`, `com.demcha.compose.engine.*`, render-pipeline payload records, `LayoutCompiler`, `NodeDefinitionSupport`, the placement / measure / split contracts. Technically `public` for cross-package collaboration; not part of the contract. Canonical list lives in [ADR-0003](adr/0003-api-stability-and-internal-marker.md) § *Coverage*. | **Any release.** No deprecation window, no CHANGELOG entry required. |
| **Legacy** | _(no annotation; flagged in [`which-template-system.md`](templates/which-template-system.md) and in CHANGELOG `### Deprecations`)_ | Pre-rebuild surface kept only so callers from before a major rebuild keep compiling. Frozen — bug fixes only. *(No package holds this tier on the 2.0 line; `com.demcha.templates.*` and `com.demcha.compose.v2.*` held it through 1.x and were removed in 2.0 — the migration target is the canonical DSL.)* | **Removed in the next major**; no patch / minor changes other than security fixes. |

> Both marker annotations
> ([`@Internal`](../core/src/main/java/com/demcha/compose/document/api/Internal.java)
> and [`@Beta`](../core/src/main/java/com/demcha/compose/document/api/Beta.java))
> live in the public `document.api` package and are pinned by
> [`InternalAnnotationCoverageTest`](../core/src/test/java/com/demcha/documentation/InternalAnnotationCoverageTest.java),
> `InternalAnnotationDocumentationTest`, and `BetaAnnotationDocumentationTest`.
> The Extension SPI seam currently carrying `@Beta` is
> [`NodeDefinition`](../core/src/main/java/com/demcha/compose/document/layout/NodeDefinition.java);
> additional Extension SPI surfaces (render-handler interfaces,
> fragment-payload interfaces designed for extension) will gain the
> marker incrementally as their contract solidifies.
>
> `@Beta` marks the shape of a Java API, not whether its output is finished:
> PDF, PPTX and DOCX are all full outputs from 2.5.
>
> The Experimental surface carrying `@Beta` since 2.1.0 is the **fixed-layout
> PPTX backend's API**: the
> `document.backend.fixed.pptx` and `…pptx.handlers` packages (package-level
> marker plus explicit markers on `PptxFixedLayoutBackend`,
> `PptxFixedLayoutBackendProvider`, `PptxFragmentRenderHandler`,
> `PptxRenderEnvironment`, `PptxCoordinates`) and the PPTX convenience
> methods on `DocumentSession` (`toPptxBytes`, `writePptx`, `buildPptx`).
> Geometry identity with the PDF backend is a design invariant and will not
> change; the API shape around it may still move in a minor release.
>
> Five members of the otherwise-Stable **semantic export SPI** carry `@Beta` for the
> resolved layout, new in 2.5.0: `SemanticBackend.requiresResolvedLayout`, the
> `layoutGraph` and `layoutFailure` components of `SemanticExportContext`, the
> six-argument canonical constructor that takes them, and
> `SemanticExportContext.requireLayoutGraph`. They let a semantic backend be handed the
> compiled layout beside the graph — geometry it reads rather than places — and, where
> the document cannot be laid out, the reason, so the backend can say why it exported
> without one. The seam is marked Experimental because what a semantic backend
> should be *given* is still settling: a later minor may narrow it to the measurements
> a backend actually needs instead of the whole graph. Backends that do not ask are
> unaffected, and the four- and three-argument `SemanticExportContext` constructors
> published before 2.5.0 keep working. Java does not carry a method's annotation to its
> override, so `DocxSemanticBackend` carries the marker on its own
> `requiresResolvedLayout` too.
>
> **Semantic backend discovery** is Experimental in 2.5.0: the `SemanticBackendProvider`
> and `SemanticBackendProviders` types, the DOCX backend's own provider
> `DocxBackendProvider`, and the DOCX convenience methods on
> `DocumentSession` (`toDocxBytes`, `writeDocx`, `buildDocx`). They are the semantic
> half of the `ServiceLoader` path the fixed-layout backends have had since 2.0, so an
> artifact on the classpath is enough to export — no naming the backend in code. The
> shape is marked Experimental because it is deliberately narrower than the
> fixed-layout locator (no default-format lookup, no per-backend configuration through
> the provider) and a later minor may widen it once a second semantic format exists to
> generalise against. Constructing `DocxSemanticBackend` and calling
> `session.export(backend, path)` stays the Stable path and is unaffected.
>
> The **DOCX export report** is Experimental in 2.5.0: the `DocxExportReport` type with
> its nested `DocxExportReport.Note` and `DocxExportReport.Severity`, and the
> `DocxSemanticBackend(Consumer<DocxExportReport>)` constructor, which hand the
> calling program what the export dropped or approximated and the path of the node each
> came from — the same information the export has always written to the log, where a
> service generating documents for other people cannot read it. It is marked
> Experimental because what a report should carry is still growing: coverage of what
> *was* written is not in it yet, and adding that will move the shape. The no-argument
> constructor and the log are unaffected.
>
> **Multi-section semantic export** is Experimental in 2.5.0: the `SemanticSection`
> record, `SemanticBackend.exportSections`, and on `MultiSectionDocument` the
> `export(SemanticBackend)` method with the DOCX convenience methods `toDocxBytes`,
> `writeDocx` and `buildDocx`. They are the semantic counterpart of the fixed-layout
> `renderSections`: each section is handed over as its own graph and context, and a
> backend that can write a sectioned document — DOCX writes a Word section per section —
> overrides `exportSections`, while the default exports a single section and refuses
> several. `DocxSemanticBackend.exportSections` is that override, and carries the marker
> too. It is marked Experimental because it takes the same shape the single-document seam
> may still narrow, and a section can only carry what a `SemanticExportContext` carries.
> `MultiSectionDocument`'s PDF methods are unaffected.
>
> The **DOCX backend builder** is Experimental in 2.5.0: `DocxSemanticBackend.builder()`
> and `DocxSemanticBackend.Builder` — `reportSink`, and `deterministic` in both overloads,
> which pins the package's created / modified dates and every zip entry's time so a
> document exports byte-identically across runs. It takes the PDF and PPTX backends'
> contract and default instant; determinism is off by default, and as there, it is the
> shape of the opt-in that may still move rather than the behaviour. Both constructors
> are unaffected.
>
> **A page zone's context for a kind of page** is Experimental in 2.5.0:
> `PageContext.unpaginated(boolean, boolean)`, which a semantic backend builds a page zone
> with for a kind of page rather than a page — the first, the last or one between, as Word
> gives the first page a header and footer of its own — so `isFirst()` and `isLast()` answer
> for that kind while the numbers stay unknown. It is marked Experimental because the kinds it names are
> Word's: a second semantic format may need others. `unpaginated()` is unaffected.
>
> Seven members of the otherwise-Stable **PDF backend** also carry `@Beta`. The
> package is not Experimental — these are:
> `PdfFixedLayoutBackend.renderSections` / `writeSections`, the low-level seam
> that concatenates several sections into one document, where
> `MultiSectionDocument` via `GraphCompose.documents()` is the settled entry
> point most callers want instead;
> `PdfFixedLayoutBackend.Builder.deterministic` in both overloads, which pins
> `CreationDate` / `ModDate` and derives the `/ID` from metadata so a document
> renders byte-identically across runs. Determinism is off by default, and what
> reproducible builds depend on is the *behaviour* — it is the shape of the
> opt-in that may still move;
> `PdfRenderEnvironment.letterSpacedFont` with its result record
> `PdfRenderEnvironment.LetterSpacedFont`, the seam a render handler uses to
> draw tracked text with the spacing in the glyph widths rather than in `Tc`
> gaps. The glyph positions and text layer it produces are settled; the shape of
> the call — a nullable result, a face bound to one size — may still move; and
> `PdfRenderEnvironment.writeTextLayer`, the seam a render handler uses to put
> the text a drawing stands for — an inline emoji's character — in the page's
> text layer as an invisible glyph. The text layer it writes is settled; the
> shape of the call may still move.
>
> The **font fallback chain** is Experimental in 2.6.0: the `FontFace`,
> `GlyphCoverage` and `FontFallbackResolver` types (with the nested
> `FontFallbackResolver.Segment`), and on the otherwise-Stable font catalog
> `FontFamilyDefinition.fallbacks`, `FontFamilyDefinition.withFallbacks`,
> `FontFamilyDefinition.Builder.fallback`, `FontLibrary.registerFallbacks`,
> `FontLibrary.fallbacksOf` and `FontLibrary.fallbackResolver`. A family names
> the families tried, in order, for a character it cannot draw; the resolver
> picks one per character through a `GlyphCoverage` the backend implements —
> an Extension SPI, so the catalog never loads a font. It is marked
> Experimental because measurement and the backends adopt it in stages, and
> what they need from the seam may still move its shape. In 2.6.0 layout
> measures text through the chain; the PDF backend draws each run of a
> paragraph, a highlight chip or a table cell in the family the chain gives it,
> and the DOCX export writes each run in that family. The PDF backend does not
> consult the chain for the text of a repeating header or footer, and the PPTX
> backend consults none: in both, a character the family cannot draw is still
> replaced with `?`.
> A family with no chain renders exactly as before. Per backend:
> [Font fallback](architecture/backend-capability-details.md#font-fallback).

### What each tier promises

- **Stable** — your code that imports a Stable type compiles and runs against the next 1.x.y release without code changes; behaviour is preserved across patch releases and additive in minor releases. A removal is a major-version event called out in the CHANGELOG migration section.
- **Extension SPI** — implementations you wrote against the SPI continue to load in any patch release. In a minor release the SPI **may** require small adaptations; the previous shape is `@Deprecated` for at least one minor release first, and the CHANGELOG entry calls out the migration explicitly.
- **Internal** — no promises. The shape can change in any release without notice; CHANGELOG entries are optional and usually omitted to keep the user-facing changelog focused on the public surface. If you imported an `@Internal` type, you opted out of the stability contract — please open an issue so a stable wrapper can be designed.
- **Experimental** — no promises within minor releases. We ship Experimental APIs to gather feedback before locking the shape. Once the contract stabilises (typically by the next minor release) the annotation is dropped and the type joins **Stable** or **Extension SPI**; the CHANGELOG transition is called out explicitly.

---

## 2. Sealed hierarchy policy

GraphCompose uses sealed interfaces in several places to keep visitor
code exhaustive. The public ones — the ones this policy actually covers —
are:

- [`ChartSize`](../core/src/main/java/com/demcha/compose/document/chart/ChartSize.java) (Stable)
- [`ChartSpec`](../core/src/main/java/com/demcha/compose/document/chart/ChartSpec.java) (Stable)
- [`CvSection`](../templates/src/main/java/com/demcha/compose/document/templates/cv/data/CvSection.java) (Stable)
- [`DocumentLinkTarget`](../core/src/main/java/com/demcha/compose/document/node/DocumentLinkTarget.java) (Stable)
- [`DocumentPaint`](../core/src/main/java/com/demcha/compose/document/style/DocumentPaint.java) (Stable)
- [`DocumentPathSegment`](../core/src/main/java/com/demcha/compose/document/style/DocumentPathSegment.java) (Stable)
- [`InlineRun`](../core/src/main/java/com/demcha/compose/document/node/InlineRun.java) (Stable)
- [`ShapeOutline`](../core/src/main/java/com/demcha/compose/document/style/ShapeOutline.java) (Stable)

Sealed types under `@Internal` packages — `ParagraphSpan` and
`PlacementContext` — are outside this policy by definition; their permit
list can change in any release without notice.

A `sealed interface X permits A, B, C` carries a stronger contract than
a regular interface: every implementation is known to the compiler, so
a `switch (block)` over the permits list can be exhaustive.
**Adding a new permit is therefore a breaking change** for any caller
that switches on the sealed type without a `default` branch — even
though it's purely additive at the source level.

### Policy

1. **Stable sealed hierarchies are additive in minor releases only when
   the new variant carries a sensible default rendering for callers
   that did not switch on it.** Concretely: if a caller pattern-matches
   on `CvSection` and hits a newly added section variant it didn't
   expect, the default rendering must visually degrade gracefully —
   typically by delegating to the closest stable variant (often
   `ParagraphSection`) rather than throwing.
2. **The CHANGELOG entry for the minor release names the new permit
   explicitly** under `### Public API` so callers know to audit their
   visitor code. Example wording, from the v1.6.4 cut:
   > Added two new public Block types — `WorkHistoryBlock` and
   > `EducationBlock` — that let template authors declare work-history
   > and education entries with explicit fields. The sealed `Block`
   > permit list grows from six to eight; existing `MultiParagraphBlock`
   > work-history strings continue to parse.
3. **Internal sealed hierarchies have no permit-list policy.** The
   compiler enforces exhaustiveness for engine code; the public contract
   doesn't surface them at all.
4. **Removing a permit is a major-version event** for any tier other
   than `@Internal`.

The same policy applies to sealed *classes* (records and class
hierarchies). The mechanism is identical.

---

## 3. Deprecation window

A Stable API element marked `@Deprecated` is removed only in a major
release, and only after the deprecation has been in effect for at least
one full minor release.

### Rules

| Tier | Minimum deprecation window | Removed in |
|---|---|---|
| **Stable** | ≥ 1 minor release with `@Deprecated`. | Major. |
| **Supported** | Already deprecated by category — entire tier is removed in the next major. | Major (entire tier). |
| **Extension SPI** | ≥ 1 minor release with `@Deprecated`. | Next minor that calls out the migration in CHANGELOG `### Public API`. |
| **Experimental** | None required. | Any minor. |
| **Internal** | None required. | Any. |
| **Legacy** | Already deprecated by category — frozen at current shape, removed in next major. | Major (entire tier). |

### What a deprecation must include

Every `@Deprecated` element ships with a Javadoc note pointing to its
replacement. The format — illustrated with placeholder type names; the
real shape uses the actual canonical replacement:

```java
/**
 * @deprecated since 1.X.0; removed in 2.0.
 *             Use {@link com.demcha.compose.canonical.ReplacementType#replacement(...)} instead.
 *             The migration is one of:
 *               - same shape, different package — swap the import;
 *               - same name, narrower contract — adjust call sites per ADR-NNN;
 *               - no replacement, the problem itself moved — see CHANGELOG migration note.
 *             Pick the bullet that applies.
 */
@Deprecated(forRemoval = true, since = "1.X.0")
public static LegacyReturn legacyMethod(LegacyArg arg) { ... }
```

If a migration target exists, link it with `{@link ...}`. If the
deprecation is *"this will simply go away in 2.0 and there is no
replacement because the problem itself moved,"* say so explicitly in
prose so the reader knows not to look for one.

### Currently slated for removal in the next major

Two inventories track what is deferred to the next major:

- **Template surfaces and pre-rebuild aliases** — the 1.x → 2.0 removals
  are done on the 2.0 line; the migration map lives in
  [`docs/templates/which-template-system.md` § 3](templates/which-template-system.md#3-migrating-a-pre-20-caller).
- **Every other public-API rework, simplification, or deprecation** — the ledger below,
  and the table of 2.x deprecations that follows it.

#### 2.0 breaking-changes ledger

A row lands here during senior review (the `graphcompose-senior-review` skill,
Lane 1.5 "accept a compromise" step) whenever a **Stable** public API ships in a shape
we already intend to change but can't break in 1.x.

The cheaper path is to ship a new or unsure shape `@Beta` (Experimental) instead — then
there is *no debt and no row*, because an Experimental API may change in any minor
release (§ 1). A row exists only for compromises that had to land in the **Stable**
tier, which can change only in a major release. A `// TODO(v2)` code comment is **not**
a record — it rots and nothing tracks it; the record is a row here, plus an ADR
`## Consequences` note when the compromise reflects a real design decision.

When the 2.0 cycle opens, a `planned` row's API is marked
`@Deprecated(forRemoval = true, since = "1.x.0")` per the format above, the deprecation
window starts, and its `Status` flips to `deprecated 1.x`.

| Element | Tier now | Status | Why the 1.x shape is a compromise | 2.0 action | ADR | Issue |
|---|---|---|---|---|---|---|
| `DocumentSession.pageMargins(List<PageMarginRule>)` / `PageMarginRule` | Stable | planned | Per-page margins resolve a block's content width by the page it *begins* on (the engine measures each block once, before pagination). A margin that changes the content width therefore does not re-wrap a block mid-flow across a page boundary. A block that cannot split is checked, with its own top and bottom margins, against the content height of the page it lands on, and one that does not fit there throws `AtomicNodeTooLargeException`. | Revisit a page-aware per-line/per-fragment width model so a block can re-wrap when it crosses a margin boundary, if demand warrants. | — | — |
| `io.github.demchaav:graph-compose` single-jar packaging | Stable | **landed 2.0** | The one published jar bundled the engine, the PDFBox render backend, the POI semantic backend, zxing, and the template families, so an engine-only or bring-your-own-backend consumer still pulled all of them. | **Done in 2.0.** Split into per-concern lockstep modules, render backends discovered via a `ServiceLoader` SPI. The root coordinate is renamed `graph-compose-core` (the lean engine); `graph-compose` is kept as a back-compat wrapper over `graph-compose-core` + `graph-compose-render-pdf`, so it still renders PDF out of the box. Templates are opt-in (`graph-compose-templates`); DOCX / PPTX ship in `graph-compose-render-docx` / `-render-pptx`. Migration: [modules guide](migration/v2.0.0-modules.md). | [ADR 0016](adr/0016-multi-module-packaging.md) | — |

#### Deprecated on the 2.x line

Stable elements deprecated since 2.0. Each still ships, still compiles and is still held
by the binary-compatibility gate below; none is removed before 3.0.

| Element | Since | `forRemoval` | Replacement |
|---|---|---|---|
| `templates.core.text.TextOrnaments.spacedUpper(String)` | 2.4.0 | `true` | `TextOrnaments.upper(...)` for the text, with `TextOrnaments.SPACED_CAPS` or any `DocumentLetterSpacing` on the style — the tracking is drawn instead of written into the string. |
| `templates.data.schedule` — every type (`WeeklyScheduleData`, `WeeklyScheduleDocumentSpec`, `ScheduleDay`, `ScheduleCategory`, `SchedulePerson`, `ScheduleAssignment`, `ScheduleSlot`, `ScheduleMetricRow`) | 2.4.0 | `false` | `templates.data.rota`; each type's Javadoc names its counterpart. |

### Binary breaks shipped on the 2.x line

Stable members a 2.x minor removed without a deprecation window, before the module that
publishes them was under the binary-compatibility gate below. Each is already absent from
every release since the one named here, so restoring it would not repair those releases.
The gate excludes each one from its diff against the major's floor only — by exact
signature, never by type or package — and diffs it in full against the latest release.
`BinaryCompatibilityGateGuardTest` refuses any such exclude this table does not record.
A row and its exclude go when the major's floor moves past the release that removed it.

| Element | Module | Removed in | Replacement |
|---|---|---|---|
| `PdfDocumentPostProcessor.apply(PDDocument, LayoutCanvas, PdfMetadataOptions, PdfWatermarkOptions, PdfProtectionOptions, Collection)` | `graph-compose-render-pdf` | 2.3.0 | The overload that also takes the document's `FontLibrary`, which resolves each header and footer zone's font family. |
| `PdfDocumentPostProcessor.applySectionChrome(PDDocument, LayoutCanvas, PdfWatermarkOptions, Collection, int, int)` | `graph-compose-render-pdf` | 2.3.0 | The overload that also takes the combined document's `FontLibrary`. |

### Binary-compatibility enforcement

The Stable-tier promise (§ 1 — no binary breaks outside a major release) is enforced
mechanically by [japicmp](https://siom79.github.io/japicmp/), run in a `japicmp` Maven
profile during `verify` on the engine module (`graph-compose-core`), on
`graph-compose-templates`, on the PDF and Word backends (`graph-compose-render-pdf`,
`graph-compose-render-docx`) and on `graph-compose-testing`. The PowerPoint backend
(`graph-compose-render-pptx`) is not gated: its API is Experimental (§ 4).

- **Baselines:** the published artifacts on Maven Central.
  - `graph-compose-core` is diffed twice, one execution each. Against the
    `japicmp.baseline` property in `core/pom.xml`: the current major's **floor**,
    `2.0.0` for the whole 2.x line, advancing only at the next major. Holding it at the
    floor (rather than the previous release) is what enforces the Stable promise: every
    2.x build must stay binary-compatible with the `2.0.0` public surface, not merely
    with the last minor. And against the latest published release
    (`japicmp.baseline.previous`), which holds everything added since the floor, as the
    next point explains.
  - `graph-compose-templates`, `graph-compose-render-pdf` and `graph-compose-testing`
    are each diffed twice, one execution each: against the floor
    (`japicmp.baseline.floor`, `2.0.0`) and against the latest published release
    (`japicmp.baseline.previous`). The floor holds the GA surface; the previous release
    holds everything added since, which a floor-only diff cannot protect — a member
    first published in `2.2.0` is absent from `2.0.0`. `cut-release.ps1
    -PostReleaseOnly` moves every previous pin to the release just published, and
    `VersionConsistencyGuardTest` fails the build when a pin disagrees with the working
    version and the CHANGELOG.
  - `graph-compose-render-docx` is diffed against the `japicmp.baseline` property in
    `render-docx/pom.xml`, the floor `2.0.0`, as the engine's first execution is. The floor holds the
    Stable surface 2.0.0 shipped: `DocxSemanticBackend`, its no-argument constructor,
    `name()` and `export(...)` — the Stable path of constructing the backend and calling
    `session.export(backend, path)`. Everything the module added since is `@Beta` and
    absent from the floor. A member that becomes Stable after 2.0.0 is **not** held by a
    floor-only diff: guarding it, with a previous-release baseline as the templates gate
    has, belongs to graduating the DOCX `@Beta` API to Stable, which
    [`ROADMAP.md`](../ROADMAP.md) lists as still open after 2.5. Like both of the
    engine's pins, this one breaks the build on every binary change, so the cut that
    opens 3.0 needs the same decision for it as for the engine.
- **What fails the build:** any binary-incompatible change to the public surface
  against a baseline — a removed or less-accessible public method/field/type or
  constructor, a changed signature, and so on. A deprecated element stays protected like
  any other until a major release removes it (§ 3). `@Internal` packages
  (`com.demcha.compose.engine.*`, `com.demcha.compose.document.layout.*` and its
  render-handoff payload records) are excluded; they carry no compatibility promise
  (§ 1). The engine's diffs exclude the per-element `@Internal` marker too. Outside those
  packages one engine member carries it, since 2.6.2: the three-argument
  `FixedLayoutBackend.render(LayoutGraph, FixedLayoutRenderContext, DocumentOutputOptions)`,
  through which `DocumentSession.render(backend)` hands over the session's output options.
  The interface itself and its two-argument `render` stay Stable, so a backend of your own
  implements those and leaves the marked method alone. `graph-compose-render-pdf`
  excludes the part of that tree it ships, `com.demcha.compose.engine.render.pdf.*`, and
  the per-element marker; its diff against the floor also excludes the two methods 2.3.0
  removed, recorded in
  [Binary breaks shipped on the 2.x line](#binary-breaks-shipped-on-the-2x-line). Every
  `templates.*` package is Stable (§ 4), so in `graph-compose-templates` only an element
  carrying the per-element `@Internal` marker is excluded — none does today.
  `graph-compose-render-docx` and `graph-compose-testing` exclude the same marker and
  nothing else. No gate excludes `@Beta`: a diff holds every member its baseline has,
  Experimental ones included, so an `@Beta` member published in a 2.x release is held by
  every previous-release diff from the next release on, and
  changing one fails the gate like any other binary break.
  Source-only incompatibilities (e.g. adding a default method to an interface) are
  reported but do not fail, pending a finalized 2.x source-compatibility policy.
- **Where it runs:** the pull-request `Binary Compatibility` job, `cut-release.ps1` Step 5b
  and the publish workflow. Each ends by checking that every execution left its report: an
  execution that does not run — switched off, unbound, or not selected — writes none and
  fails nothing. A baseline japicmp cannot resolve still leaves a report, so that case is
  caught by the gate itself failing on it, as the activity-window point says.
  `BinaryCompatibilityGateGuardTest` holds the executions, their settings, the job's
  trigger and those checks in place.
- **Where a baseline comes from:** a published release, never this build. japicmp resolves
  a pin equal to the module's own version to the artifact the build just produced —
  measured on a simulated `3.0.0` cut, where it reported *"No incompatible changes found
  while checking backward compatibility of version 3.0.0 with the previous version
  3.0.0"*, from the reactor and from a local repository the release had been installed
  into alike. So every pin is held **strictly older** than the working version
  (`VersionConsistencyGuardTest`), every path drops our cached artifacts from the local
  repository before it resolves, and the publish workflow runs the gate *before* the
  `install` that seeds that repository with the release being published.
- **Activity window:** active for every `-SNAPSHOT` cycle and every release commit of a
  major that has a published release of its own; a baseline that cannot be resolved
  fails the build rather than skipping its diff, in every gated module (japicmp's
  default would skip it with a warning and pass).
- **Opening a major:** while major `X` has no release of its own — the whole
  `X.0.0-SNAPSHOT` cycle *and* the `X.0.0` release commit — there is nothing in-major to
  diff against. `graph-compose-templates`, `graph-compose-render-pdf` and
  `graph-compose-testing` then pin the **previous** major's floor and its last release,
  and `japicmp.break.binary` is `false`: both diffs run and are reported, and
  a break does not fail the build, because a major is allowed to break. That is the posture
  the 2.0 transition ran under. The `X.0.0` publish workflow therefore checks those same two
  diffs, report-only, against releases already on Central — it never waits for `X.0.0`
  itself and never compares `X.0.0` with itself. The pins become `X.0.0` and
  `japicmp.break.binary` returns to `true` at the first `-PostReleaseOnly` after `X.0.0` is
  published and dated in the CHANGELOG, so strict same-major enforcement resumes with the
  first `X.0.1-SNAPSHOT` build. `VersionConsistencyGuardTest` derives all three values from
  the CHANGELOG and fails the build until the poms match them.

---

## 4. Tier mapping per package

A quick lookup so callers can classify an import without reading
Javadoc per element.

| Package | Tier | Module | Notes |
|---|---|---|---|
| `com.demcha.compose` (the `GraphCompose` factory class) | **Stable** | `graph-compose-core` | The single entry point. |
| `com.demcha.compose.document.api` | **Stable** | `graph-compose-core` | `DocumentSession`, `DocumentBuilder`, `PageBackgroundFill`, and the `@Internal` marker itself live here. |
| `com.demcha.compose.document.dsl` | **Stable** | `graph-compose-core` | All builder types (`RowBuilder`, `SectionBuilder`, `ParagraphBuilder`, etc.). |
| `com.demcha.compose.document.node` | **Stable** | `graph-compose-core` | Node records (`RowNode`, `SectionNode`, `ParagraphNode`, ...). Sealed where relevant — see § 2. |
| `com.demcha.compose.document.style` | **Stable** | `graph-compose-core` | `DocumentColor`, `DocumentInsets`, `DocumentTextStyle`, `DocumentTransform`, ... |
| `com.demcha.compose.document.showcase` | **Stable** | `graph-compose-core` | `FontShowcase` — bundled-font preview renderer. |
| `com.demcha.compose.document.templates.api` | **Stable** | `graph-compose-templates` | The `DocumentTemplate<S>` seam every preset factory returns. |
| `com.demcha.compose.document.templates.core.*` | **Stable** | `graph-compose-templates` | The shared, family-neutral template layer — `BrandTheme` tokens (`core.theme`), neutral header bricks (`core.identity`), text helpers (`core.text`), shared widgets (`core.widgets`). |
| `com.demcha.compose.document.templates.cv.*` | **Stable** | `graph-compose-templates` | Layered CV family — `CvDocument` data, components, widgets, presets. |
| `com.demcha.compose.document.templates.coverletter.*` | **Stable** | `graph-compose-templates` | Layered cover-letter family. |
| `com.demcha.compose.document.templates.invoice.*` | **Stable** | `graph-compose-templates` | Layered invoice family — `ModernInvoice` on `InvoiceDocumentSpec`. |
| `com.demcha.compose.document.templates.proposal.*` | **Stable** | `graph-compose-templates` | Layered proposal family — `ModernProposal` on `ProposalDocumentSpec`. |
| `com.demcha.compose.document.templates.receipt.*` | **Stable** | `graph-compose-templates` | Layered receipt family — `ModernReceipt` on `ReceiptDocumentSpec`. First shipped in 2.4.0. |
| `com.demcha.compose.document.templates.rota.*` | **Stable** | `graph-compose-templates` | Layered rota (staff shift schedule) family — `CobaltRota` on `StructuredRotaDocumentSpec`. First shipped in 2.4.0. |
| `com.demcha.compose.document.templates.data.*` | **Stable** | `graph-compose-templates` | Family-neutral document data records (invoice / proposal / receipt / rota specs; the `data.schedule` records are deprecated since 2.4.0 in favour of `data.rota`). |
| `com.demcha.compose.document.backend.fixed.pptx` | **Experimental** | `graph-compose-render-pptx` | Marked `@Beta` at the package level — `PptxFixedLayoutBackend`, its builder, and `PptxFixedLayoutBackendProvider`. First shipped in 2.1.0. |
| `com.demcha.compose.document.backend.fixed.pptx.handlers` | **Experimental** | `graph-compose-render-pptx` | Marked `@Beta` at the package level — the `PptxFragmentRenderHandler` seam and its built-in handlers. |
| `com.demcha.compose.document.layout.*` | **Internal** | `graph-compose-core` | Marked `@Internal` at the package level. Engine surface. |
| `com.demcha.compose.engine.*` | **Internal** | `graph-compose-core` | Engine surface; not part of the public contract regardless of `public` keyword. `engine.render.pdf.*` ships in `graph-compose-render-pdf`. |

---

## 5. What we don't promise (anti-policy)

- **Pixel-stable PDF output across patch releases.** The layout engine
  preserves *structural* invariants (page count, fragment ordering,
  cell-content order) under semver, but pixel-exact rendering can
  shift by a few sub-pixels when PDFBox bumps, font metrics change, or
  a kerning fix lands. Layout regression tests (see
  `LayoutSnapshotRegressionExample` in the examples README) capture
  structure, not pixels; visual regression tests (`*VisualRegressionTest`)
  ship with calibrated `mismatchedPixelBudget` values rather than zero.
- **Bit-stable artefact bytes.** PDFs include creation timestamps,
  resource ordering hashes, and other metadata that can vary even when
  output is visually identical. Compare semantically, not by file hash.
  Deterministic PDF output, unless it is encrypted with a 256-bit key, is
  stable within one version: the default producer names the version, so
  unless you set the producer or leave it out, the bytes change with each
  release
  ([Comparing PDFs byte for byte](recipes/pdf-chrome.md#comparing-pdfs-byte-for-byte)).
- **Internal package shape across releases.** See § 1, tier Internal.
- **Sealed hierarchy permits' exhaustiveness across minor releases for
  Stable hierarchies.** See § 2. Switching on a sealed `CvSection`
  without a `default` branch *will* fail to compile cleanly on the next
  minor release that adds a new permit — by design.

---

## 6. References

- [ADR-0003 — API stability boundary and the `@Internal` marker](adr/0003-api-stability-and-internal-marker.md)
  — the mechanism side (how `@Internal` is wired up and the architecture
  guards that enforce it).
- [ADR-0004 — PDF fragment render handler SPI is public](adr/0004-pdf-handler-spi-extension.md)
  — a worked example of opening an Extension SPI seam.
- [ADR-0015 — Layered template architecture](adr/0015-layered-template-architecture.md)
  — the architectural justification for the layered template packages in
  § 4 ([ADR-0011](adr/0011-templates-v2-architecture.md) documents the
  removed classic predecessor).
- [`docs/templates/which-template-system.md`](templates/which-template-system.md)
  — the template naming history and the migration map for pre-2.0
  callers; this stability policy lives one level up and covers all
  packages, not just templates.
- [`InternalAnnotationCoverageTest`](../core/src/test/java/com/demcha/documentation/InternalAnnotationCoverageTest.java)
  and [`InternalAnnotationDocumentationTest`](../core/src/test/java/com/demcha/compose/document/api/InternalAnnotationDocumentationTest.java)
  — the architecture guards that fail the build if the package-level
  `@Internal` marker disappears from `document.layout` or the
  annotation's contract drifts from this policy.
- [`InternalEnginePackageMarkerTest`](../render-pdf/src/test/java/com/demcha/documentation/InternalEnginePackageMarkerTest.java)
  in `graph-compose-render-pdf` and its
  [twin](../render-pptx/src/test/java/com/demcha/documentation/InternalEnginePackageMarkerTest.java)
  in `graph-compose-render-pptx` — the same guard, module-local. The engine's
  coverage test can only reach classes on the engine's own classpath, so it
  cannot see `engine.render.pdf.*`; each module that may ship a
  `com.demcha.compose.engine.*` package enforces the marker in its own build,
  over a package list read from the source tree so a newly added package fails
  until it is marked.

---

*This page is maintained in lockstep with the public surface. When a
new public package lands, a sealed hierarchy gains a permit, or a
deprecation crosses its window, update §1 (tier matrix), §2 (sealed
policy if relevant), §3 (deprecation table), and §4 (package tier
lookup) in the same commit.*

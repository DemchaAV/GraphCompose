# Using Templates — author your own document

You have a preset you like. You want to render **your** content
(your name, your experience, your skills, your design tweaks). This
doc walks the `CvDocument` builder, the section types, and the
theme variants.

If you haven't read [quickstart.md](quickstart.md), do that first —
it sets up the conceptual model in 5 minutes.

> **Dependency.** These presets ship in the opt-in `graph-compose-templates` artifact (not
> bundled in `graph-compose`); add it, or use `graph-compose-bundle`. See the
> [README module table](../../../README.md#which-artifact).

---

## Table of contents

1. [The pieces you assemble](#the-pieces-you-assemble)
2. [Identity — name, contact, optional links](#identity)
3. [Section types](#section-types)
4. [Slots — main vs sidebar](#slots)
5. [Picking a preset](#picking-a-preset)
6. [Customising a theme](#customising-a-theme)
7. [Rendering — pageSize, margins, output](#rendering)
8. [Common patterns](#common-patterns)

---

## The Pieces You Assemble

<!-- doc-example: id=using-templates-pieces mode=method imports=com.demcha.compose.GraphCompose,com.demcha.compose.document.api.DocumentSession,com.demcha.compose.document.templates.api.DocumentTemplate,com.demcha.compose.document.templates.core.theme.BrandTheme,com.demcha.compose.document.templates.cv.data.CvDocument,com.demcha.compose.document.templates.cv.data.CvIdentity,com.demcha.compose.document.templates.cv.data.ParagraphSection,com.demcha.compose.document.templates.cv.presets.BoxedSections,java.nio.file.Path,java.util.List -->
```java
CvIdentity identity = CvIdentity.builder()
        .name("Jane", "Doe")
        .jobTitle("Backend Engineer")
        .contact("+44 20 7946 0958", "jane.doe@example.com", "London, UK")
        .build();

CvDocument cv = CvDocument.ofMainSections(identity, List.of(
        new ParagraphSection("Profile", "Ten years building document pipelines.")));

BrandTheme theme = BrandTheme.boxedClassic();          // optional override
DocumentTemplate<CvDocument> template = BoxedSections.create(theme);

try (DocumentSession document = GraphCompose.document(Path.of("cv.pdf")).create()) {
    template.compose(document, cv);
    document.buildPdf();
}
```

Three pieces:
- **`CvDocument`** — your content. Built via builder.
- **`BrandTheme`** — visual style. Use a shipped factory or build your own.
- **A preset** — orchestrates them into a page flow.

---

<a id="identity"></a>
## Identity — name, contact, optional links

Every CV starts with a `CvIdentity`. Two required pieces, links are
optional.

```java
CvIdentity identity = CvIdentity.builder()
    // Required: first + last (middle is optional)
    .name("Jane", "Doe")
    // .name("Jane", "Q.", "Doe")              // ← with middle name

    // Required: phone + email + address (none can be blank)
    .contact("+44 20 7946 0958",
             "jane.doe@example.com",
             "London, UK")

    // Optional: any number of labelled links
    .link("LinkedIn", "https://linkedin.com/in/jane-doe")
    .link("GitHub",   "https://github.com/jane-doe")
    .link("Portfolio","https://jane.dev")
    .build();
```

**No `.link(...)` calls?** Header just renders the phone / email /
address. Optional means truly optional.

**Label is a free string.** `"Behance"`, `"Substack"`, `"Etsy"`, anything.
The widget renders the label; the URL is the click target.

---

<a id="section-types"></a>
## Section Types

The `CvSection` sealed hierarchy has a small set of concrete
shapes. Each captures a structurally different content pattern, not
a visual flavour.

### 1. `ParagraphSection` — one block of prose

For Professional Summary, Profile, Objective, About Me.

```java
new ParagraphSection("Professional Summary",
    "Backend engineer with **5 years** of experience...");
```

Inline markdown (`**bold**`, `*italic*`, `_italic_`) is honoured.

### 2. `SkillsSection` — grouped skills

For Technical Skills and similar capability groups where the content
is naturally `category -> skills[]`.

```java
SkillsSection.builder("Technical Skills")
    .group("Languages", "Java 21", "Kotlin", "SQL")
    .group("Tools", "Maven", "Docker", "GitHub Actions")
    .build();
```

Keeping skills grouped means the same CV data can render as bullets,
a grid/table, sidebar chips, or compact inline rows depending on the
preset.

### 3. `RowsSection` — list of label/body rows with a decoration style

For Languages, Awards, Additional Information, Projects, anything
with "label: value" entries that is not a skill taxonomy.

```java
RowsSection.builder("Additional Information", RowStyle.PLAIN)
    .row("Languages", "English (Fluent), German (Intermediate)")
    .row("Work Eligibility", "Eligible to work in the UK and the EU")
    .build();
```

**Three decoration styles** — pick by what you want visually:

```java
RowStyle.PLAIN              // <b>Label:</b> body  (no bullet, single line)
RowStyle.BULLETED           // • <b>Label:</b> body
RowStyle.BULLETED_STACKED   // • <b>Label</b>
                            //   body (on second line, indented)
```

The same `RowsSection` type covers Additional Information and
Projects — pick the style that matches the visual density you want.

### 4. `EntriesSection` — timeline entries (title / subtitle / date / body)

For Education, Professional Experience — anything where you have a
list of items each with a title, subtitle, date, and description.

```java
EntriesSection.builder("Experience")
    .entry("Senior Engineer",      // title (bold)
           "Acme Payments",          // subtitle (italic, muted)
           "2022-Present",           // date (right-aligned)
           "Owned the settlement service...")    // body (paragraph)
    .entry("Engineer",
           "Bright Bank",
           "2019-2022",
           "Built the fraud-detection rule engine.")
    .build();
```

Blank fields collapse — a blank `date` removes the right column, a
blank `subtitle` drops the italic line, a blank `body` drops the
paragraph beneath.

---

<a id="slots"></a>
## Slots — main vs sidebar

By default, every section is placed in `Slot.MAIN` — the main
column. Multi-column presets read `Slot.SIDEBAR` separately.

```java
CvDocument doc = CvDocument.builder()
    .identity(identity)
    .section(summary)                              // → MAIN (default)
    .section(Slot.MAIN, skills)                    // → MAIN (explicit)
    .section(Slot.SIDEBAR, languagesSpoken)        // → SIDEBAR
    .sections(Slot.MAIN, experience, education)    // varargs → MAIN
    .build();
```

**Single-column presets** (`BoxedSections`, `MinimalUnderlined`,
`ModernProfessional`, `CenteredHeadline`, `BlueBanner`,
`EditorialBlue`, `ClassicSerif`) render only `Slot.MAIN`. `NordicClean`
and `CompactMono` also read `Slot.MAIN`, but lay it out as their own
two-column rail/body compositions. Sidebar content is silently dropped
— switch to a multi-column preset to render it.

If you don't use slots at all, your sections go to `MAIN`. Eight CV
presets print every section there. The other 18 print only the sections
they know, by English words in the title and most of them by the section
type too, and leave out the rest without an error. The
[recipe for Russian and Ukrainian](../../recipes/russian-and-ukrainian.md)
names the eight. The slot model is opt-in.

---

<a id="picking-a-preset"></a>
## Picking a preset

Nine shipped today:

| Preset | Visual signature |
|---|---|
| `BoxedSections.create()` | Centred letter-spaced name, pale-grey panel section banners, two-page friendly |
| `MinimalUnderlined.create()` | Centred name with thin rule, small spaced-caps section titles with accent rule, single page |
| `ModernProfessional.create()` | Right-aligned big slate-blue name, flat bright-blue bold section titles, dense single page |
| `CenteredHeadline.create()` | Centred spaced-caps name, optional job-title subheadline, full-width rules around contact and modules |
| `BlueBanner.create()` | Centred PT-Serif name, compact Lato body, blue full-width section banners between thin rules |
| `EditorialBlue.create()` | Centred uppercase masthead, optional job-title subtitle, blue editorial rules, compact skills table |
| `ClassicSerif.create()` | PT-Serif cover/detail layout, cream profile band, tan rules |
| `NordicClean.create()` | Barlow uppercase identity, teal profile band, tinted sidebar rail, compact main column |
| `CompactMono.create()` | Dark command-bar header, pale left rail, same-width right-column cards |

Each factory has a no-arg form (uses a sensible default theme) and
a `create(BrandTheme)` form (custom theme).

```java
BoxedSections.create()                          // default theme
BoxedSections.create(BrandTheme.boxedClassic())    // explicit
BoxedSections.create(myCustomTheme)             // your own
```

<a id="ats-friendly-presets"></a>
### ATS-friendly and design-first presets

Many applicant tracking systems read a CV with a PDF parser before a person
sees it, so every CV preset falls into one of two categories:

- **ATS-friendly** — validated for text extraction, section recognition and
  reading order using multiple independent PDF resume parsers. The showcase
  marks these with an "ATS-friendly" badge.
- **Design-first** — the layout is the point of the design: a sidebar,
  columns, a monogram. The text still extracts, but the layout costs a parser
  at least one of those checks, and the preset keeps its design rather than
  trading it away.

The badge is earned, not assumed. Each preset's showcase sample was read with
the OpenResume parser (pdf.js), ATS Reader (pdfplumber) and resume-parser-ats
(pdf-parse), last on 2026-12-25, and `CenteredHeadline` on 2026-12-27. It is
not a claim about every ATS product, and a document with different content can
parse differently.

| ATS-friendly preset | Known parser limitation |
|---|---|
| `BlueBanner.create()` | — |
| `BoxedSections.create()` | — |
| `CenteredHeadline.create()` | — |
| `ClassicSerif.create()` | — |
| `EditorialBlue.create()` | — |
| `Executive.create()` | — |
| `MinimalUnderlined.create()` | — |
| `ModernProfessional.create()` | ATS Reader does not recognise the multi-word headings "Professional Experience" and "Technical Skills"; the other two parsers do |

Every other CV preset is design-first.

### Presets that cap content

Three presets are compositions for a fixed amount of content rather than
layouts that grow with the document. Items past the cap are **not
rendered** — they do not move to a continuation page, and nothing in the
API or the produced PDF reports that they were dropped.

| Preset | Caps |
|---|---|
| `MonogramSidebar.create()` | 2 experience, 2 education, 7 skills, 3 projects, 3 additional-info rows |
| `SidebarPortrait.create()` | 2 experience, 2 education, 5 skills, 3 languages, 2 projects |
| `MintEditorial.create()` | 6 expertise labels, 6 skill bars (experience spans both pages in full) |

The caps are load-bearing, not a matter of taste: each of these presets
builds its columns as one atomic node — a row or a layer stack — that fits
a page whole or the paginator raises `AtomicNodeTooLargeException`. Lifting a
cap without teaching the preset to pick its own page boundaries turns a
CV that silently lost an entry into one that fails to render.

`SerifHeadline.create()` is a composition for a fixed amount of content
that caps nothing: it reproduces a specific one-page sheet, so a CV
longer than that sheet raises `AtomicNodeTooLargeException` instead of
losing an entry to a cap. Size the document to it — roughly five or six
roles with three or four highlights each, alongside the other blocks.

If the document's length is the author's rather than the template's,
pick a preset that paginates. `TimelineMinimal` splits its own columns
and carries every entry it is given onto as many pages as it needs.
`ProfessionalSidebar`, `TerracottaRail`, `OrangeOps`, `NavySidebar`,
`CharcoalGold` and `MidnightNavy` keep the sheet they were drawn as for a CV
that fits it, and carry a longer one onto more pages a whole role, project or
sidebar list at a time. `Panel` does the same, but cuts each card, a list
too, between its entries: both parts have a whole frame.
`SlateOrange` goes on a whole role or sidebar list at a time as well, and
keeps the degrees and the certificates together as one block. Its masthead
gets higher when a long name or many links need the room, on a CV of one
page too.

`NordicClean` also exposes preset-specific options because its
signature has a structural rail and three editable colour surfaces:
the accent rules/links/name underline, the rail fill, and the profile
band fill.

```java
NordicClean.create(
    BrandTheme.nordicClean(),
    NordicClean.Options.builder()
        .railSide(NordicClean.RailSide.RIGHT)   // skills rail on the right
        .accentColor(DocumentColor.rgb(40, 110, 120))
        .railFillColor(DocumentColor.rgb(244, 249, 249))
        .profileFillColor(DocumentColor.rgb(226, 244, 245))
        .build());
```

---

<a id="customising-a-theme"></a>
## Customising a theme

Themes are records made of four sub-records:

| Sub-record | What it controls |
|---|---|
| `Palette` | Colours (`ink`, `muted`, `rule`, `banner`) |
| `Typography` | Fonts + size scale (8 sizes + line spacing) |
| `Spacing` | Margins, padding, weights, gaps |
| `Decoration` | Bullet glyph, stacked indent, contact separator |

**Swap one piece, keep the rest:**

```java
// Navy palette, classic everything else
Palette navy = new Palette(
    DocumentColor.rgb(15, 34, 80),     // ink — primary text
    DocumentColor.rgb(90, 110, 150),   // muted — italic subtitles
    DocumentColor.rgb(120, 140, 180),  // rule — separator lines
    DocumentColor.rgb(220, 230, 240)); // banner — pale fill

BrandTheme navyTheme = new BrandTheme(
    navy,
    Typography.classic(),
    Spacing.classic(),
    Decoration.classic());

BoxedSections.create(navyTheme);
```

**Change a glyph** (bullet, separator):

```java
Decoration arrowDecoration = new Decoration(
    "▶ ",       // bullet glyph
    "  ",       // stacked-row second-line indent
    "  ·  ");   // contact-line separator

BrandTheme theme = new BrandTheme(
    Palette.classic(),
    Typography.classic(),
    Spacing.classic(),
    arrowDecoration);
```

**Change a font** (`Helvetica` instead of `PT Serif`):

```java
Typography sans = new Typography(
    FontName.HELVETICA_BOLD, FontName.HELVETICA,
    21.5, 8.5, 9.6, 9.2, 8.8, 8.4, 8.6, 1.4);  // sizes per role

BrandTheme theme = new BrandTheme(
    Palette.classic(), sans, Spacing.classic(), Decoration.classic());
```

For more recipes (compact spacing, alternative typography scales,
etc.) see [`cv/AUTHORS.md`](../../../templates/src/main/java/com/demcha/compose/document/templates/cv/AUTHORS.md).

---

<a id="rendering"></a>
## Rendering — pageSize, margins, output

Standard session-first API. The preset has a `RECOMMENDED_MARGIN`
constant that pairs visually with its design.

```java
float m = (float) BoxedSections.RECOMMENDED_MARGIN;  // 28pt for Boxed

try (DocumentSession session = GraphCompose.document(Path.of("cv.pdf"))
        .pageSize(DocumentPageSize.A4)
        .margin(m, m, m, m)
        .create()) {

    template.compose(session, doc);
    session.buildPdf();          // writes the file
}
```

Other output forms:

```java
session.toPdfBytes();        // byte[]
session.buildPdf(output);    // OutputStream
```

---

<a id="common-patterns"></a>
## Common patterns

### Conditional section (omit if data is empty)

```java
CvDocument.Builder b = CvDocument.builder().identity(identity);
b.section(summary);
if (!certificates.isEmpty()) {
    b.section(buildCertificationsSection(certificates));
}
CvDocument doc = b.build();
```

### Sidebar content

```java
CvDocument.builder()
    .identity(identity)
    .section(summary)                              // main
    .sections(Slot.SIDEBAR, skills, languages)     // sidebar
    .build();
```

Then render with a multi-column preset (when one ships) — sidebar
content is dropped by single-column presets today.

### Skip section title

The section's `title` is rendered by the preset. To suppress a
section title visually you'd need a preset that doesn't render it
(or write your own — see [authoring-presets.md](authoring-presets.md)).

### Persona-neutral content

Nothing in the API assumes a developer audience. A teacher's CV
looks the same — different strings, same builders:

```java
CvDocument.builder()
    .identity(CvIdentity.builder()
        .name("Maria", "Lopez")
        .contact("+34 600 000 000", "maria@example.com", "Madrid, Spain")
        // no .link() — Maria has no public profiles
        .build())
    .section(new ParagraphSection("About Me",
        "Primary school teacher with 12 years' experience."))
    .section(EntriesSection.builder("Teaching Experience")
        .entry("Lead Teacher Y3", "Colegio Santa Ana", "2018-Present",
               "Year-3 lead, mentored two NQTs.")
        .build())
    .section(RowsSection.builder("Languages", RowStyle.PLAIN)
        .row("Spanish",   "Native")
        .row("English",   "Fluent (CEFR C1)")
        .build())
    .build();
```

No GitHub, no Projects, no Tech Skills — and the API doesn't notice.

---

## Next step

→ Want a custom visual style on top of the v2 building blocks?
[**authoring-presets.md**](authoring-presets.md)

→ Reference for every recipe (change bullet, swap colours, …)
[`cv/AUTHORS.md`](../../../templates/src/main/java/com/demcha/compose/document/templates/cv/AUTHORS.md)

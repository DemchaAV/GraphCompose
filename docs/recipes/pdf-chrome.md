# PDF chrome: metadata, watermarks, headers/footers, protection

Everything *around* the body content — document properties, page-wide
watermarks, running headers and footers, encryption, clickable links,
and the outline panel — is configured through backend-neutral value
types in `com.demcha.compose.document.output` and applied with
`DocumentSession` mutators: `metadata`, `watermark`, `header`,
`footer`, `protect`. Backends that cannot honour a surface ignore it
(DOCX honours metadata and writes the text header and footer as a Word
header and footer; it skips the watermark and the outline bookmarks).
Rendering through a backend of your own? See
[which settings it reads](#which-settings-your-own-backend-reads).

## Document metadata

```java
import com.demcha.compose.document.output.DocumentMetadata;

document.metadata(DocumentMetadata.builder()
        .title("Q2 business report")
        .author("Jordan Rivera")
        .subject("Quarterly performance summary")
        .keywords("graphcompose, report, q2")
        .creator("GraphCompose Examples")   // defaults to "GraphCompose"
        .build());
```

The values land in the PDF information dictionary — visible under
*Document Properties* in any viewer.

### The default producer

By default a PDF names the GraphCompose version that made it as its
**Producer**, for example `GraphCompose 2.6.1`, whether or not you call
`metadata(...)`. When somebody sends you a PDF that looks wrong, its properties
say which version to try it with. What you set on the session decides:

| On the session | Producer | Creator |
|---|---|---|
| no `metadata(...)` | `GraphCompose <version>` | none |
| `metadata(...)` without a producer or creator | `GraphCompose <version>` | `GraphCompose` |
| `.producer("Acme Reports")` | `Acme Reports` | `GraphCompose`, or the one you set |
| `.producer(null)` | none | `GraphCompose`, or the one you set |
| `.creator(null).producer(null)` | none | none |

The **Creator** is written only once you call `metadata(...)`, so turning the
producer off for a document that had no metadata takes both `null`s:

<!-- doc-example: id=pdf-chrome-no-default-producer mode=method imports=com.demcha.compose.GraphCompose,com.demcha.compose.document.api.DocumentSession,com.demcha.compose.document.output.DocumentMetadata,java.nio.file.Path -->
```java
try (DocumentSession document = GraphCompose.document(Path.of("report.pdf")).create()) {
    document.metadata(DocumentMetadata.builder()
            .creator(null)     // metadata(...) would add "GraphCompose"
            .producer(null)    // no default producer
            .build());
    document.pageFlow(page -> page.addParagraph("Quarterly report"));
    document.buildPdf();
}
```

In a document of several sections (`GraphCompose.documents()`), the metadata of
the first section that has any is used for the whole file. State the opt-out
there, beside the title: on an earlier section it would win, and the title would
be lost.

Word and PowerPoint files name GraphCompose only once you call `metadata(...)`.
A Word file names one application and no producer: the creator, or the producer
when the creator is `null`. A PowerPoint file names the creator alone.

### Comparing PDFs byte for byte

Ask the PDF backend for deterministic output. It pins the dates and derives the
file's `/ID` from the metadata, so the same document gives the same bytes on
every run. The default producer holds the version, so those bytes **change with
every GraphCompose version**. To compare across versions, leave it out:

<!-- doc-example: id=pdf-chrome-deterministic-no-producer mode=method imports=com.demcha.compose.GraphCompose,com.demcha.compose.document.api.DocumentSession,com.demcha.compose.document.backend.fixed.pdf.PdfFixedLayoutBackend,com.demcha.compose.document.backend.fixed.pdf.options.PdfMetadataOptions -->
```java
try (DocumentSession document = GraphCompose.document().create()) {
    document.pageFlow(page -> page.addParagraph("Quarterly report"));
    byte[] pdf = document.render(PdfFixedLayoutBackend.builder()
            .deterministic(true)
            .metadata(PdfMetadataOptions.builder()
                    .creator(null)     // the options would add "GraphCompose"
                    .producer(null)
                    .build())
            .build());
}
```

- The metadata is set on the backend here, not on the session. If you want a
  watermark, headers, footers or viewer preferences, set them there too: see
  [which settings your own backend reads](#which-settings-your-own-backend-reads).
- Without `PdfMetadataOptions` a backend you build names the default producer. With
  them it writes what they state, and their own default producer is
  `GraphCompose + Apache PDFBox`, without a version.
- In `GraphCompose.documents()` the metadata comes from the sections, even with a
  backend you pass in: state the producer on the first section that has metadata.
- Leaving the producer out removes the version, not every difference: a later
  version may still lay out or write a document differently.
- A PDF protected with `keyLength(256)` differs on every run, since that
  encryption uses random values. With the default of 128 it does not.

## Watermark

A watermark paints on every page, text- or image-based:

```java
import com.demcha.compose.document.output.DocumentWatermark;
import com.demcha.compose.document.output.DocumentWatermarkLayer;
import com.demcha.compose.document.output.DocumentWatermarkPosition;

document.watermark(DocumentWatermark.builder()
        .text("DRAFT")
        .fontSize(96f)
        .rotation(45f)
        .color(DocumentColor.rgb(196, 153, 76))
        .opacity(0.12f)
        .layer(DocumentWatermarkLayer.BEHIND_CONTENT)   // or ABOVE_CONTENT
        .position(DocumentWatermarkPosition.CENTER)
        .build());
```

- **Layer** — `BEHIND_CONTENT` sits under the body; `ABOVE_CONTENT`
  paints on top of it.
- **Position** — `CENTER`, the four corners (`TOP_LEFT` …
  `BOTTOM_RIGHT`), or `TILE` for a repeated pattern across the page.
- **Image mode** — set `imagePath(...)` or `imageBytes(...)` instead
  of `text(...)` to stamp a logo.

## Running header and footer

Header and footer share the `DocumentHeaderFooter` type, targeted by
`zone`. Each zone has independent left / center / right text slots,
and the text supports the placeholder tokens `{page}`, `{pages}`, and
`{date}`:

```java
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentHeaderFooterZone;

document.header(DocumentHeaderFooter.builder()
        .zone(DocumentHeaderFooterZone.HEADER)
        .leftText("GraphCompose · Chrome showcase")
        .rightText("{date}")
        .fontSize(9f)
        .textColor(DocumentColor.rgb(112, 116, 128))
        .showSeparator(true)                 // rule between chrome and body
        .separatorColor(DocumentColor.rgb(224, 224, 224))
        .separatorThickness(0.5f)
        .build());

document.footer(DocumentHeaderFooter.builder()
        .zone(DocumentHeaderFooterZone.FOOTER)
        .centerText("Page {page} of {pages}")
        .fontSize(9f)
        .showSeparator(true)
        .build());
```

The flagship `BusinessReportExample` uses exactly this footer in a
real document — `"Confidential and proprietary"` on the left,
`"Page {page} of {pages}"` on the right, with a 0.5pt separator rule.

A slot is always one line, so a PDF does not draw a soft hyphen (U+00AD)
typed in it, and draws a no-break space (U+00A0) as an ordinary space.

### Reserving the zone's height

A zone's `height` positions its text; by default it takes nothing away from the
page's content area, so whether the body runs under the footer is decided by the
page margin. Ask for the space explicitly:

```java
document.footer(DocumentHeaderFooter.builder()
        .centerText("Page {page} of {pages}")
        .height(48f)
        .reserveSpace(true)
        .build());
```

The content area is inset to the **larger** of the page margin and the zone's
height — not their sum — so a zone that already fits inside the margin reserves
nothing and moves nothing. `DocumentSession.availableHeight()` reports the
reduced area, which is what a composition sizing itself against the page should
read.

Off by default, because turning it on can add pages to a document that was
relying on the overlap.

### Choosing the zone's font

A zone is typeset in `FontName.HELVETICA` unless it says otherwise. That
is standard-14 Helvetica, whose WinAnsi encoding has no Cyrillic, Greek,
Hebrew or Arabic — so a footer written in one of those scripts renders as
a row of `?`. Name the family the text needs:

```java
import com.demcha.compose.font.FontName;

document.footer(DocumentHeaderFooter.builder()
        .centerText("Стр. {page} из {pages}")
        .fontName(FontName.PT_SANS)
        .build());
```

In a PDF, a zone's text consults no fallback chain (the DOCX export cuts it
as it cuts body text). The PDF backend draws it in the family you named
alone and substitutes `?` for what that family cannot encode, even where
the family names a [fallback chain](font-fallback.md) that body text
follows — so the zone's family has to cover the script.
A [zone of nodes](#a-zone-nodes-in-the-band-not-text-slots) is drawn as body
text is, so in the PDF it follows the chain. Custom families registered
on the session are resolved here too. A family the session's font
library does not hold is drawn in Helvetica, and the render logs a
warning naming it (`render.pdf.header-footer.font`).

A zone's text and its separator are drawn opaque: a translucent
`textColor` or `separatorColor` is drawn at full strength, and the render
logs a warning with its alpha (`render.pdf.header-footer.opaque`). Each
warning is given once per zone and section — once per render for a
document of one section — for a zone drawn on at least one page; the
warning changes nothing drawn.

## A zone: nodes in the band, not text slots

`DocumentHeaderFooter` gives three text slots and three tokens. When the band
needs a badge, a link, a logo or a layout, register a **zone** instead: its
content is a node subtree, built per page from that page's `PageContext`.

```java
import com.demcha.compose.document.output.DocumentPageZone;

document.chrome().zone(DocumentPageZone.footer(36, page -> new RowBuilder()
        .gap(10)
        .addParagraph(p -> p.text("Confidential"))
        .flexSpacer()
        .addParagraph(p -> p.inlineChip("v2.4", ink, fill))
        .addParagraph(p -> p.text(page.number() + " / " + page.total()))
        .build()));
```

The subtree goes through the same layout and render path as the body, so the
fonts, the bidi reordering, the inline chips and the link annotations are the
ones the body already gets — the backends need no zone-specific code, and the
PPTX deck carries the band for the same reason the PDF does.

There are no placeholder tokens here and none are needed: `page.number()` and
`page.total()` are the values, and roman numerals, an offset or a different line
on the last page are ordinary Java in the same lambda.

- **`appliesTo(page -> !page.isFirst())`** decides which pages carry the zone.
  It is a separate question from numbering, so "no number on the cover, keep the
  logo" is one zone with a predicate rather than two zones.
- **A zone reserves its height by default** — the opposite of
  `DocumentHeaderFooter`, which cannot, because it has to keep rendering
  documents written before the flag existed.
- **A zone does not paginate.** Content that needs more than the declared height
  raises `AtomicNodeTooLargeException` naming the zone, rather than silently
  losing half of what it was given.

### The same zone in DOCX

A zone also exports to Word, as a real `w:ftr` part. One thing cannot be copied
across, though: a semantic export hands the node tree to Word and **Word**
paginates, so there is no page number to write. Ask for it as a node rather than
an `int` and both lanes can answer:

```java
document.chrome().zone(DocumentPageZone.footer(32, page -> new RowBuilder()
        .addParagraph(p -> p.text("Confidential"))
        .flexSpacer()
        .add(page.pageNumber())      // text in a PDF, a live PAGE field in Word
        .build()));
```

`page.number()` and `page.total()` stay available for fixed-layout output, where
they are real values — but they raise `UnsupportedOperationException` on a
semantic export instead of baking in a number that would be wrong on every page
but one.

## Protection (passwords and permissions)

```java
import com.demcha.compose.document.output.DocumentProtection;

document.protect(DocumentProtection.builder()
        .userPassword("preview")        // required to open
        .ownerPassword("change-me")     // required to change permissions
        .canPrint(true)
        .canCopyContent(false)
        .canModify(false)
        .canFillForms(true)
        .keyLength(128)
        .build());
```

Further toggles: `canExtractForAccessibility`, `canAssemble`,
`canPrintHighQuality`. The PDF backend maps these to PDFBox
encryption settings.

**Set an owner password whenever the permissions matter.** What each password is
worth:

| Passwords set | Opening the file | Permissions |
|---|---|---|
| user and owner | asks for a password | restrict whoever opened it with the user password |
| owner only | asks for nothing | restrict everyone without the owner password |
| user only | asks for the user password | restrict nobody: that password gives every right |
| neither | asks for nothing | cannot be relied on: some readers follow them, others give every right |

Use two different passwords: if both are the same, that password gives every
right. An empty password counts as none. Since 2.6.2 the PDF backend logs a
warning for each file it writes with a protection that has neither password.

### With a PDF backend you build yourself

Since 2.6.2 `session.render(backend)` applies the session's protection too:

<!-- doc-example: id=pdf-chrome-protect-own-backend mode=method imports=com.demcha.compose.GraphCompose,com.demcha.compose.document.api.DocumentSession,com.demcha.compose.document.backend.fixed.pdf.PdfFixedLayoutBackend,com.demcha.compose.document.output.DocumentProtection -->
```java
try (DocumentSession document = GraphCompose.document().create()) {
    document.pageFlow(page -> page.addParagraph("Quarterly report"));
    document.protect(DocumentProtection.builder()
            .userPassword("preview")
            .ownerPassword("change-me")
            .build());
    byte[] pdf = document.render(PdfFixedLayoutBackend.builder()
            .guideLines(true)
            .build());    // asks for the password
}
```

You can set it on the backend instead, with `protect(PdfProtectionOptions)`. If
you set both, the backend's is written, whole, as long as it is not weaker than
the session's. It is weaker when it

- leaves out a password the session set, or has another one,
- grants a permission the session denies, or
- has a shorter key.

Then `session.render(backend)` throws an `IllegalStateException` that names the
settings and writes nothing; a file already there stays as it was.

**A permission or key length you did not set counts with its default.** A session
with passwords only denies modifying, so a backend with `canModify(true)` is
refused, even with the same passwords. Set the same values in both places, or set
the protection in one of them only.

### In a document of several sections

A PDF made with `GraphCompose.documents()` has one protection for all its pages:
the first one a section's session sets, whole. Since 2.6.2, if no section sets
one, it is the one on the PDF backend you pass in.

Also since 2.6.2, it is compared, by the rules above, with the protection of every
other section and of the backend. If it is weaker than one of them, `toPdfBytes`,
`writePdf` and `buildPdf` throw an `IllegalStateException` that names the two
places, for example section 1 and section 3, and write nothing. Sections are
counted from 1, those without a protection included.

If your document is refused, set the same passwords, permissions and key length
everywhere, or set the protection in one place only: on one section or on the
backend, it covers the whole file.

### Where the password is not applied

Check these before you rely on a password: the file can come out without it.

- `backend.render(graph, context)` and `backend.write(graph, context)`, called
  without the session, know only the protection set on the backend.
- Other fixed-layout backends cannot apply it: `session.render(backend)` logs a
  warning on every render and writes the file without it. That includes a backend
  of your own that wraps the PDF one: pass the PDF backend itself to
  `session.render(...)`, or set the protection on the wrapped one instead of on
  the session.
- PPTX and DOCX files are never encrypted, whichever call writes them.
- Pictures carry no protection: `toImages(...)` and `toImage(...)` draw the pages
  of a protected document as if it had none, and whoever gets a picture sees the
  page. Up to and including 2.6.1 they failed when a user password was set.

## Which settings your own backend reads

The PDF and PPTX calls that take no backend, such as `buildPdf(...)`,
`toPdfBytes()` or `writePptx(...)`, use everything you set on the session that
their export can write.
When you build a PDF backend and pass it in, each setting is read from here:

| Setting | `session.render(backend)` | `GraphCompose.documents()` with a backend |
|---|---|---|
| metadata, viewer preferences | the backend | the first section that has any |
| watermark, `header(...)`, `footer(...)` | the backend | each section, for its own pages |
| [protection](#with-a-pdf-backend-you-build-yourself) | the backend, else the session | the first section that has one, else the backend |
| page zones | the session | each section, for its own pages |

Metadata, a watermark, headers and footers, or viewer preferences set in the other
place are left out of the PDF. Since 2.6.2 the log says so: a setting that is
missing from the place that is read is named once in a process, by its name and
never by its value. Nothing is logged if the place that is read has the setting
too; in `GraphCompose.documents()` one section with it is enough. The headers and
footers count as one setting.

A header or footer of the session with `reserveSpace(true)` still takes its space
from the page, since that is part of the layout, even when it is not drawn.

In `session.render(backend)`, any other fixed-layout backend, such as a
`PptxFixedLayoutBackend` or one of your own that wraps the PDF one, is given the
layout, page zones included, and none of the other settings: set the metadata,
watermark, headers and footers on that backend. The log names those that are set
on the session: a protection on every render; metadata, a watermark, headers and
footers, and viewer preferences once in a process for each backend class. It does
so even if you set the same on the backend, which the session cannot see.

## Clickable links

`DocumentLinkOptions` is a one-field record holding a validated
absolute URI. Three levels of granularity:

```java
import com.demcha.compose.document.node.DocumentLinkOptions;

// 1. Whole paragraph as a link — the addLink shortcut:
section.addLink("Project repository", "https://github.com/DemchaAV/GraphCompose");

// 2. A link run inside a longer paragraph:
section.addParagraph(p -> p
        .inlineText("Full details in the ")
        .inlineLink("online docs", new DocumentLinkOptions("https://demcha.io/graphcompose"))
        .inlineText("."));

// 3. Node-level: images and barcodes take .link(...) on their builders.
```

## Outline bookmarks

`ParagraphBuilder.bookmark(...)` materialises a PDF outline entry —
the navigable side panel in most viewers. `DocumentBookmarkOptions`
takes a title and a nesting level (`0` is a root entry; the one-arg
constructor defaults to root):

```java
import com.demcha.compose.document.node.DocumentBookmarkOptions;

section.addParagraph(p -> p
        .text("1. Executive summary")
        .bookmark(new DocumentBookmarkOptions("Executive summary", 0)))
       .addParagraph(p -> p
        .text("1.1 Highlights")
        .bookmark(new DocumentBookmarkOptions("Highlights", 1)));
```

Image and barcode builders accept the same `bookmark(...)` metadata.

Runnable showcase:
[`PdfChromeExample`](../../examples/src/main/java/com/demcha/examples/features/chrome/PdfChromeExample.java)
([rendered PDF](../../assets/readme/examples/pdf-chrome.pdf)) —
metadata, a diagonal DRAFT watermark, bordered header/footer with
page tokens, and a three-level outline, all in one A4 page.

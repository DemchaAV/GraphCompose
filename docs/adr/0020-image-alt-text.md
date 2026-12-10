# ADR 0020 — Image alt text: one optional string on the image node and the inline image run

- **Status:** Accepted
- **Date:** 2026-12-07
- **Authors:** Artem Demchyshyn

## Context

A document built with GraphCompose had no way to say what an image shows. A
screen reader reaching a picture in an exported Word file reads whatever the
export happened to put in the picture's description — today the word `image`
for a block picture in the flow and nothing for an inline one — and a Markdown
converter holding the alt text of `![alt](src)` had nowhere to put it.

Two node types carry raster images an author places: `ImageNode`, the block
image, and `InlineImageRun`, the image inside a paragraph. Both are public
records whose canonical constructors are part of the API, and the DSL builds
them through `ImageBuilder`, `RichText.image` / `imageLinkTo` and
`ParagraphBuilder.inlineImage` / `inlineImageLinkTo`.

## Decision

**Both records gain a trailing `String altText` component. `null`, empty and
whitespace-only mean no description and are stored as `null`; any other value is
stored stripped of leading and trailing whitespace.**

- `ImageNode` and `InlineImageRun` each keep their previous canonical
  constructor as an overload that passes no description, so every existing
  constructor call compiles and builds the same value as before.
- `ImageBuilder.altText(String)` sets it for a block image, which also reaches
  every `addImage(Consumer<ImageBuilder>)` form.
- `RichText.image`, `RichText.imageLinkTo`, `ParagraphBuilder.inlineImage` and
  `ParagraphBuilder.inlineImageLinkTo` each gain one seven-argument form, the
  six-argument one plus a trailing `String altText`. The six-argument forms
  delegate to it with `null`.
- The members are Stable, not `@Beta`, and new in 2.6.0.

## Rationale

**A string, not a value type.** A `(text, decorative)` value type could also
mark an image as decorative — Word's and PowerPoint's decorative flag, a PDF
artifact. Nothing asked for that, and it would cost a public type and a heavier
DSL for every author who only wants to describe a picture. A decorative flag can
be added later the same way as this one: another trailing component with
the previous canonical constructor kept, at the same cost to record patterns.

**Blank means none.** HTML gives `alt=""` its own meaning (decorative), but an
empty string is easy to pass by accident — an empty Markdown alt is far more
often an author who wrote none than a decision. Treating it as none keeps the
rule one sentence long, and leaves "decorative" to an explicit flag if it comes.

**No four-argument shortcuts.** `RichText.image(data, w, h, InlineImageAlignment)`
exists; a `RichText.image(data, w, h, String altText)` beside it would make every
existing `image(data, w, h, null)` call ambiguous, a source break that a binary
compatibility check cannot see. The same holds for `inlineImage`. The description
therefore goes only on the longest form, where it is the one new parameter. For
the same reason `InlineImageRun` gets no seven-argument constructor taking
`DocumentLinkOptions`: its six-argument pair already makes a bare `null` link
ambiguous, and a second pair would repeat that.

**On the use, not on the image data.** One logo placed twice can need two
descriptions, so the text belongs to the node that places the image, not to
`DocumentImageData`.

## Consequences

- **The model carries the description; no backend reads it yet.** A document
  exports to the same bytes with or without it, in PDF and in DOCX: the
  description reaches no output in this change.
- **Carrying it to the fixed-layout backends is a later change.** PDF and PPTX
  draw from layout fragments, not nodes, so the text has to travel through
  `ImageFragmentPayload` and, for inline images, `ParagraphImageSpan` before
  either can write it.
- **DOCX writes it later**, into the picture's `wp:docPr` description. The DOCX
  export reads the nodes directly and needs no fragment carry; until then its
  field ledger lists `altText` on both records as a known gap.
- **PDF waits for tagging.** A PDF description is the `/Alt` entry of a
  `/Figure` structure element, and the PDF backend writes no structure tree yet.
  PowerPoint's description (`p:cNvPr/@descr`) follows the fragment carry.
- **Record patterns over these records need the extra component.** A
  constructor call compiles unchanged, but a deconstruction pattern such as
  `case ImageNode(var name, ...)` lists every component, so it gains
  `altText` — as it did when `anchor` was added.
- **Whitespace is `Character.isWhitespace`.** A non-breaking space is not
  whitespace there, so a description of only non-breaking spaces is kept.
- **Out of scope:** `InlineSvgRun` (whose icon text the DOCX export already
  writes as the picture's description), charts, barcodes, block SVG and
  watermark images. Each can take a description additively if asked.

*Update, 2026-12-10 (2.6.0).* The carry and the DOCX side have landed.
Layout carries the description into `ImageFragmentPayload` and
`ParagraphImageSpan` (#1146). The DOCX export writes it as the picture's
description (`descr`) on both `wp:docPr` and `pic:cNvPr`, for a picture in the
flow, a floating one, one in a page zone and one among the words (#1147); a
picture without alt text is written as before. The PDF still writes no `/Alt`,
which waits for tagged PDF, and PPTX writes no `p:cNvPr/@descr`, although the
carried text reaches both backends' handlers. Per backend, in full:
[Image alt text](../architecture/backend-capability-details.md#image-alt-text).

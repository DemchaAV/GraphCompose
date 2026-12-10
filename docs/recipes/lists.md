# Lists: bullets, markers, and nesting

`addList` builds a semantic list node — items plus a marker policy —
instead of hand-rolling indented paragraphs. It lives on every flow
container (`pageFlow`, `module`, `section`), with a varargs shortcut for
the common case and a full `ListBuilder` lambda for everything else.

## Quick lists

```java
section.addList("Crisp vector output", "Deterministic layout", "Snapshot tests");
```

`addList(String...)` and `addList(List<String>)` render bulleted items
with the default `•` marker. Leading raw markers in the input
(`"- item"`, `"• item"`) are stripped by default so data from mixed
sources normalises cleanly; switch that off with
`normalizeMarkers(false)` when the prefix is intentional.

## Configured lists

```java
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;

section.addList(list -> list
        .name("Highlights")
        .textStyle(DocumentTextStyle.builder()
                .fontName(FontName.HELVETICA)
                .size(10.5)
                .build())
        .itemSpacing(3)          // gap between items, in points
        .lineSpacing(1.5)        // gap between wrapped lines of one item
        .items("First highlight", "Second highlight", "Third highlight"));
```

`align(TextAlign...)`, `padding(...)`, and `margin(...)` round out the
block-level controls — the same `DocumentInsets` conventions as every
other builder.

## Markers

```java
import com.demcha.compose.document.node.ListMarker;

section.addList(list -> list.dash().items("Dash-marked item"));
section.addList(list -> list.noMarker().items("Markerless row"));
section.addList(list -> list.marker(">").items("Custom prefix"));
section.addList(list -> list
        .marker(ListMarker.custom("✓"))   // explicit ListMarker value
        .items("Tick-marked item"));
```

`bullet()`, `dash()`, and `noMarker()` are shortcuts over
`marker(ListMarker)`. A custom marker can be any string; a trailing
space is added automatically. For markerless lists,
`continuationIndent("  ")` sets the prefix used only on wrapped
continuation lines, keeping hanging indents readable.

## Hanging indent

By default the marker is part of the item's text, and a wrapped line is
indented with a run of spaces wide enough to clear it. A whole number of
spaces rarely equals a bullet, so those lines land a little past the
first line's own text — about 2.9pt at the default style, which reads as
ragged in a CV or a report.

`hangingIndent(true)` replaces that with a marker column and a content
column, so every visual line of an item starts at the same place — the
first, the ones it wraps onto, and the ones that continue on the next
page:

```java
section.addList(list -> list
        .bullet()
        .hangingIndent(true)
        .markerGap(6)              // points between marker and text
        .items("A long item whose wrapped lines all begin directly "
               + "beneath the first word of its own first line."));
```

```
•  A long item whose wrapped
   lines all begin directly
   beneath the first word…
```

The marker is measured, so a bullet, a dash and `=>` each get the column
they actually need; `markerGap` defaults to 4pt. A markerless item takes
no marker width and no gap — it starts flush, rather than at an inset
with nothing in it. Nested lists indent as an outline: a child's marker
starts where its parent's *text* starts. `CENTER` and `RIGHT` align text
inside the content column and leave the marker where it is.

It is off by default and stays off; existing lists are untouched.

> **In DOCX, the top level's column.** PDF and PPTX honour this in full. A
> DOCX list exports the same either way — the same Word list, or the same
> paragraphs for rich items and drawn markers, with the same text and nesting.
> Its top level takes the column the layout set
> the marker in, the marker's width and the gap — its text and wrapped lines
> stand where the page puts them — where the gap covers what Word may set the
> marker wider, by half a point past it — the default 4pt gap does after a
> bullet. A list that nests items, and a marker the gap does not clear, keep a stated
> column, and a marker that holds a chip, draws a picture beside its text, or has a
> space at either end keeps a space after it. See [DOCX export](docx-export.md).

## Nested lists

`addItem(label, body)` opens a child scope: every `addItem` inside the
callback adds a child of that item, recursively. Unset depths fall back
to a built-in marker cascade (`•` → `◦` → `▪` → `·`), and
`markerFor(depth, marker)` overrides the marker for one depth:

```java
import com.demcha.compose.document.node.ListMarker;

section.addList(list -> list
        .name("Roadmap")
        .markerFor(1, ListMarker.dash())
        .markerFor(2, ListMarker.custom("*"))
        .addItem("Engineering", eng -> eng
                .addItem("Document engine", engine -> engine
                        .addItem("Nested lists")
                        .addItem("Composed table cells"))
                .addItem("Backend SPI", spi -> spi
                        .addItem("DOCX semantic backend")))
        .addItem("Documentation", docs -> docs
                .addItem("Migration guide")
                .addItem("Published ADRs")));
```

Precedence per depth: an explicit per-item marker wins over
`markerFor(depth, ...)`, which wins over the cascade. Mixing flat
`addItem(String)` and nested `addItem(label, body)` on the same builder
is supported — flat items become depth-0 leaves and source order is
preserved.

## Numbered lists

`numbered()` numbers a level `1.`, `2.`, `3.`; `numbered(format, prefix, suffix)`
picks the numeral and the text around it, `start(n)` the first number, and
`numberedFor(depth, …)` numbers a deeper level:

<!-- doc-example: id=lists-numbered mode=method -->
```java
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.node.ListNumberFormat;

try (DocumentSession document = GraphCompose.document().create()) {
    document.pageFlow(page -> page
            .addList(list -> list                       // 1. 2. 3.
                    .numbered()
                    .hangingIndent(true)
                    .items("Clone the repository", "Run the build", "Open the report"))
            .addList(list -> list                       // (d) (e)
                    .numbered(ListNumberFormat.LOWER_ALPHA, "(", ")")
                    .start(4)
                    .hangingIndent(true)
                    .items("Fourth clause", "Fifth clause"))
            .addList(list -> list                       // 1. i. ii. 2.
                    .numbered()
                    .numberedFor(1, ListNumberFormat.LOWER_ROMAN, "", ".")
                    .hangingIndent(true)
                    .addItem("Install", steps -> steps
                            .addItem("Download the archive")
                            .addItem("Unpack it"))
                    .addItem("Configure")));
}
```

The formats are `DECIMAL`, `LOWER_ALPHA`, `UPPER_ALPHA`, `LOWER_ROMAN` and
`UPPER_ROMAN`. Every list counts on its own — two lists, even adjacent ones, never
continue each other's numbers — and so does every sub-list, from its own `start`.
An item with a marker of its own, and a task, takes no number.

Lay a numbered list out with `hangingIndent(true)`: the numbers at one depth then
share one marker column, so the text of `9.` and `10.` starts at one x. Without
it, the number is a prefix on the item's first line.

## Task lists

`addTask(checked, content)` adds an item whose marker is a drawn box, ticked or
not, sized from the list's text style. A drawn marker needs `hangingIndent(true)`;
without it the layout refuses the list with an `IllegalStateException` that says
so.

<!-- doc-example: id=lists-tasks mode=method -->
```java
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;

try (DocumentSession document = GraphCompose.document().create()) {
    document.pageFlow(page -> page
            .addList(list -> list
                    .hangingIndent(true)
                    .addTask(true, t -> t.plain("Write the release notes"))
                    .addTask(false, t -> t.plain("Tag the release"))
                    .item(i -> i.checked(false)
                            .rich(t -> t.plain("Announce it ").bold("after the tag")))));
}
```

Seed the task's content with `plain(...)` on the builder it is handed, not
`RichText.text(...)`, which is a static factory and leaves the item empty.
`item(i -> i.checked(...))` makes any item a task, with whatever else an item can
hold.

## Items that hold blocks

`item(i -> …)` builds one item in full: its text, its marker, the **blocks** it
holds and its sub-items. Blocks are what a flow takes — paragraphs, a table, an
image, a list of their own — and sit in the item's text column, under its text and
above its sub-items. The column is narrower than the page: a block that takes the
width it is given wraps to it, and one of a fixed width that does not fit, such as a
table of fixed columns, is refused as it is in a padded section.

<!-- doc-example: id=lists-item-blocks mode=method -->
```java
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.image.DocumentImageData;
import java.nio.file.Path;

try (DocumentSession document = GraphCompose.document().create()) {
    document.pageFlow(page -> page
            .addList(list -> list
                    .numbered()
                    .hangingIndent(true)
                    .item(i -> i.text("Install")
                            .blocks(b -> b
                                    .addParagraph("Run the installer, then restart.")
                                    .addTable(t -> t.autoColumns(2)
                                            .headerRow("System", "Package")
                                            .row("Windows", "setup.msi")
                                            .row("macOS", "setup.pkg"))
                                    .addImage(DocumentImageData.fromPath(Path.of("assets/installer.png")), 240, 120))
                            .subItems(s -> s.numbered()
                                    .addItem("Check the version")
                                    .addItem("Sign in")))
                    .item(i -> i.text("Configure")
                            .blocks(b -> b.addList("Proxy", "Licence key")))));
}
```

A list among the blocks is a list of its own, numbered from its own start; a
sub-list of the same list goes in `subItems(...)`, which keeps the numbering. The
list's `itemSpacing` separates the item's text, each block and the next item, and
the blocks break over pages as any block does. Only the blocks are kept from the
callback: settings of the section it is handed — padding, fill, keep rules — are
not.

## Numbered, task and block items in other outputs

PDF draws the numbers, the boxes and the blocks the layout places. In **DOCX**
they are real Word lists: a numbered depth is a Word list level of the same format
and start, so the numbers are Word's own. That holds where Word counts as the page
does — among other conditions, decimals up to 65535, letters from 1 to 780 and Roman
numerals from 1 to 3999; any other numbered list, such as one numbered past those
ranges, is written as the text of its numbers, a paragraph per item. A
task's box is the picture the page draws, not a Word content control, so Word does
not tick it. An item's blocks are written after its paragraph, in the column Word
sets the item's text in, with no number of their own. **PPTX** draws numbers and
boxes from the same fragments as the PDF; a list holding blocks has not been
checked there yet. The details per backend are in
[Numbered and task lists](../architecture/backend-capability-details.md#numbered-and-task-lists)
and [List item blocks](../architecture/backend-capability-details.md#list-item-blocks).

## Styled items inside cards

A list is an ordinary block node, so it composes with the usual section
chrome — soft panels, accents, spacing:

```java
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;

section.addSection("Checklist", card -> card
        .fillColor(DocumentColor.rgb(248, 244, 234))
        .cornerRadius(8)
        .padding(DocumentInsets.of(10))
        .addList(list -> list
                .marker("✓")
                .itemSpacing(2)
                .items("Tests green", "Docs updated", "Changelog entry")));
```

For bullets that are *drawn shapes* rather than text glyphs (diamonds,
stars, rating dots), use inline shape runs instead — see the
[rich-text recipe](rich-text.md).

Runnable showcase:
[NestedListExample](../../examples/src/main/java/com/demcha/examples/features/lists/NestedListExample.java)
(depth cascade, per-depth overrides, mixed flat/nested authoring).

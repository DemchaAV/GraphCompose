# DOCX export: the semantic backend

PDF is GraphCompose's fixed-layout output — every fragment lands at exact
coordinates. DOCX is different on purpose: it is a **semantic export** that
walks the document graph and writes editable Word content — Word paginates
it, and re-flows it after an edit. It reads the resolved layout only for
what Word cannot work out itself (see "Measured geometry"). Use it when
the recipient needs to *edit* the document; use PDF when pixels must match.

## Exporting a session

```java
import com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend;

try (DocumentSession document = GraphCompose.document()
        .pageSize(595, 842)
        .margin(DocumentInsets.of(36))
        .create()) {
    document.pageFlow().name("Flow")
            .addParagraph(p -> p.text("Hello Word"))
            .addTable(t -> t
                    .columns(DocumentTableColumn.auto(), DocumentTableColumn.auto())
                    .row("R1C1", "R1C2"))
            .build();

    byte[] docx = document.export(new DocxSemanticBackend());
    // or write straight to disk:
    document.export(new DocxSemanticBackend(), Path.of("out/report.docx"));
}
```

`export(backend)` returns the DOCX bytes and also writes the session's
default output file when one was given to `GraphCompose.document(path)`;
the two-argument overload targets an explicit path.

**Dependency note:** the DOCX backend ships in the
`io.github.demchaav:graph-compose-render-docx` artifact, which brings Apache POI
transitively. Add that one dependency to export DOCX — consumers who only render
PDF never pull POI.

### Reusing a backend, and threads

A `DocxSemanticBackend` starts every export from nothing, so one instance can export any
number of documents one after another — including after an export that threw. It holds the
running export's state in its own fields, so it is not for two threads at once: create one
per thread. `session.buildDocx(...)`, `writeDocx(...)` and `toDocxBytes()` take a new backend
for every export and need nothing.

### Byte-identical output

For reproducible builds and byte-level tests, pin the package's clocks:

```java
byte[] docx = session.export(DocxSemanticBackend.builder()
        .deterministic(true)                  // or deterministic(Instant) for your own date
        .reportSink(report -> System.out.println(report.notes()))
        .build());
```

The package's created / modified dates and every zip entry's time are pinned, so the same
document exports to the same bytes on every run on one platform, at the same default instant
the PDF and PPTX backends pin. Across platforms the bytes still differ where Apache POI ends an
XML declaration with the platform's line separator — in `word/document.xml`, `styles.xml`,
`numbering.xml`, `settings.xml` and `docProps/app.xml`; a chart's embedded workbook is written
with plain line breaks on any machine. Embedded fonts are deterministic either way:
their obfuscation keys are derived from the font. Off by default, because a document's
creation date is real metadata.

## What maps 1:1

| Document node | DOCX output |
|---|---|
| Paragraphs | Word paragraphs with alignment, font, size, colour (a translucent one with its transparency, as Word's text fill — see "Translucent colours"), bold/italic/underline; inline runs preserved; a `\n` in the text is a line break (`w:br`), which Word would otherwise read as a space; a table cell's `text("a\nb")` stays one line, as the page sets it; a character the page draws nothing for — a control such as a tab or a bell, a soft hyphen, a zero-width space, one of private use — is not written either, where the file held a question mark for most controls, the direction marks and joiners kept; a margin below zero on a paragraph, a list or a block round them sets its text out past that side in the flow as far as the page does — in a table cell, a panel's included, as far as the cell's text and no further, and the report names what is held back; a row's first child the page sets out past the row's left edge starts at it, named; a `bulletOffset` of spaces is an indent — the wrapped lines (`FROM_SECOND_LINE`), the first (`FIRST_LINE`) or all of them start that far in, measured in the paragraph's style as the page measures it; a prefix with letters in it is not written, but the wrapped lines still start after the spaces the page covers it with; no prefix is applied to a paragraph written over the flow, as one of an overlay's left-and-right pair, as a badge's initials, or in a header or footer; the report names a prefix's letters, and the room a prefix sets lines in by where a path that writes none leaves it out and it moves a line — on the paragraph, or in a header or footer on the zone's note. A session reads markdown unless told not to (`markdown(false)`): it sets a paragraph of plain text's emphasis marks as the style of the text they mark, a heading line bold (the first three levels larger), and drops its marks; the export writes the text as the page sets it — read line by line through the page's own parser, one run a piece in the face, family, colour, tracking and size the page sets it in, `**Java**` a bold run reading `Java`, a linked paragraph's pieces in one link, Word's outline listing a heading by the text written — wherever it writes a paragraph, a page zone's and a badge's included (a badge's initials counted as the page sets them, and written in the flow where they stand in two faces or as a heading, as initials in two runs' faces are). The page's laid-out lines decide it: the pieces are written where those lines hold their letters in their faces, families, colours and tracking, at their sizes — an auto-sized paragraph's read at the size the page fits it to, a heading at its multiple of it; a session that reads no markdown has its marks written as they stand, and text the parser changes nothing of, an underscore inside a word, is written as it stands too. A paragraph composed in a table cell takes only lines that set its pieces so. The page sets a markdown heading in a line as tall as the paragraph's own and draws its letters past it; written in that exact line, Word cuts their tops on screen, and the report names a heading written taller than its line. The faces are the page's: where the session reads markdown its parser starts every piece from the paragraph's face and adds its emphasis to it, so a bold paragraph's `Senior_Engineer` is written bold and its `*word*` bold italic, as the page sets them — an underlined or struck-through paragraph's emphasised pieces taking the emphasis face alone. A paragraph whose lines are not read — with no layout, composed in a table cell whose text, as authored or as the page reads it, no line of its table carries, or a page zone's the layout shows none of — or that the page sets in other letters than its text, as Arabic, which the page shapes before it reads the marks, or that the parser reads into nothing — a lone `*`, an empty bullet item; `***`, a rule; a line set four spaces in, a block of code — which the page sets as nothing, is written as authored, marks and all, and the report names it, saying where the lines are not read that whether the page reads its marks is not measured, where the page's parser drops one. An auto-sized paragraph (`autoSize`) is written at the size the page fits its text to, read off the layout's lines, on every path that writes a paragraph: a run with a style of its own keeps it, as on the page, and a prefix is measured at the fitted size. Where the lines do not tell it — none are read, they are in sizes that do not say which is the paragraph's, or the paragraph is added at more than one place, which the page fits at each apart — the text is written at its style's size, and the report says the fitted size is not measured, on the paragraph or, in a header or footer, on the zone's note. LibreOffice breaks a badge's initials wider than the square inscribed in its disc, at any size, and hides what wraps; an auto-sized badge, which fills its disc, meets this too. A body paragraph the layout moves to a new page keeps the space the layout leaves above its text there — its own top edge, the edges of the containers opening with it, and the gap before it where the gap did not fit at the foot of the page above — as an empty line that tall before it, kept with it, since Word drops a paragraph's space above at the top of a page and keeps a line's height; the rest of the space owed stays above that line, so Word breaks the page where it did, and the gap between the paragraph's lines comes off the line as it would off its space above. A stack of one layer is in the flow: the paragraph opening one does the same, with the stack's own edges, though not the layer's offset in the stack, up or down, which is named and not written. So does the first paragraph of a band of layers the layout moves to a new page, in the flow, in a stack of one layer or in a section, a backdrop drawn before it or not: the band's own edges, its room above that paragraph and the edges of the containers opening with it (measured: a band with a 14pt margin, one with a backdrop laid first, one nested in a stack of one layer with that margin, and one in a section with a 10pt margin each stood that much high in Word and LibreOffice; held, each stands where the page sets it, within a point, the backdrop where the page draws it). A title and its dates an overlay sets as one line do the same, the room above the line inside the overlay held with its edges (measured: such a pair in a stack with a 14pt margin, in the flow or opening a band, stood 14pt high in Word and LibreOffice; held, within 0.1pt of a paragraph moved so); one whose text the page sets above its overlay's top is left as it was. A paragraph in a table cell or any other overlay is left to its container, and a list's items to their list (see Lists) |
| Lists | Real Word lists: a `numbering.xml` definition per list, `w:numPr` on each item, and the authored marker as the level's text. Nesting is a list level, so Enter continues the list and Tab demotes an item. An item the page reads as markdown is written as the page sets it, as a paragraph is. A list the layout moves to a new page — in the flow, a stack of one layer's included, or first in a band of layers opening its page — keeps the space the layout leaves above its first item there, its margin, its padding and the edges of the containers opening with it, as an empty line that tall before it, kept with it, as a body paragraph does; a wrapped first item takes the gap between its lines out of that line (measured: a list with a 14pt margin stood 14pt high in Word and LibreOffice, one padded 10pt or opening a section padded 10pt 10pt, one opening a stack of one layer or a band with a 14pt margin 14pt; held, each within 0.1pt of a paragraph moved so). See "What a list becomes" below for the kinds that stay plain paragraphs |
| Tables | Word tables, one cell per cell. Each cell states its own padding, on all four sides, so a row is as tall as the page draws it: as `w:tcMar`, and above and below partly in its paragraphs. Word and LibreOffice give every cell of a row the largest top and bottom margin of any cell in it, so a row's cells are written with its smallest, and the rest of a cell's padding above and below is space above its first paragraph and below its last (measured: a row whose day cells were padded 5.5pt above and 10.25pt below beside a label padded 0.75pt stood 60.3pt tall in both editors, where its tallest cell came to 46). A cell opening with a table has no paragraph above it to hold its padding, and a cell in a vertical merge has its bottom edge in another row: these keep their margins, and the row's comes down no lower than the largest of them. Word gives the row's other cells that margin too, so their text stands lower than the page sets it — the row as much taller where one of them is its tallest — and a kept bottom makes the row taller, each by as much as the kept margin passes theirs, which the table's report note names from a tenth of a point (`cell padding`; measured in Word 16, beside a cell padded 12pt that opens with a table, a cell padded 2pt and centred in its row has its text 5.3pt lower; beside one padded 12pt spanning two rows, 9.6pt lower). A row is written in whole twips, and one whose cells' lines or whose written height are rounded up stands taller than the page's by the rounding: what each row is written taller by is carried to the rows under it on its page, and a row takes the whole twips it and the rows above it come to off its bottom margin once they reach half a twip, as far as that margin holds, so the rows do not creep lower row after row (measured: `ConsultingInvoice`'s item rows, written 607 twips where the page makes them 606.6, stood a fiftieth of a point lower with every row in Word and LibreOffice, its long variant's last rows 0.56pt low in Word; carried, within 0.27pt in Word). A row written shorter than the page carries nothing — it stands no shorter in either editor, and given a twip back stood a step of Word's 0.12pt grid lower — and a row holding a cell whose content the export does not read (one built from a node, or a text cell holding a picture or a line Word sets at its own height) where no text cell beside it sets the row, a row in a vertical merge, and a row written taller by more than its rounded parts can come to, half a twip each, are left as they are; a header row Word repeats on each page is counted once, on its first page. A cell's padding above and below gives up the room Word makes for the table's horizontal rules — half of a rule between two rows to each, the lower row's rule where the two differ, the rule above the table and the one below it whole to their row — which the page does not (measured: a 0.75pt rule made each row 0.75pt taller). Padding thinner than its share gives what it has; Word sets each cell at its content and, on each side, its padding or its share where that is more, and the row at its tallest cell, so a row stands taller where a cell of text then needs more than the page's height — by that much, which the report names, added up for the table (`cell rule`; measured in Word and LibreOffice on Windows against the same table unruled, to a tenth of a point: four rows with no padding, 3pt rules 15pt and 1pt rules 5pt; a two-line cell with no padding beside a padded one-line cell, each counted on its own). Cells built from a node, cells spanning rows and empty cells in rows held at the page's height are not counted; where the layout does not tell a row's height — a table composed in a cell, or no layout — the report names the most it can be. Each rule comes off as wide as Word draws it, in eighths of a point: a 0.7pt hairline is drawn 0.75pt wide (measured: taken off at 0.7, `EditorialProposal`'s tables and all under them stood a step of Word's grid lower). A cell's rule is written from two to ninety-six eighths of a point, the range of a line border's width. A rule is counted as both editors count it, two and a half twips an eighth rounded down (measured: one of 12.5 twips takes 12, one of 17.5 takes 17), and a rule between two rows is shared in whole twips, the row above it taking half rounded down and the row under it the rest; a cell's top and bottom margins are rounded to the twip together. Tables of one, two, three and six rows ruled at five, six, seven and nine eighths then take the page's height to within a step of Word's grid and to the twip in LibreOffice (measured). A row held at the page's height is written less its margins and those rules too — a rule and a half in the first row and the last, two in a table of one row — since both editors read a row's written height as its cells' content (measured: held less one rule, a table ruled at 0.75pt stood 0.46pt taller in its first row and 0.36pt in its last). A row between two others is written less the rest of its own rule above it and half that of the cell under it, one rule where the two are ruled alike, and any row less the most one of its cells takes, its margins and those rules together (measured: held less its own rule alone, a row ruled at 0.5pt over one ruled at 1.5pt stood half a point taller in Word, and all under it half a point lower). LibreOffice makes room at the edge between two rows for the heavier of their rules, where Word makes it for the lower row's: under a row ruled heavier than it, a row and all under it stand the difference lower there (measured: under a 1.5pt row, 0.5pt rows stood 1pt lower in LibreOffice on Windows and LibreOffice 24.2, and where the page sets them in Word). A cell that holds nothing but an empty line — a row that is only a rule, its thickness the empty cell's font — has that line cut to the room its row leaves it, the page's row less the cell's own margins and border: the page draws the rule's borders across the line, and Word and LibreOffice keep them outside it and grow the row (measured: `CobaltRota`'s two rules under a 0.9pt border stood 0.9pt taller each). A line with letters, a picture or a paragraph border of its own keeps its height. A table that states no rule is written with the engine's default 1pt black rule, as the page draws it, not left on Word's thinner grid. Its `textAnchor` becomes `w:vAlign` and the paragraph's `w:jc`, with the engine's default — the vertical middle, on the left — where Word's is the top, so a line beside a taller neighbour sits where the page puts it and an amount column stays right-aligned. A text cell whose lines are at least as tall as its face's own is written at a least height, as a paragraph's are (see "Line height"): Word and LibreOffice stand a least line's baseline its face's descent above its foot, which is where the page sets it, so its row keeps the cell's padding as its margins and its lines grow with its text. A row of exact text cells is moved by its margins to stand its text where the page sets it: the page sets a cell's line its face's ascent below the line's top, Word an exact line's baseline four fifths of the way down it, so every cell's top margin is made smaller and its bottom one as much larger — or the other way — by the least any of its cells calls for, no further than the margin holds, and each cell's text moves with its room, set at the top, the middle or the bottom, while the row keeps its height (measured on exact lines: a line of 8pt Poppins stood 0.58pt low in Word and 0.55pt in LibreOffice, of Lato 0.24 and 0.25pt high; moved, within 0.04pt and 0.09pt). A least cell calls for no more than its rounding, so in a row with one the margins move by as little, and an exact cell beside it is left the rest of its call, for its position and its lines' heights below. Not a row holding a composed cell, whose paragraphs their own writers seat where they can, nor a row the layout did not measure, nor one in a vertical merge or whose cells call for opposite ways; a least call under a tenth of a point is left. What the margins leave of a cell's call is moved by its text's position where that is half a point or more, as a paragraph's is: LibreOffice moves raised text further than it is raised, by up to half as much again, which from half a point up is less than what is left. Less, from a tenth of a point, is moved by the height of the cell's lines: each written shorter and the space after it taller by as much, or the other way as far as that space holds, which keeps the cell's content as tall and each line's top where it was, and moves the text four fifths of the difference in both editors — where every paragraph of the cell is one line, in a face whose letters the export reads (not a standard face it does not embed), and its letters stay clear of the line's top and foot, where Word cuts them on screen (measured: `CobaltRota`'s staff names, beside the day cells its chips are composed in, stood 0.25pt low in Word, 0.2pt in LibreOffice on Windows and 0.19pt in LibreOffice 24.2; so, within 0.08pt in all three, every row its height; the line alone written shorter shortened a row whose tallest content it was by as much in LibreOffice 24.2, which holds a row to its cells' content). LibreOffice sets a vertically centred cell's content as if its first paragraph had no space above it, so a cell padded more above than its row's smallest stands its text up to half that difference higher there (measured: 3pt above it stood the line 1.5pt high). A cell with no style of its own is set in the engine's default cell face rather than the document's Normal. A cell's lines are one paragraph with line breaks; when its style's `lineSpacing(...)` is above zero and it has more than one line, they are a paragraph each, with the spacing after every line but the last, since Word has no space between the lines of one paragraph but a taller line. A column sized to its content gives its text a point more than the page gives it, so the editor's font substitute cannot wrap its widest cell: out of its text cells' margins, on the side their text does not lean on — the right where it is set left, the left where it is set right, half from each where it is centred — so the column stays as wide as the page sets it and its rules stand where the page draws them (measured: widened instead, `ClassicInvoice`'s line items stood every rule right of the description column 0.98 to 1.05pt right of the page's in Word and 0.96 to 1.06pt in LibreOffice; held in the margins, within 0.12pt in Word and with the table's other rules in LibreOffice, every line breaking where it did in both). A cell spanning more than one such column shares its margin among them. A composed cell keeps its margins — a paragraph in it may run past its text into them, which Word would cut off at the cell's edge — and what a column's cells do not hold — beside a composed cell, or where a cell's padding on the side it gives from, less the inner half of its rule as Word draws it, is thinner than the point (each side thinner than half of it, centred), as a line an editor's face sets wider would otherwise run onto the rule — widens it, its right end and what stands right of it that much further right, named (`right end`; `OrangeOps`'s aside headings, their accent rules 1pt longer in Word). The width is written when the document states one or every column is fixed; otherwise Word sizes the table — see "What falls back". A table breaks across pages where the layout breaks it: every row the layout placed on a page that holds it is kept whole (`w:cantSplit`) — but the row of a one-row table of paragraphs kept with what follows (see Sections / containers) — `repeatHeader(n)` rows repeat on each page (`w:tblHeader`) and stay with the row under them. A body row taller than its page, which the layout places whole on a page of its own and the PDF cuts at the page's edge, is written free — neither `w:cantSplit` nor held at the height the layout gave it — so Word and LibreOffice break it across pages themselves; a repeated header row taller than the page still fails the layout ([Table rows](../architecture/backend-capability-details.md#table-rows)). Where a body row does not fit on an empty page with the header rows, the page can leave the header alone at the foot of a page and open the next without a copy, but the file still marks the header to repeat there and to stay with that row. Two tables in a row — rows included, since a row is carried as a table — are kept apart by a paragraph a tenth of a point tall, holding the rest of the gap between them: an editor joins two tables with nothing between them into one. A table or a row the layout moves to a new page keeps its own top edge there, as the page does — written as a line that tall, kept with it, since Word drops a paragraph's space above at the top of a page — while the gap between it and the block before stays at the foot of the page above, where it fits there. Below a table no paragraph carries that gap, and it is written as space above the line instead, less what a border below the table reaches into it: both editors drop it where the line opens a page they break to and keep it where they break the page elsewhere, or an edit above moves the block up its page (measured: a row 12pt down a new page after a table with 4pt between them stood 3.7pt high in Word and 4pt in LibreOffice 24.2 once the page grew to hold both, the gap lost; with it above the line, within 0.3pt of the same document laid out on that page in both). The reach of the moved block's own top border and text hanging below a panel above do not come out of that gap, as they do in the flow, so such a block stands up to that much lower there (not measured). A block with no edge of its own there gets a line a twip tall for the gap, which keeps it apart from the table above in place of the separator. Where a page with margins of its own opens a Word section with the line (see "Margins that change from page to page"), the gap is not written: both editors keep a section's first space above, which stood the row the gap low there, and the section's break fixes the page anyway. The line takes no more room in the flow than the space it holds: seven documents of the fidelity corpus, their page made half as tall again, drew the same to the pixel in Word and LibreOffice 24.2 with the line as with the line taken out and its height and its space above written as plain space between the two blocks. A gap the layout carries onto the new page, because it did not fit at the foot of the page above, is held there with that edge, as above a painted row or a panel the layout moves to a new page (measured: `MeteredInvoice`'s closing row, its 12.4pt gap carried onto its page, stood 13.0pt high in Word and 12.8pt in LibreOffice 24.2; held, within 0.7pt). One the layout runs on past the page it opens has no place of its own there to measure, and holds its own edge alone. A table, a row or a panel opening a band of layers the layout moves to a new page holds the band's own top edge there with its own — the band's margin and the room it leaves above the block — while the gap before the band stays at the foot of the page above (measured: each, opening a band with a 14pt margin, stood 14pt high in Word and LibreOffice, the margin left on the page above; held, within 0.1pt of the same block moved to a new page in the flow). A table's margin is its indent and the space round it, and its padding on the sides holds its rows in as the page draws them: its left side is in the indent too, and both are out of the room its columns are given |
| Composed cells (`DocumentTableCell.node(...)`) | Written by the same writers that write that node anywhere else, so a cell built from an image, a list or a table carries it. A nested table is a real `w:tbl` followed by the paragraph Word requires a cell to end with — a hairline, which the paragraph written next in the cell takes over, so no empty line opens under the table, and whose mark is hidden where it is left at the cell's end holding nothing and no space, since LibreOffice lays it out — and takes the width of the column it sits in, less its own margins and padding — the column's, not the one the page gives it, because the layout reports a composed cell's content under the owner's path. Its fixed columns are written where every column is fixed; where one is `auto`, the editor divides the width among them (measured: Word and LibreOffice on Windows alike, half the cell each for two), and the report names it (`TableNode`) |
| Inline chips (`inlineCode(...)`, `inlineChip(...)`, `highlight(...)`) | The chip's fill becomes the run's own `w:shd`, in a paragraph and in a list item alike. Its shape does not travel — see "What a chip keeps and loses" below |
| Images | Embedded pictures at the node's declared size. One contained in its box (`fitToBounds`, `CONTAIN`) is embedded at its fitted size, half the room it leaves above and below written as the space round its paragraph and half at its side as its indent; in a band the room below is its paragraph's own, as the band measures what it owes below from the box. In the flow, in a row's cell and held in by an alignment it stands in the box's middle, as the page draws it. In the flow, the margin and padding above and below are the space round the picture's paragraph; on the left they are not written, and the report names them, as it does a barcode's and a page reference's sides. A picture in the flow, a stack of one layer's included, or first in a band of layers there, that the layout moves to a new page keeps the space the layout leaves above it there — its margin, its padding, the room above it in its box, the edges of the containers opening with it and the gap before it where the gap did not fit at the foot of the page above — as an empty line that tall before it, kept with it, as a body paragraph does. So do a barcode and a page reference, in the flow and first in a band opening its page (measured: each, with a 14pt margin, stood 13.7 to 14pt high in Word and LibreOffice 24.2, and a page reference first in a band with a 12pt margin 11.7pt; held, within 0.3pt). A picture drawn beside its text is fitted to its box with its padding in it, which the report names too |
| Links and anchors | A `linkTarget` becomes a `w:hyperlink` — a relationship for an address, `w:anchor` for one of the document's own anchors — and a run's own link wins over the paragraph's — in a list item as much as in a paragraph. An `anchor(...)` becomes a bookmark wrapping that paragraph's text, named as Word requires; on a section, container, table or image it wraps everything the block wrote, from the start of its first paragraph to the end of its last, so a link to a block lands on its first line; a section or a container written as a layer stack's column wraps what it writes the same way, from a block of it an earlier layer's stand-in holds, written there first, to the last it writes. A block that writes no paragraph — a section, a container or a layer stack's column of drawings alone, whose drawings stand in a paragraph of a block holding it, in the one nearest them or in one written on their page — is bookmarked at the start of the paragraph its first drawing is anchored in, the drawing on the earliest page and highest on it: Word keeps a drawing on its paragraph's page and moves it with that paragraph, so a page reference reads the page the block starts on and goes on reading it once the text above is edited, and a link goes to that page (measured in Word 16, fields updated, and LibreOffice 24.2: a block on page 2 read 2, and 3 with a page put in ahead of it, where the file had held no bookmark and the reference a fixed 2). A block that draws nothing, one whose first drawing stands on a page nothing is written on, and one composed in a table's cell, whose drawings its table draws, have no bookmark, and the report names the anchor: a link to it points at none, and a page reference to it is written as the number it reads. Two anchors that clean to one name, or to a name a suffix gave another, stay two bookmarks; one anchor two nodes declare is one bookmark, the last the file writes one for — the node the page sends a link to and reads a page reference's page from, where that node writes a paragraph to mark — and the report names the anchor, the nodes counted off the document, two cells of one table two of them, and a node of a kind of the caller's own counted where the layout registers it. An anchor in a table's header row the page repeats is drawn again on each page it repeats on, and the page sends a link to the last of them; the file holds the row once, where the table starts, which a link goes to and a page reference reads once Word updates it (measured: the bookmark on page 1, a reference written as 5 reading 1), and the report names it. A `bookmark(...)` outline level becomes Word's own `HeadingN` style, which is what puts the paragraph in the Navigation Pane, the outline view and a generated table of contents. The style states the outline level and nothing else, so the paragraph keeps its own formatting. The role comes from what the document declared, never from how big the text is |
| Rows | A one-row table spanning the content width — or only its columns, where fixed columns leave part of the row empty — so editors keep the side-by-side layout. The row's slots become the column grid when they are weights, an even split or fixed columns; fixed columns that add up to less than the row leave the rest of it empty, the last one at its own width and the table no wider than its columns, so its text wraps where the page wraps it; the gap and the row's padding ride in the neighbouring column and come back out as that cell's margin; a cell holds whatever its child is, written as it is anywhere else. The row's `verticalAlign` is every cell's `w:vAlign`, so a child shorter than the row sits at its middle or bottom as on the page — a table of contents' leader on its entry's baseline. Beside a spacer that grows, a one-line paragraph Word sets wider than the page — a size it states to the half point, a 9.75pt date set at 10 — takes that room out of the spacer's column, since Word cuts off text at a cell's edge: the paragraph before the spacer widens to the right, and the row's last paragraph after it widens to the left and is set right in its cell, ending where the page ends it; what the spacer cannot give, and the line of a paragraph after the spacer that does not end the row, is named (`right end`). A row composed in a table cell (`DocumentTableCell.node(...)`), which the layout places nowhere, that the page divides by what its children measure — an arrangement other than `START`, a spacer that grows, an auto column — takes its columns from where its paragraphs' lines start, the table having laid them out, a spacer where the page spreads the room between them; one holding a child those lines do not place — a picture, a shape, or a spacer in a row of stated columns, which gives it a slot of its own — or written inside a panel or another table in its cell has its columns sized by Word to their text, and the report names it. The row is kept whole across a page break, as the layout keeps it. A row is held at least as tall as the page makes it inside a painted panel, and anywhere its tallest child is a drawing Word holds nothing of in its cell — a badge beside a heading. A section or other container in any cell — a row's, a table's, a panel's — that pulls its first line up with a negative top edge writes that one-line paragraph as much shorter, its text seated where the page sets it — no more than the room above its letters, as Word draws an exact line's text only inside the line. A row that paints its box — `fillColor`, `stroke`, `borders` — is a panel holding its columns (see "What a panel keeps and loses" below): a table of one cell carrying the fill and borders, its margins the row's padding as a panel's are, and in it the columns as a table of their own, without the padding; a corner radius squares, and is named (`corner radius`), and what of its borders above and below Word draws past its box is taken, or named, as a panel's is. A row composed in a table cell, in a page zone's line, in a band of overlapping layers or where a stack's column measures the space round it to its text, with a padding below zero or a column hanging into it, or with a margin below zero above or below it or at a side in a cell, is written as its columns alone, its paint in the report (`row paint`); in the body a row bleeding past the margin is its panel |
| Sections / containers | Children written in order. A timeline with its markers on the rail (`markerOnRail()`) lays each entry's body out in the header row's content column, below the row; the body is written in the flow, indented to that column where the page puts it. A container with a fill, per-side borders or a uniform stroke is a one-cell table carrying them, its padding as the cell's margins, so a card keeps its panel — see "What a panel keeps and loses" below. A `keepTogether()` or `keepWithNext()` block the layout placed on one page stays on one page in Word too (`w:keepLines` + `w:keepNext`, and a row that may not split for a panel). In a table cell — a row's column, a panel's cell — such a block keeps its lines together and nothing with the next: Word reads keep-with-next on the paragraph a cell opens with as keeping the whole row with what follows its table, and holds no keep across a break inside the row, so there those keeps did nothing else; a row of columns, which may not split, keeps the block whole (measured: `ObsidianInvoice`'s info cards, kept together in a row's two cells, went with the footer divider under them to the next page in Word, 17 lines below the page's; without keep-with-next in the cards, they stood on their page). The paragraph between two tables in a cell still keeps with the next table: Word does not read it as the paragraph the cell opens with, even after the table the cell opens with (measured: a row at the foot of a page stayed there either way). A table of one row in the body kept with what follows — a row of columns — whose cells hold paragraphs alone is written with a row that may break: LibreOffice reads a one-row table whose row may not break as a table that may not split, and keeps such a table with nothing (measured: `EditorialProposal`'s page-two masthead stood at the foot of page one in LibreOffice, and all of page two 45 to 47pt high; freed, it opens page two in LibreOffice, Word set it there either way, and moved down to straddle the foot of page one it went to page two whole in both). A row holding a table keeps `w:cantSplit`: the keep chains a cell's own paragraphs, not the rows of a table in it, which the table writer holds instead — every row the layout placed on a page that holds it, but the row of a one-row body table of paragraphs all kept with the next, which is taken back off it above — so a table in a kept block is held by both writers at once, neither knowing of the other (see Tables). Four writers decide which rows are given it, so no one rule says which rows carry it: a table's rows get it where the layout placed each row on a page that holds it; a row written as a table gets it where the layout placed that row; a block written as a panel gets it on its own row where the layout put the block on one page and it either asks to be kept together or is a row or a shape container; and the pass above then takes it off a one-row body table of paragraphs all kept with the next, whichever of the three put it there. Where the export splits a table — a panel cut at its pages, or a body table cut for a page's own margins — the second part is copied with its rows' flags, so a copied row carries what the original was given rather than anything decided for it. Both cuts run before the pass above, which sees each copy: a panel's it leaves alone, that cell holding a table where the pass frees only cells of paragraphs, and the copied rows of the inner table it never reaches at all, reading the body's tables alone; a body table's copy it judges like any other. The chain reaches inside a row only as far as its cells' own paragraphs, so what `w:cantSplit` adds there is a row Word cannot end a page inside: a cell of more than one paragraph — a plain cell is a paragraph a line where its style sets a line spacing and it holds more than one line (see Tables), and a composed cell holds whatever it is given — or a cell of a table. A table composed in a cell is held by neither the chain nor the table writer, having no row of its own in the layout: what holds it there is the row it stands in, where the layout placed that row. Measured at the foot of a page, for a block that fits there and for one the layout moved to the next page whole: a block kept together holding a table, a kept block holding one row of several lines, a table composed in a cell, a painted panel holding a table, a band, a shape container, a stack holding a table, a block kept with the next, a painted panel kept with the next holding a table, and a panel kept together holding rows of an icon beside a label, whose icons Word sets where the page draws them — ten shapes, twenty documents, which the fidelity corpus holds as `synthetic-<shape>_fits_at_the_foot` and `synthetic-<shape>_moves_to_page_2` — each stood whole in Word 16.0.20527 and in LibreOffice 24.2, with no group and no row broken, and all but one on the page the layout set it on, in both editors. The one is the band whose second layer the page sets on the last line of its first: the export writes that layer as a paragraph of its own under the band, as its report says (`overlapping layer`), so the band is a line taller in both editors, and where it only just fits at the foot it moves to the next page whole. A first measurement had LibreOffice move six more of the first nine and took its taller table rows for the cause; those documents were set in the session's face, which the export does not embed, and the LibreOffice 24.2 they were measured in set it in a wider face of its own, breaking the cells' text onto two lines. Set in a face the export embeds, LibreOffice holds each of the six where the layout does. Of the 1116 blocks the export held on one page in the 71 documents its corpus had when they were counted — 214 in the body, 902 in a cell or a row's column, layer stacks and shape containers among them as well as the two keep flags — 20 hold a table, 338 hold a band or a container, and none holds a table composed in a cell (two of the documents at the foot of a page, added since, hold one each). Across those 71 documents, all 685 layer stacks and shape containers the layout placed are on one page, and no row a keep chain reaches, in any of the corpus's 68 tables of more than one row, lacks `w:cantSplit`; 56 one-row tables do carry keeps without it, from those four writers between them. A box with no paint is only its contents, so a `fixedWidth` narrower than the column is not written: its paragraphs and lists run the column's width, as a panel's in a table cell do, and the report names it. Under an alignment wrapper, or as a layer of a band, the box is held in to where the page placed it. A painted section's bleed is not written: its fill and borders stop at its box, and where the page bleeds it — in the flow it lays out page by page, the body and the panels in it — the report names it. A line drawn as a shape holds no keep: its drawing is anchored in a paragraph of a block holding it, or near it, a page can end between it and the next block, and in that same flow the report names the keep it loses. A layer stack, a shape container, a canvas or an alignment wrapper in the flow is kept on its page as a block kept together is (`w:keepLines` on each paragraph, `w:keepNext` on all but the last), since the layout moves it to a new page whole: told nothing, Word set the first lines of a stack of one layer, a shape container, a canvas and an alignment wrapper the page moved down at the foot of the page above, and the first layer of a band of two, in Word and LibreOffice alike. In a table's or a panel's cell they are the row's, which keeps or breaks on its own terms. A shape container or a canvas the layout moves to a new page in the flow, and a layer stack written as side-by-side columns there or first in a band opening its page, keeps the space the layout leaves above it there in an empty line kept with it, as a paragraph does — a shape container its margin and the room above its text, so its outline is placed from where its text stands; a wrapped first paragraph takes the gap between its lines out of that line (measured, each with a 14pt margin: a canvas and the columns stood 13.7pt high in Word and LibreOffice 24.2, a shape container's text 27.3pt with its outline past the foot of its page; held, within 0.3pt). |
| Spacers | An empty paragraph a tenth of a point tall, which Word keeps; the rest of the spacer's height is the space above the next block, or below this paragraph when a table follows. A spacer shorter than that tenth — a width anchor of no height, as `Panel`'s and `PanelLetter`'s cards open with — has its line reach past it by the rest, which the space below takes, as it takes a line hanging below a block, and what it cannot take is named (`space above`): taken nowhere, the line stood every card a tenth of a point taller in Word. A spacer in the body the layout moves to a new page with the gap before it, because the gap did not fit at the foot of the page above, holds the space the layout leaves above it there — that gap, and the edges of any containers opening with it — in its line, which Word keeps at the top of a page where it drops the space above. So does a spacer opening a stack of one layer, or a band of layers, which the layout moves to a new page whole: the space the layout leaves above it there is held in its line, less, in a stack of one layer, its layer's offset, which is named. It is kept with what follows it in the stack, which Word would otherwise set at the new page's top with the spacer left at the foot of the page above. A spacer's own margin and padding are not written, and the report names them — except below the lowest block of a band, or of a layer another resumes after in its column, where the space is measured from the page, the block's own margin and padding included |
| Page breaks | Explicit Word page breaks; at the foot of a nearly full page a break's line is 0.1pt tall (see "Page breaks") |
| A node kind of your own (a `DocumentNode` with its own `NodeDefinition`) | The export cannot write the kind itself, but where its definition lays the children it lists out as a composite (`PreparedNode.composite`), the layout places each of them and the page prints them, so they are written in its place, as an unpainted container's are: one after another inside its margin and padding (a fixed width it states is not written, and not named), with the space the layout sets between the first two that each stand whole on one page, kept on one page in the body where the page sets them side by side or over one another on one page and, written one after another, they fit a page. The export knows a node the layout placed only by its place — its name or kind and its index — so it writes the listed children where the layout placed a node at each of their places and none beside them; a definition that lays out other nodes of the same kinds and names there has the listed ones written. The shapes it paints itself in built-in payloads are drawn where the page puts them. The report names, at its kind, the nodes written in its place, and that they are written one after another where the page sets them side by side or over one another (`APPROXIMATED`). A kind that lists no children, whose definition lays out a node at another place than those it lists — one that paints what it holds itself lays out none —, that is composed in a table's cell (`DocumentTableCell.node`), where the layout gives what a cell holds no place of its own, or that is exported with no layout (no definition registered) is not written, and the report says so (`DROPPED`, or `APPROXIMATED` where it paints a shape) |

Page geometry (size, margins and orientation — a page wider than it is tall is stated as
landscape) and session metadata (title, author, subject, keywords) carry into the Word
document as well, with the metadata's creator as the package's `Application`, or its producer
where the creator is `null` (by default `GraphCompose` and its version). A Word file names
one application and has no producer; a producer the metadata states of its own, other than the
application written, is named in the report.

Page backgrounds (`session.pageBackgrounds(...)` — a full-page tint, a sidebar column, a
band) are painted behind the text of every page. Word colours a page in one colour only, so
each fill is a rectangle anchored to the page in the section's header, behind the text —
Word draws a header's shapes on every page that header is shown on, and the rectangle is in
each header the section has, the first page's and even pages' included. A section without a
header gets an empty one, against the page edge, to carry them. That header is a point
tall, and on a page whose top margin is narrower than that the margin is written negative,
so Word holds the body at it rather than moving it down under the header; LibreOffice still
moves the first line down about 3pt, since it gives a header a height of its own however
little it holds. A section of one page gets that header too, though its fills would fit in the
body: a page an editor adds past it — Word setting the document on a line more, or a user
typing — is painted by the header, where fills anchored in the body paint the first page alone
and leave a sidebar CV's white text on a white page. The seven sidebar CVs of the fidelity
corpus pay for that page with the LibreOffice shift: their lines stand 2.77 to 3.08pt low by
the median and 3.99pt at the furthest, measured in LibreOffice 24.2, and the Linux LibreOffice
baseline records it. Word sets them where it set them before: no line of the seven moves by
more than 0.12pt, one step of the grid Word rounds a line to, where two documents the change
leaves byte for byte the same moved by 0.12 and 0.36pt between two runs of the same Word.
An empty footer against the page's foot has the bottom margin narrower than its point written
negative in the same way the header's does. A two-column
layout still flows its columns one after the other in Word, so a column fill can stand
beside text that is not its column's.

## Fields, and when they update

Everything that states a page number is a Word field rather than text, so it stays right
when the reader edits the document:

| Where | Field | Updated by |
|---|---|---|
| a page zone's `pageNumber()` | `PAGE` | the editor, every time it lays the pages out |
| a page zone's `pageTotal()` | `NUMPAGES`, or `SECTIONPAGES` in a multi-section document | the editor, every time it lays the pages out — except LibreOffice, which does not update `SECTIONPAGES` (measured: the first of two sections, grown to three pages, read "3 / 2") |
| `{page}` and `{pages}` in a text header or footer | `PAGE` and `NUMPAGES` / `SECTIONPAGES`, with Word's roman or alphabetic switch for those number styles | as the two rows above |
| a table of contents' page numbers, `addPageReference(...)` | `PAGEREF` to the anchor's bookmark, as a hyperlink | LibreOffice on every layout (measured: a field whose stored number was replaced by 99 showed the real page); Word when fields are updated — F9, or printing with field updates on — and when it saves the file as PDF, even with "Update fields before printing" turned off |

Measured in Word 16 and LibreOffice 24.2 with a page put in at the start of documents holding
every kind of field above: nineteen templates and samples whose footers state the page, one whose
table of contents refers to three headings, and two built for it — page fields in a page zone and
in a text header, a table of contents and a page reference in one; in the other, two sections and
a page reference from the first into the second. With no update, every page number and total in a
header or footer read the new pages in the PDF Word saved, and in LibreOffice's (read on the two
documents built for it and one of the samples) but for its `SECTIONPAGES`; every total did in
Word's own reading of its fields too. A page reference read its
anchor's new page in LibreOffice and in the PDF Word saved; in Word's own reading it kept the
number the file held until its fields were updated: a table of contents still read 2 and 3 where
its anchors now stood on pages 3 and 4.

A page reference from one section of a multi-section document into another stores no number:
each section is laid out on its own, so the page prints none there. Word, once it updates the
field, and LibreOffice show the page as the anchor's section numbers it.

Each field also stores a result, which is what a reader sees before an editor updates it
and what a text extractor finds: the page the layout resolved, and for a page total the
number of pages it laid out. A file therefore opens reading the same numbers as the PDF.

The export does not set `w:updateFields`, and marks no field to be updated (`w:dirty`). Either
makes Word ask, when it opens the file, whether to update "fields that may refer to other
files", and the update Word runs on a yes sets every page reference to 1 — the numbers the file
held right or not (measured in Word 16: `w:updateFields` on a file as exported and on one with a
page put in at its start, `w:dirty` on every field of the latter and on the page references
alone of the former; waited for, the numbers stayed 1). LibreOffice lays the file out the same
with either flag or none. A reader who adds pages in Word updates the page references with
select all and F9 (measured as a field update), or gets them right in a PDF Word saves.

A page reference to an anchor the export writes no bookmark for — a drawn shape's, or a
block's that writes no paragraph and whose first drawing no paragraph carries as its own, as a
section that draws nothing, one whose first drawing stands on a page nothing is written on, or
one composed in a table's cell (see the links and anchors row above) — is written as the text the page prints, a number no edit updates, and its report note
says so: Word turns a `PAGEREF` to a missing bookmark into "Error! Bookmark not defined." the
first time it updates. Each field is named after the bookmark its anchor was written under,
or taken back to its text, once the body is written, so a reference before its anchor is
settled too.

Every field the export writes names a bookmark the file holds. Measured in Word 16 and
LibreOffice 24.2, with the fields updated and again with a page put in at the start, each read
its bookmark's page and then the next — an anchor in a table's header row the page repeats reads
the row's first page, as the links and anchors row says — but for three cases:

- A page reference in a table's composed cell stores no number: the layout keeps no text for what
  such a cell holds. As a field, it shows nothing in Word until its fields are updated, and the
  page in LibreOffice. Where its anchor has no bookmark it is empty for good, though its report
  note says it is written as its number.
- LibreOffice reads a page reference as empty where its bookmark is named like one of its own
  numbering sequences: `Table` (measured as `table`, `Table` and `TABLE`), `Figure`,
  `Illustration`, `Drawing` or `Text`. Word reads the page.
- An anchored block that opens with a table right after another table — a panel under a layer
  stack's columns, say — is bookmarked from the paragraph Word keeps between the two tables, which
  stays with the table below it, to the block's last line. LibreOffice drops a bookmark opened on
  that paragraph, and a page reference to it reads "Error: Reference source not found"; one opened
  on an ordinary paragraph above a table, or closed on one below it, is kept. Word reads the page.

## Several sections in one document

A `MultiSectionDocument` — a cover in one page size, a body in another — exports to Word
the way it renders to PDF, one section of the file per session:

```java
try (MultiSectionDocument document = GraphCompose.documents()
        .section(cover)
        .section(body)
        .create()) {
    document.buildDocx(Path.of("out/report.docx"));
}
```

Each section keeps its own page size, orientation, margins, and the header and footer its
page zones (`session.chrome().zone(...)`) and text header and footer slots describe (see
below). Where Word
would behave differently left to itself, the export tells it what the PDF does:

- page numbers start again at 1 in every section, and a zone's `pageTotal()` is the
  section's page count (`SECTIONPAGES`), not the document's;
- a section with no header or footer of its own gets an empty one, since Word would
  otherwise repeat the previous section's;
- the metadata is the first section's that states any.

Word starts every section on an odd page once the document states different even and odd
pages, as it does for a page zone on some of them. So it adds a blank page before a section
whose section before it runs to an odd number of pages. Measured in Word on Windows, three
sections of one page each came out five pages; LibreOffice adds none. The report names each
section Word adds a page before (`page zone`), from the page count the layout gives the section
before it.

Styles, fonts and bookmark names are shared across the document, so a link in the cover
reaches an anchor in the body. `export(backend)` takes any semantic backend; one that
cannot combine sections refuses more than one.

### Margins that change from page to page

A Word section holds one set of margins. A page that `session.pageMargins(...)` sets against
other top and bottom margins than Word sets it with starts a section of its own with them,
where it starts between blocks of the body: the paragraph that ends the page before carries the
section's end, an explicit page break there becomes the section's break, a hairline between two
tables carries it there, and the first page's title-page header and footer stay with the first
section, as, in a document of several sections, does its page count from 1. Measured in Word
and LibreOffice on Windows — on pages of paragraphs, on a page after a page break, after a
table, between two tables and under a card's held margin — a page break into
a section with the later page's margins set every page where the page sets it, line for line;
one set of margins for the whole document ran a page with a larger bottom margin on past its
foot, 7 lines of 33 further. The report names the section (`page margin`): its page break is
fixed, so text an edit adds above it no longer runs onto that page.

Side margins stay the document's. The body is written against its width — a rule's length, a
panel's room — and the page sets its header and footer there, so a page whose side margins
differ is named and Word sets its text between the document's.

A section ends in a paragraph of the body. A page that starts among a table's rows splits the
table there: the rows from that one on are written as a table of their own, under copies of the
header rows the layout repeats on each page, and the hairline between the two parts ends the
section. Measured in Word and LibreOffice on Windows, every page holds the lines the layout sets
on it. The report names the split on the table (`page margin`).

A page that starts inside a panel the export cuts at the row of its table that page starts with
(*Over pages*, under *What a panel keeps and loses*) ends the section in the paragraph between the
two parts. That paragraph then breaks no page before itself, as the section's own break opens the
page, and stands under the part above it, so the page above must leave room for it under its last
row, above the bottom margin Word sets that page with, as well as for the borders the cut keeps
there; where the page has room for the cut and not for that paragraph as well, the panel is cut as
before and the page is named. In a section whose margins change, a panel's cuts are decided once
the section is written, before the document's page references are settled and its bookmarks kept:
a row holding a page reference leaves the panel uncut at that row's page and every page before it,
as any field does, though one whose anchor has no bookmark ends up as its number; so does a header
row holding a bookmark the export later takes out. A section whose header or footer counts its own
pages starts no Word section for a page's margins, and its panels are cut as in a section of one
set of margins. Measured in Word 16 and LibreOffice 24.2 on a card whose table runs over three
pages: with one set of margins, a top margin 54pt larger from page 2 on stood every line of pages
2 and 3 52.9pt high, and margins of 20pt from page 2 on ran the card onto five pages in Word and
four in LibreOffice; with the section at the cut, every line stands on the page the page sets it
on, lower by the cut's top border only. `ObsidianInvoice` is written so from page 2 on, its larger
foot there. With its line items repeated 3 to 11 times every line stands on its page in both
editors. Repeated 12 times, page 5 starts between its info cards and its footer divider, a page
break the editors place themselves, where the page places it: nothing in the cards keeps them with
the divider, and the divider holds its 13pt of space above it in a line of its own (see "What maps
1:1" and "What is skipped"). Where a page a panel runs onto is not cut and a later one
is, LibreOffice 24.2 sets the part after that cut with the earlier section's margins: it reads no
section's margins after a table it broke over a page itself. Word reads them.

A page that starts inside any other block — the lines of a paragraph, a panel not cut there —
does not start a section. Nor does a page that starts at a table's row where a cell spans rows
across it, where
only the header rows stand above it, or where a header row holds a bookmark or a drawing, which
the file can hold only once, or a numbered list item, which its copy would number on. A drawing
or a bookmark the export puts in a header row once the split is decided stays in the first part,
and the copy of the row leaves it out: a drawing no body paragraph on the table's first page
carries, such as a shape a header cell draws, or the bookmark of a block of drawings alone, marked
in the paragraph holding its first drawing. Nor does a page start a section at a table's row where
a header row or a row from that one on holds a page reference, which the export settles in the
paragraph it wrote it in once the body is written. A
page after one whose content reaches its foot, under a table or in its rows, starts none either,
as the line that would end the section has no room. Neither does a page of a
document of several sections whose header or footer counts its section's pages: Word would count
a section of its own apart. The report names each (`page margin`): on the block where there is
one, in one note naming every page that starts inside it; on the section, naming each of its
pages, where its page count would split; and by the page, `page N`, otherwise. Word sets those
pages with the margins in force.

## Finding out what the export could not carry

The export says what it drops — but it says it to the log, which a service generating
documents for other people cannot read. Pass a sink and the same information arrives as a
value, a `DocxExportReport` — Experimental in 2.5, as the sink constructor is; see
[API stability](../api-stability.md):

```java
var notes = new ArrayList<DocxExportReport.Note>();
session.export(new DocxSemanticBackend(report -> notes.addAll(report.notes())));
```

Each note carries a severity, what it was about, the authored node's path, and what it
means for the document. The path is the one the layout graph addresses the node by. What a
table's cell is composed of, which the layout lays out under its table, is named under the
table's path by its cell — `row[r]/cell[c]`, the row's index and the cell's among the cells
authored for that row, from 0, not its column in the grid where a cell before it spans columns
or one above spans rows into its row — so `Invoice[0]/Lines[2]/row[3]/cell[1]/Total[0]` is the
`Total` node in the second cell authored for the fourth row. A note about no one node names what
it is about instead: `page N`, and in a document of several sections `section N` or
`section N, page N`. A note about the whole document, such as the line closing it, has none. One
about a page zone or a node of one has none either, or names its section in a document of
several.
`DROPPED` means the page draws it and the document does not carry
it; `APPROXIMATED` means it is in the document as the nearest thing Word owns — a panel
that keeps its fill and loses its rounded corners. Neither is an error: an export that
cannot proceed throws, and the report is not how you find that out.

A note also names what a node was written as where that is not the kind of thing the node is,
since nothing in your own tree shows it: a divider written as a paragraph border
(see "What is skipped"); a layer stack written as the columns of a table or as a band of its
layers; a stack or a shape container written as one line its paragraphs share; a box of
nothing but drawing written as
drawing alone, with the room it took owed as space to the block after it; a container of a few
letters written as one drawn shape holding them; and a node laid over
the flow, written over it with its text where the page sets it — a paragraph in a text box, a
badge's letters in the shape drawn for them. Each is `APPROXIMATED` at
the node's own path, and is said whether or not the node loses anything else. Before, a box
written as a border said so only where the same box also lost a link or an outline entry, and
the other five were not said at the node at all — the words for them sat on the children the
node wrote, on its own drawing, or nowhere. A node written as the kind of thing it
is — a paragraph as a paragraph, a table as a Word table, an image as an inline picture, a box
as its contents or as a panel, a row as the one-row table with a hidden grid that is the only
thing Word has to set its children side by side — is not named for its form, and neither is a
`LineNode` written as a paragraph border, which is a line either way; what any of them loses is
still named. Nor is a node whose form follows from one above it that now says so: a layer
written as a column of its stack, a box inside a node laid over the flow, each part of a line
its layers share, a badge's own paragraph written as its letters. A shape container whose layers
are written in the flow names that itself (`shape container`), and a barcode and a chart have
named what they become all along.

The sink is called once, after the bytes are complete. The convenience methods
(`buildDocx`, `writeDocx`, `toDocxBytes`) build their own backend and so have no sink —
use `session.export(...)` when you need the report.

## Measured geometry

The export asks the session for the resolved layout and writes three things from it that
it cannot work out for itself:

| What | Where it lands |
|---|---|
| Line height | `w:spacing w:line` on every paragraph, cells and list items included — the height the engine measured, not a multiple Word would measure again against a substituted font. A paragraph's, a list item's or a table text cell's line is written as a least height (`w:lineRule="atLeast"`), which Word grows when the text is made larger, where it is at least as tall as its runs' own line — the faces' line by their own tables, the tallest run's reach above the baseline and the deepest run's below, the paragraph's mark among them — in faces the document ships, every run the same depth below its baseline or, for a paragraph — not a list's item or a table text cell — with no break written in a run and no `bulletOffset` prefix, every line as the page breaks it as deep as the paragraph's deepest run, its tallest run, by which the page sets it, its deepest, each run read at the size it is written at, to the half point (measured: 8pt bold Lato beside 7.5pt Lato, on one line or on two each holding the bold run, stood each line within 0.1pt of its bold run's descent above its foot in Word and LibreOffice 24.2), left to right, none raised or a script, no picture in the line that passes its text's own line, its faces' line gap included, where either editor stands it — Word lowers a picture by its run's position, in a least line too, and LibreOffice stands it a tenth of a point above the baseline whatever the position, and a picture run's own size sets none of the line (measured: a 9pt icon lowered 1.5pt beside 8pt Lato left a 9.95pt least line as tall in Word and grew it to 10.75pt in LibreOffice) — nor a picture in a paragraph of broken lines or beside spaces alone, the paragraph seated on its baseline, a Word list's marker counted as a run of its first line in its level's face and size over its paragraph's mark's and only where that face holds a glyph for it (measured: a bullet, a white bullet, a small square or an en dash in the text's own face and size left exact and least lines as tall in Word and LibreOffice 24.2, a bullet at twice the size grew a least line by its height, and Word set an arrowhead Lato holds no glyph for in Segoe UI Symbol, its least line 0.72pt taller), and where Word then stands its text within a quarter point of the page's: Word and LibreOffice keep a least line's spare above its text and stand its baseline the runs' descent above its foot (measured on the templates' faces, Word and LibreOffice 24.2, to 0.15pt), which is where the page sets it. Every other line is exact, which Word keeps whatever its text holds: one the page sets tighter than its faces' own — Poppins' and Gothic A1's, whose own line holds a line gap the page's does not, or one rounded to the twip below its own, which a least line would grow back on every line; one in a face the document does not ship, the default Helvetica's among them, or in one whose `hhea` extents, which the page measures by, are not the metrics its line is set on; a page zone's, a text box's, a stacked line and a line pair. The report names how many paragraphs of text are exact, once for the document (`line height`). Word has one height for a paragraph's lines: it is the tallest line's text, or, where the page sets lines of different heights further apart than that, the page's mean distance between their baselines, with what a paragraph on one page then falls short of the page owed below it, and what it passes the page by — written at its tallest line, a wrapped line after a large first one, which the page sets at its own height — hung below it, as a line held to its icon is: the space below takes it, and what it cannot take is named (`space above`) (not yet text set over the flow; measured: `CompactMono`'s sidebar, whose skills are two lines a paragraph and each written 0.12pt taller than the page, ended a point low in Word). Lines rounded up to the twip, over enough of them, hang the same way; what rounding takes from a paragraph written at its tallest line is owed below it as well (measured: `ModernInvoice`'s address blocks, six lines of 11.475pt written at 11.45, stood the table under them 0.15pt high in Word and LibreOffice). A tenth of a point or less is not owed or hung below its paragraph, as Word sets lines on a grid of its own, 0.12pt apart (measured), but carried on to the next paragraph's and settled with it once the two come to more; what is carried stays on its page, starts again where the space owed is set anew — a band's or a column's layer, below a band — and in each cell, whose end settles what its own lines carry there, however little — what they fall short of the page owed below its last block, what they pass it by hung below the cell as a line hanging there is — and a paragraph that owed for its lines and whose pictures then grow them takes that back and carries on what the lines above it carried (measured: `Panel`'s card lines, each written a fiftieth of a point taller than the page's, stood a median 0.46pt low in Word and 0.39pt in LibreOffice on Windows; carried, 0.35 and 0.34pt). A list's item is settled with the page as a paragraph is, its lines carried with the paragraphs' around it (measured: `Panel`'s skills and projects, items of two lines and more, each line a fiftieth of a point taller than the page's, ran 0.21 and 0.35pt taller in Word and grew their cards by as much; items and cells' ends settled, `Panel` stood a median 0.21pt from the page in Word and in LibreOffice on Windows). In a paragraph of more than one line on one page, the spaces a `bulletOffset` sets before a line, written as an indent, do not count towards that line's text. A paragraph of lines as tall as their text, on one page, opening a table cell takes the gap above its first line from the cell's top padding, no more than steps its lines the page's distance apart — not in a row beside a merged cell or a cell that may open with a table — anything but text, a paragraph, a list, a picture or a spacer: a table, a row of columns, a painted container, a shape — whose margin Word would set the whole row at, nor in a panel. One opening a column of a row of columns or of a stack's columns takes it from the space above the row, which the row is lifted out of, its other cells starting as much lower inside (one opening with a table below a hairline paragraph holding the lift) and a row held to a height held as much taller — only where the lift raises the first line half a point or more above where sharing the gaps out sets it, a smaller rise leaving a cell's last paragraph high with nothing under it to lower it into; not on a page's first row or in an overlay (measured: `EditorialProposal`'s goal cells, three lines each, 1.46 and 0.56pt off the page in Word, stand within 0.16pt; `OrangeOps`' degree, two lines 0.45pt low and 0.45pt high, within 0.27pt). One with no room above it for the gap otherwise (a cell padded less, a gap too small) shares the gaps out over all its lines, so its lines stand a little closer than on the page. A paragraph the layout did not measure — one an export without a layout writes — is left to the editor, and a line holding a picture above its text is written "at least" that height — except a paragraph of one line of text with room above for its pictures' reach, held exact at the page's height (see "Inline pictures"); in both the paragraph mark is set in the text's size and face, since the mark counts towards the last line's height. A line holding pictures and no text, where they fill the page's line, has its mark and its pictures' runs set at a point instead, so Word makes the line as tall as the pictures and no taller: in the paragraph's own size the mark's depth went under the picture (measured: `SlateOrange`'s skills, a 12.4pt icon beside each label, stood 0.2pt taller each in Word). A smaller picture in a line the page sets at its font's height keeps its mark, and so does a line holding a letter, a break, a tab, a field or a link's text. A paragraph's own line of drawn shapes and no text written at least their reach, which Word grows to the pictures and the transparent frame each keeps around its ink, has that frame taken from the space above the line and above what follows, where it passes the height written: the ink stands where the page draws it, and what follows where the page sets it. Both editors stand the baseline of an exact line four fifths of the way down it whatever the face (measured in Word and LibreOffice on the fifteen faces the templates use and JetBrains Mono, 8 to 36pt), and the page sets it the face's ascent below the line's top, matched at a paragraph's middle line. A line Word sets lower than the page by a tenth of a point or more is moved up into the space written above it, written to the twip, and that space is owed below it, so what follows stays where it was; both editors keep a paragraph's space above as written (by its position alone, Helvetica's lines, which the page seats 0.78 of the way down, stood 0.12 to 0.38pt low in Word). A column's later layer, which measures the space to itself from the page, takes back the raise of the line above it, and so do a band's later layer and the space below the band — a stack laying one layer over another, a shape container — which measure what follows them from the page too (measured: `ConsultingInvoice`'s contact lines, in a band, half a point low in Word and both LibreOffice builds and its address 0.3pt, within 0.03pt raised; a band's first paragraph or list item, where a band in the flow, a stack of one layer's included, opens its page, is not raised, as a paragraph's there is not). A line pair's shared line moves up into the space written above it, not a cell's padding, for both its halves, by the lesser of what they call for, where neither is moved by its position — moved for one alone, it would move the other too — and not where a half is cut to its own measure or the layout opens a page with the pair (measured: `ConsultingInvoice`'s bank details, a label and its value to a line, 0.7 to 0.8pt low in Word and both LibreOffice builds, stand 0.2 to 0.33pt low raised, the rest a drift all under its line-item table shares; `LumaStudioInvoice`'s, in Carlito, which both editors set higher than the export reckons, rise too far: in its short invoice the bank details stand 0.27pt high in Word and 0.34pt in LibreOffice, where they stood 0.03 and 0.14pt high). Not a line in another overlay — a canvas, a text box — whose writers measure what follows them from the page and pay nothing, though a stack of one layer is the flow, its lines raised and its rows lifted as there (measured: `SlateOrange`'s experience timeline, set in one, its employers' lines and their items 0.12 to 0.36pt nearer the page in Word and 0.2pt in LibreOffice, `SubscriptionInvoice`'s contact rows 0.12 to 0.24pt and 0.25pt); not a line cut to fit, a container's stacked lines or one held to its pictures; not a paragraph the layout moves to a new page, the first of a stack of one layer it moves there whole among them or the first of a band in the flow that opens its page, whose space above Word drops there, or breaks over one; and not into the space above a panel's first line that its top border takes. A line opening a cell has no space above it of its own: a panel's padding and a table cell's are the cell's margin, and a row's columns have their space above written above the row's table. One Word sets less than half a point low takes what its space above cannot give from the top padding of the cell it opens: a table's composed cell's, in a row whose margins all even, as the gap above a first line does, the cells beside it taking the margin back above their first lines; and a panel's, which the gap does not take, less what its top border takes, the panel's row then held as much taller, as Word adds the margin left to the height a row is held at. A row of columns' first row is lifted out of the space above its table by the most its cells' first lines call for, each line rising by its own and the space under it taking that back, so what follows stays (measured: `ModernProfessional`'s entries, a title beside its dates in a row of their own, moved up 0.24pt in Word and 0.2pt in LibreOffice, `ConsultingInvoice`'s line items, composed cells, 0.24 to 0.36pt and 0.35pt, everything under them where it was). Not a row the layout moves to a new page, whose space above stays on the page above, a row held to a height, or one whose column opens with a panel or a table — a column with a fill or a border is a panel in its cell — which would rise whole; LibreOffice 24.2 counts a row's margins inside the height it is held at, so a panel or a table row held taller than its text — a drawing set where the page puts it — comes out taller there by the raise. A paragraph in a table's composed cell, in a row the layout placed, is raised into the space above it as anywhere else: the cell has no placement of its own, but its row is kept on one page; one in a table nested in that cell is not yet. A line of its own Word sets higher than the page by a tenth of a point or more, and under half a point, is lowered by the space between it and what follows: its space above grows by what is left of that space once the block under it has taken its own of it — the gap between its lines, its own raise, the room its pictures reach into, a row's lift out of the space above its table — above that block, or below the line where a table or a cell's end follows, and the block under it stands where it did. What nothing gives — a block on a later page, whose space above Word drops, a block in an overlay, a page break, a block the layout moves to the next page, a column's later layer — it is not lowered by, and where the section's end leaves the space below a cell's last line out, the lowering that space gave is taken back with it. Not a list's item, which its own list lowers, nor a line in an overlay (a stack of one layer is the flow), one opening its page or a panel, cut to fit or not on one page (measured, with the rules below a heading hung as below: `LetterSidebarPortrait`'s lines, 0.41pt high by median in Word, stand within 0.07pt, `TimelineMinimal`'s within 0.05pt in Word and LibreOffice). What the space above cannot give of a raise, and a line Word sets half a point or more high, is raised or lowered to the page's baseline by `w:position` where the whole difference is half a point or more, a face with a deep descent in an exact line, as Poppins' is (a line as tall as its faces' own is a least line instead, which needs no position). A list's item is seated as a paragraph is: raised into the gap above it, the item under it rising into what it owes, under half a point into its cell's padding or out of the space above its row of columns where it opens one, and what is left moved by its position where the whole difference is half a point or more. Not raised into the gap, though still moved by its position where it takes one: an item the layout opens a page with, the first of a list it starts on a new page in the flow or one it sets on a later page than the item before it, whose space above Word drops there, nor one of a list the layout sets over two pages in a cell, where what an item owed would be the space above the next page's first, inside the cell. An item whose marker Word draws, a Word list's, is not moved by its position: Word sets that marker from the paragraph's mark, which LibreOffice does not move by the mark's position (measured: `MidnightNavy`'s duties, lowered a point by both, stood 1.15pt under their bullets there), so its line set low keeps what the space above does not take of it; set high by half a point or more, it is lowered by the space above it instead, marker and text together, the items under it giving that back from the space above them — one that cannot, and stands less high itself, has it taken back as far — and what the list's last items still owe hung below the list as a line hanging below a block is — taken out of the space above what follows, or at a cell's end out of what the cell owes under the list, the room under it in its row or under its layer stack's column, or a card's padding — and taken back, the items as high as before, where that hang is let go: below a table's composed cell, under a column's later layer, at a block the layout sets on a later page, which takes nothing of the hang left on the page above, or at a section's end, among others (measured: `MidnightNavy`'s duties, 0.70 to 1.06pt high in Word and 0.82 to 1.04pt in LibreOffice, stand within 0.2pt); not where the layout opens a page with the item, sets its list over two pages in a cell, opens a card with it, or sets it in an overlay — a stack laying one layer over another, a band, a shape container — though a stack of one layer is the flow. A list composed in a table cell has its lines among its table's, and is matched to the run of them that holds its items in turn, opening at a line no paragraph or list before it in the table's order took — each a line of the item's text as the page lays it out, the marker and indent the page sets in that text before it, and, in a `hangingIndent` list, the line of the item's visible marker set level before it in a column of its own, a paragraph before it that the page reads as markdown matched first; its items take their height, the list's lineSpacing, a `hangingIndent` list's marker column and their seat from those lines as a list's in the flow do, and an item in a row Word keeps whole on its page rises into the gap above it, as a paragraph composed there does (measured: `SlateOrange`'s certifications, written at no height at all, stood 0.3pt lower with every item, 1.18pt low by the fourth in Word; matched, 0.26pt low at most). Having no place of its own, a Word list composed so whose marker the page sets in its text keeps its stated column. An item the layout's lines are not matched to is not seated — among them every item of a list in a table's composed cell holding an item of runs, whose text is not read there, one the page reads as markdown, its marks dropped, or a blank item of a `hangingIndent` list, which the page draws as a marker alone. A table text cell's exact lines are seated by its row's margins where its row allows (see "Tables"). LibreOffice moves text by `w:position` further than it is raised, by the face's height over its em — Spectral's 1.53 times, Poppins' 1.49, Volkhov's 1.31 (measured) — so a line raised by its position stands where the page sets it in Word only: Spectral's 24pt line, written exact and raised 4pt, stood 2.4pt high in LibreOffice; at its own height it is now a least line, which no position moves. A picture among such text moves with it in Word; LibreOffice keeps a picture on its own baseline, where it stood before. Lines a container stacks tighter than their face — a title's lines a pitch apart — each end halfway between their letters and the next line's, since Word draws an exact line's text on screen only inside the line, and the last layer of a shape container, where its line runs past the foot, ends at the foot or below its letters |
| Table columns | the resolved cell widths as `w:gridCol`, with `w:tblLayout` fixed so Word does not re-fit them; read off the table's rows, so a table with an `auto` column and a column edge no row of it shows has none, and its columns are the editor's (measured on one such table: Word set them as the page did, LibreOffice on Windows otherwise), and the report names it (`TableNode`) |
| Row columns | where the layout placed each child, with the row's gap and padding folded into the neighbouring column and taken back out as that cell's margin — in a painted row's panel the padding is the panel cell's margins instead, and the columns are without it. A column sized to its content (`DocumentRowColumn.auto()`) gets a point more, for the reason a table's does: the editor's substitute font would wrap it — a table of contents' labels broke mid-word ("Intr" / "o") in LibreOffice without it. The column already holds the next child's left margin, and a paragraph's own right side gives what the paragraph does not write as an indent; a paragraph set left takes what that does not give from the gap after its column, which stands where the page sets it: widened instead, it moved what stood right of it a point right in Word, `ReceiptModern`'s leaders and `EditorialProposal`'s signature lines. What neither holds comes out of the row's weight columns, so the row keeps its width, and what stands at the edges between them moves up to that much — `ReceiptModern`'s amounts at the row's end 0.84 to 1.1pt left in Word and 0.86 to 1.02pt in LibreOffice — which the report names (`right end`) unless the weight columns giving it hold only spacers or it is under a tenth of a point. A row with no weight column gives what its gaps hold and no more; one with no auto column, or no stated columns (weights, an even split), is written as placed |

The space a block holds above and below itself needs no measuring and is written from the
document: a paragraph's `margin` and `padding` become `w:spacing`, and a container hands
its top edge to the first paragraph inside it and its bottom edge to the last, since a
container is not a Word object. Everything meeting at one gap adds up, the way the page
sums it.

An image and a list hold their own space the same way a paragraph does — a picture's
paragraph is the picture's block, and a list's edges go to the paragraphs around it, with
`itemSpacing` as the gap above each item after the first. A list's left and right edges —
its margin and padding — indent its items, the level's own indent added on top, so its
markers start where the page starts them. A paragraph's and a list's sides hold under a
layer stack or a shape container too, inside the box that places the layer — but not in a
shape container written as inline layers narrower than the block it stands in, whose
layers' room runs past its right edge (see "Shape containers → panels or inline layers").
In a cell, two
points of a side stay the editor's, to set a line a little wider than the page: off the
side a left-to-right line does not lean on, so it keeps the edge it is set from — the right
of a left-aligned paragraph and of a list, the left of a right-aligned one, both of a
centred or a right-to-left one. A section's or a container's
`spacing` is the gap between each two of its children, owed below one and written above
the next; before a page break the page breaks at there is none, as the page ends there, and
after one the next page starts that far down, as the layout starts it (a break the page breaks
no page at stands the spacing on both sides; see "Page breaks"). A spacer is its height alone: its empty
paragraph is held to a tenth of a point, so it adds no line of text to the gap it carries; the
space below a spacer shorter than that takes the rest of the tenth.

A table holds its own space the same way. Word has no space above a table and none below
one, so a table's or a row's `margin` and `padding` travel to the paragraphs around it —
the space above a table is the space below the paragraph before it. Where no paragraph
stands above it — a table opening the body, or a row opening any cell but a table's, padded
down it — a paragraph a tenth of a point tall carries the space instead. A row opening a
table's cell is left to the row height the table holds, at least as tall as the page makes it;
a table (not a row) opening a cell still loses that edge.

An edge pulling a block up — a paragraph's, a page reference's or a rule's negative top
`margin` or `padding` — comes out of the space owed above it, as the page takes it from
there: Word has no negative space above a paragraph. What that space cannot give a paragraph
takes from the foot of the line of text written just before it on the same page — one exact
line alone in its paragraph, not one of a stack, with no space below it and no run shaded or
underlined, as shading fills the line and an underline is drawn below the letters — as far as
that line's letters leave room below them where Word draws them, three quarters of a point
clear: the line written shorter, its text lowered by the four fifths of that Word's baseline
would rise. The rest it takes from the top of its own line, where it is one line of text, as
far as its letters leave room above them, its text seated where the page sets it; what neither
can give is not written, and the report names the block's own pull (`space above`), a border
below the block above named apart. In the flow the block and what follows it stand that much
lower. In a table cell the page sets the cell's content that much shorter, so the block stands
up to that much lower, and where the cell sets its row's height the row is that much taller.
Not reckoned this way yet, and not named: the first block of a band's layer or of a row of
columns' later layer, which resumes at the page's distance from what is above it; a block
opening a page in the flow — a section's first, one the layout moves to a new page, one after a
page break; and a side of an overlay's line pair, which takes its pull out of the space above
alone. Measured: `TealPulse`'s
contact pairs, pulled 4.32pt up in a centred row past what a line holding an icon gives, a
2.16pt lift on the page, stood 1.2pt lower in Word; written as space below them instead, they
rose 0.8pt and grew their row past the page's, the page under it 2.2 to 2.8pt lower. Text laid
over the flow in text boxes owes no space, so its edges move nothing.

A negative bottom `margin` or `padding` — a paragraph's, an image's, a barcode's or a rule's —
pulls the next paragraph up into it the same way: it comes out of the space above that
paragraph, its own top edge included, even where the two stand in different containers, and
so does a panel's negative bottom `margin`. What that space cannot give stands the paragraph
lower — Word sets no block over another — and is named (`space above`). Before a table it
comes out of the space above the table the same way; before a page break or the end of a cell,
out of the space owed below instead. Layers that overlap on the page take none of it
from one another, as the space between them is measured from their boxes. Text that runs past
the foot of the block it stands in — a stack's or a shape container's last line, a row cell's
icon line, a paragraph's last line Word sets taller than the page (see "Line height") —
comes out of the space above what follows the same way, a stack written as a band included,
and what that space cannot give is named (`space above`); a painted panel's last
line comes out of its padding below first, and a shape container keeps its last line inside
its outline.

A paragraph's or a list's `lineSpacing` — the gap the page puts between two wrapped lines —
goes into the line: Word has one line height for a paragraph and no gap between its lines,
so a paragraph that wraps is written with its lines taller. The page has one gap fewer than
lines; what the space above the paragraph can spare of that one comes off it, and the rest is
shared out over the lines, so the paragraph keeps its height on the page. Each list item holds
the gap only when it wraps, and only where the layout's items are the list's own, one for one;
where they are not, the report names the gap (see "What a list becomes"). A paragraph on one
line has no gap to hold.

A gap is written **once, above**. The space a block holds below itself waits for the next
paragraph and is written there as `w:before`, together with whatever that paragraph asks
for itself — rather than as `w:after` on one paragraph and `w:before` on the next. Editors
disagree about two adjacent gaps: measured on a card holding 20pt below itself followed by
a heading asking for 16pt above, LibreOffice rendered 20pt where the page shows 36, taking
the larger instead of the sum. One number on one side reads the same either way. The gap
goes back to the paragraph above only where nothing below can hold it — before a table,
which has no space above it in Word, before a page break, and at the end of a cell. At the
end of a section none is written: the page ends there, and space below the last line could
only push that line onto a page of its own. The same holds for the last line of each cell
of a table the section ends with, and of the tables such a cell ends with, unless the cell
is painted or has its bottom edge drawn. A document that ends with a table ends with a
paragraph after it: Word writes one there in any case, a line of text tall. Where the last
page has room for two such lines below the table, that paragraph is an ordinary one, which
is where a reader types to add to the document. Where it has not — a page filled to its
foot — it is a point tall, so it cannot open a blank page. At the document's end its mark is
also hidden, where it holds nothing else. Then no one can type below the table. In Word, text
typed at the end of the document goes into the table's last cell, and text inserted at the
very end goes into the hidden paragraph and does not show. The export report says so
(`closing paragraph`, `APPROXIMATED`). An export with no layout behind it has no room to
measure, and keeps the point-tall paragraph. A block written over the flow, which holds no
room in it, may hang below where the flow ends — `LumaStudioInvoice`'s closing banner takes
0.3pt of the flow and draws 62.7pt below it. Where it hangs below the table and a line still
fits under it, an empty line of exact height, as tall as it hangs, stands before the ordinary
closing paragraph, so text typed at the end begins below the banner, not under it (measured:
eight typed lines ran under the banner in Word and LibreOffice 24.2; with the line written,
none). Where no
line fits under it, the paragraph is the point-tall one, as above. The line is reckoned down
the page only: a block over the flow standing beside the text column, as a sidebar does, that
hangs below the table holds the closing paragraph down too, though typing would not have run
under it. A section ending with a paragraph is not reckoned this way: text typed after it
continues that paragraph, under such a block where one hangs below it.

The horizontal half is carried as an indent: outside any panel, every paragraph by each enclosing container's
margin and padding, a row or a table by the same amount as `w:tblInd`, its own left margin
added unless it is a row's column, whose cell already starts past it, and a table's left
padding added too, since the page draws its rows inside it — see "What a panel
keeps and loses". A table that opens a layer of a stack written as a band, or of a column
layer, starts where the layer resumes, its own top margin below that; at the top of a cell an
empty hairline line above it holds that space, as it does for a row.

A right-to-left paragraph has its two indents written the other way round. In a `w:bidi`
paragraph Word and LibreOffice read `w:ind`'s `left` and `right` as the start and end of
the flow, as they read `w:jc`, so `left` is the right-hand side; `w:start` and `w:end` read
the same in both. A Hebrew paragraph in a section padded on the left, or a timeline body
indented to its column, therefore carries the page's left inset as `w:right`, and ends at
the edge the page ends it at. Tables are not turned: the export writes no `w:bidiVisual`,
so a table runs left to right and its `w:tblInd` and cell margins are page sides.

Where a line breaks is left to the editor, and an editor breaks at more places than the page:
Word 16 and LibreOffice 24.2 also break after a hyphen between two letters or digits, which the
page breaks at only inside a word wider than the whole line. Where the page carries a hyphenated
word whole to its next line, the export writes that word's hyphens as Word's non-breaking hyphen
(`w:noBreakHyphen`), so the editor carries it whole too: only in the first word of each of the
page's lines after the paragraph's first, read from the lines the page laid the paragraph or the
list item out in. Both editors draw it as a hyphen and put an ordinary hyphen in their PDF; a text
extractor reading the file sees the non-breaking one (U+2011 in Apache POI). A paragraph laid out
on one line, or with no layout behind the export, keeps every hyphen as written, as does a list
item the export does not match to the lines the page laid it out in (see "What a list becomes"),
a paragraph whose runs do not hold the letters of its lines, and a paragraph written into a text
box over the flow. A word the page breaks itself, too wide for its line, keeps its hyphens, as an
editor then breaks it its own way. A break after an en dash (`£1m–£3m`) is not held, because
WordprocessingML has no non-breaking en dash.

Asking for the layout costs a measurement and pagination pass over the document, the same
work a PDF render does, and it reads each image a second time.

## Fonts travel with the document

The package carries the faces the document is set in — in the body, in a table's cell built
from a node, in a page zone or a header or footer band of text, in a page reference or a page
number, and in a list's items and markers made of runs — so a reader without them installed
sees the document rather than a substitution. What is shipped is narrow on purpose:

- **Only families with a file behind them** — the bundled ones and whatever the session
  registered. The standard PDF faces are names rather than files: nothing bundles
  Helvetica, and a reader gets the editor's substitution for it, the same one a PDF viewer
  applies.
- **A fallback family only where it draws.** Text set in a family with a fallback chain is
  written as one run per stretch, each naming the family that draws it, and a fallback
  family is declared and shipped only where some stretch is set in it
  ([font fallback](font-fallback.md#what-each-output-draws)).
- **Only the faces the document uses.** One family's four faces are about 2.5 MB, so the
  face is chosen from each style's decoration. A reader who later bolds a word gets
  whatever their machine does for a missing bold face.
- **One typeface per family, or the report says so.** A family's slots are filled one file
  at a time, so a caller can put a program of one typeface in the regular slot and one of
  another in the bold slot. The export writes both faces, and the PDF backend draws each
  paragraph in the program its slot holds. The two editors part there:
  - **LibreOffice** draws neither paragraph from the bold program. In 24.2, on a
    45-character line at 14pt, a family holding Lato regular and IBM Plex Mono bold had both
    paragraphs drawn from the Lato program, to the hundredth of a point where the same
    document ships no bold program at all, while that program sat in the package at 137,784
    bytes; where the line is the face's own, the bold paragraph keeps the one its own face
    measured, so it is drawn 1.4pt shorter than the line reserved for it, and its line ends
    8.79pt short of where LibreOffice draws that program under a name of its own. In 26.8,
    under a name no font on the machine answers, Arsenal regular beside Volkhov bold, the
    bold paragraph was emboldened from the regular program: 310.96pt wide where the page sets
    387.84pt. It read the bold program (387.54pt) once the program's family record (`name`
    id 1) was rewritten to the family name the regular program states — in that probe also
    the declared name, so the two are not told apart — and not when only its full name
    (id 4) was.
  - **Word 16** draws it, where no font on the machine answers the name: on that Arsenal and
    Volkhov document the bold paragraph was 387.97pt wide, against the page's 387.84pt,
    whether or not the program's names were rewritten to the regular one's. The Lato document
    above was drawn in Word in Word's own Lato — a name Office also serves from its cloud font
    cache — so it does not show which embedded program Word reads.

  The export names that face (`embedded font`, `APPROXIMATED`), with the typeface each
  program states and what each editor was measured to do — said where the family ships a
  regular face and both programs name their typeface, which is what was measured, and said
  of every other slot and every pair of typefaces, since one pair and one slot were measured.
  It reads the typeface the way the format means it, the typographic family first.
  LibreOffice 26.8 was seen to read the family record; what it compares the record with,
  and whether it reads the typographic one first, is not isolated. So where a face's family
  record differs from its typographic one, as `Oswald-SemiBold`'s does, the note counts that
  face and its family's regular one as one typeface and says nothing, and whether
  LibreOffice draws such a face beside its family's regular one is unmeasured.
  The document's bytes are unchanged, so what the note buys is knowing. Pair the slots of one
  typeface, or register the second typeface as a family of its own and set the text in it.
- **Only what the face permits.** An OpenType face states its terms in `OS/2`, and the
  format distinguishes embedding for reading and printing from embedding in a document
  someone will edit. A face that allows only the first is named but not shipped, with one
  warning naming the family.
- **One face set per name.** A family declares itself in the font table by its
  `wordFamily()`, which defaults to the name it was registered under and can be set apart
  from it, so two families can ask to travel under one name — the same spelling, or one
  differing only in case. Where both are set in text in the same slot an editor reads only
  one of them, which is all it can do — a `w:font` holds one child per slot: measured in
  Word 16.0.20527 and LibreOffice 24.2, both set every run naming either family in the face
  of the element declared first and ignored the other program, including where it was the
  only face declared for a slot the first left empty — Word synthesised bold from the first
  family's regular face there, and LibreOffice drew the text unemboldened. The family that
  asks for a name another one already ships under is
  therefore given up whole, and the report names both of them.

  A slot the holder left empty is the only place where the second program could have been
  read at all, and for it the editors go not by the shape of the declaration but by the pair
  of typefaces. Such a program can be written as an element of its own or as another child of
  the holder's element — the second is not a document two registrations can write, since the
  refusal comes first, so it was written by one registration whose two slots hold programs of
  two typefaces, which an editor cannot tell from the other. Both shapes were measured in
  both editors with the same answer twice. With Lato regular in `w:embedRegular`
  and IBM Plex Mono bold in `w:embedBold`, both paragraphs were drawn from the Lato program
  and the Plex Mono one was used by neither — as two elements and as two children of one
  element alike, and whichever of the two children was written first. With Lato regular and
  Lato bold, the ordinary case of one family filling two slots, both programs were read in
  either shape, each paragraph drawn from its own. Those were measured under `Lato`, which
  Word also has from Office's cloud font cache, so what they show of Word is its own Lato.
  Under a name no font on the machine answers, Word 16 drew a bold program of another
  typeface written as the second child of one element (above); the two-element shape was
  not measured again there.

  In LibreOffice, then, giving the family up whole, rather than only the slot it clashes on,
  costs nothing more except in one case; for Word, which drew a second child of another
  typeface, what it costs was not measured. The one case, as the note on a family of two
  typefaces classes them: the given-up face is bound for a slot the holder left empty **and**
  is a face of the same typeface as the holder's program.
  There it gives up a program LibreOffice 24.2 read for Lato beside Lato, whose bold
  program's family record names the holder's family; for a face whose family record names
  something else, as `Oswald-SemiBold`'s does, it is unmeasured, and Word's half was
  measured only under `Lato`, so it is unknown. LibreOffice 26.8 was since seen to read the
  family record (`name` id 1), on one program; what it compares the record with — the
  regular program's family or the declared name, which the probe gave the same string — and
  whether it reads the typographic one first, is not isolated. Word 16, under a name no font
  on the machine answers, read a program of another typeface whatever its names said. Which
  program sat in `w:embedRegular` was never swapped either, so for two elements "survived
  because its element came first" and "survived because it is the regular face" stay
  unseparated; within one element the two children's order was swapped and did not decide.

  The given-up family's runs still carry its
  own name, so its text is set in whatever that name resolves to where the document is read —
  the face the other family shipped, or, where the editor knows the name itself, its own:
  Word 16 drew its own Lato for a document declaring `Lato` with another family's program.
  Which family keeps the name is decided by the document, not by the registration: the
  faces are read in the order the document's tree names them, then the page zones', then
  the header and footer bands', so a family set only in a zone or a band gives way to any
  family the body is set in.

Each face is stored the way Word stores one: the font with its first 32 bytes scrambled
against a key the font table states beside it.

A shipped face is the whole font, not the characters the document happens to use, so a
reader without the family installed can type a character the document never had and still
get it in the document's face. Measured with faces installed nowhere on the machine and not
among Word's cloud fonts, in Word 16 and LibreOffice 26.8, by typing letters, a digit and a
sign into each paragraph.

The faces also stay through a save. When the export ships a face, the settings ask for
embedded fonts (`w:embedTrueTypeFonts`). LibreOffice 24.2 and 26.8 save a document's faces
back only when that request is there: without it, a document they saved reopened in
substitutes. Word 16 turned the request on by itself when it opened an export without it, and
kept the faces through a save. A document that ships no face asks for nothing: with the request
on, an editor's save also embeds faces of its own, which such a document would then carry.

The export never asks for subset fonts (`w:saveSubsetFonts`). With that request Word 16 saved
only the characters typed so far, cutting each face to a fraction of its size (Crimson Text's
from about 110 KB to 28 KB), and characters typed after the document was reopened were set in
Cambria.

With the request on, each editor's own save adds what it embeds by its own rules. Word 16
added Aptos and Aptos Display, and LibreOffice 24.2 added DejaVu Serif and DejaVu Sans.
LibreOffice 26.8 filled a missing bold or bold-italic slot with a face the family does have.
The document grows by these, and the faces the export shipped are all still there.

A run names the **family**, not the face. `FontName.HELVETICA_BOLD` is a face, and Word
resolves families and takes the weight from `w:b`; asked for a family by that name it finds
none and substitutes. The face is resolved to its family exactly as the layout resolves it,
through `FontLibrary.resolveFamily`, and the name written is that family's `wordFamily()`.
The weight is not read from the face name, because the engine does not read it either — a
style naming `HELVETICA_BOLD` and setting no `decoration` lays out regular, so writing
`w:b` would make Word bolder than the page it is matching. Set `decoration(BOLD)` to get
bold in both.

Word states a type size in half-points, so a size set to the tenth is written to the
nearest half: 9.4pt as 9.5, 7.8pt as 8. A line of it is that much wider or narrower than on
the page. The glyphs are not scaled to make up for it, since a scale would stay on the text
a reader types next. A paragraph set flush left is given a measure that much wider or
narrower instead, through its right indent, so its lines break at the words the page breaks
them; a reader's new text wraps at that measure. The measure grows by the share of the line
that grows most for its size — pictures and tracking keep their own width — and in a paragraph
of several lines stays a point short of that, unless a line needs the room, so a word the page
broke off by a fraction of a point is not pulled back up. A paragraph of one line is never
narrowed, and has room for a line three hundredths wider than its own: Word sets a face other
than the page's, or emboldens one whose file does not say it is bold, a little wider, and a
line of one broken in Word is a line more. A centred or right-aligned paragraph of one line
whose line, as Word sets it and three hundredths wider, does not fit its box is given that
room: at both edges, half each, or at its left edge, so the line stays where the page sets
it. In a table cell, where Word draws no text past the cell's left edge, the left indent
gives no more than it has, and the right edge gives the rest, the line moving by that much.
Any other centred or right-aligned paragraph keeps the page's measure: in one of several
lines a wider measure takes another word onto a line, and a short line's box already has
room for it. A centred or right-aligned paragraph moves its lines' first letters with their
width, so where Word sets a left-to-right one's text a point or more wider or narrower than
the page, its letters are spaced by the difference (`w:spacing`, in twentieths of a point, the
size left as Word sets it). A paragraph of one line is spaced by its line's difference over its
letters, to the nearest twentieth, and its ends stand within a fraction of a point of the
page's; its room is then reckoned from the page's width, a few hundredths past it. A paragraph
of several lines keeps the page's measure and has one spacing: the line Word sets furthest
off, its difference over its letters, to the nearest twentieth, then less, as far as none,
until no line, widened, runs within a point of the measure, or, narrowed, comes within a point
of taking up the next line's first word. A next line opening with a picture holds the
paragraph unnarrowed. A paragraph with a `bulletOffset` prefix is left unspaced, and so is
one with a line Word sets a point wider and another a point narrower. A line of narrower letters than the one it is spaced by grows less, and comes out a
little past its own. A picture or a shape in a line keeps its
own size, and only the text's letters are
spaced, by what the text alone grows. A line that carries tracking is left as it is, and so is
its room: Word rounds tracking its own way and spaces the last letter too, which the size
does not tell. So is a difference under a point — measured, `ObsidianInvoice`'s 9.34pt
amounts, half a point wider by the size alone, came out as wide as the page's in Word. Text
typed into a spaced paragraph takes the same spacing. A text band's centred or right slot —
the text a page header or footer sets at a tab stop — is spaced the same way, its width
measured in the band's face; a slot holding a page number or a page count is left as it is,
since Word writes those digits itself. A list's items, a line pair's line, text over the flow
and a header's or footer's line keep the page's measure too.

## Named styles, so the document can be restyled

The export writes a styles part whose `Normal` carries the document's own body text —
the style the most characters are set in, not the one the most nodes use. Each piece of text
counts in the style it is written in: a run in its own, a table cell's in the style its
cascade resolves to. Runs that only
restate it stay silent, so changing `Normal` in Word changes the body the way a reader
expects. A run whose font, size or colour differs keeps saying so, so headings, chips and
accents are unaffected.

Whether a line grows with its text depends on how its height is written (see "Measured
geometry"). A line at least as tall as its faces' own is written as a least height: `Normal`
two points larger, its lines grow with it. A line the page sets tighter than its faces' own —
Poppins', Gothic A1's — or in a face the document does not ship, as the default Helvetica, is
exact, and Word keeps its height: letters grown taller than the line are cut off at its top, on
screen (Word's PDF export draws them whole). The report says how many paragraphs are written so,
once for the document (`line height`), counting those in headers, footers and text boxes.

The part also states the paragraph defaults — no space after a paragraph, single lines —
because Word otherwise takes them from its own new-document template, 8pt after every
paragraph and lines 1.08 tall, and the page has neither. A paragraph's space around it is
written where the page has some. A reader who wants Word's airier defaults back can set
them on `Normal`.

Each paragraph's mark — the character closing it — carries what its text ends in: face, size,
colour, weight, slant, decoration and tracking, written as its last run's are. It does so on a
line of exact height too, which the mark does not grow. Word continues from the mark: press
Enter at the end of a paragraph and type, and the new paragraph is in the text's formatting,
not the document's own; type at the end of the document, and the letters take its last
paragraph's.

A paragraph that declared an outline level — `bookmark(new DocumentBookmarkOptions(name,
level))` — also carries Word's own `HeadingN` style, which is what fills the Navigation
Pane, the outline view and a generated table of contents. The style states the outline
level and no formatting, so the paragraph keeps the look its author gave it and "restyle
all headings" in Word still reaches it. Only the levels the document uses are defined, and
a level past Word's nine is clamped. Word's outline lists a heading by the text of its Word
paragraph, so a `DocumentBookmarkOptions` title that is not that text is not in the file;
outside a header or footer, the report names it, and a level past the ninth that shares it
with another, which the page's outline nests apart. A heading is never inferred from type
size: a large first line claims nothing about structure.

## What a list becomes

A list exports as a list Word owns: a `numbering.xml` definition, `w:numPr` on each item,
and the authored marker as the level's text. That is what makes Enter continue the list
and Tab demote an item, instead of producing a plain paragraph beside a bullet character
that only looked like one. An item of runs — bold, a link — is written into the list too;
numbered lists, task items and the blocks an item holds are in the
[lists recipe](lists.md#numbered-task-and-block-items-in-other-outputs) and in
[Numbered and task lists](../architecture/backend-capability-details.md#numbered-and-task-lists).

Nesting is a level rather than padding, so no indent characters reach the text, and the
`ListMarker.defaultForDepth` cascade the PDF path uses becomes the levels' markers —
`markerFor(depth, ...)` still chooses a level's own.

These kinds of list stay plain paragraphs, because Word could not express them without
changing what was asked for — and so does a numbered list Word would count otherwise than
the page ([Numbered and task lists](../architecture/backend-capability-details.md#numbered-and-task-lists)):

- **A markerless list.** Numbering always draws something and indents; a list that asked
  for neither would gain both.
- **A drawn marker** — one made of runs, an icon or a disc. It has no Word list analogue,
  so the item keeps the run path it already used. A task's box is the exception: a task
  stands in a Word list of its own whose levels number nothing, its box the picture the
  page draws. A top-level item of a
  `hangingIndent(true)` list whose marker is a picture alone is followed by a tab to a stop
  where the layout starts its text, its lines hanging there — the picture's width and
  `markerGap` past the item's start, where the picture, its edges included, clears that stop,
  as Word draws a picture at the size it is written. A marker made of runs of text alone takes
  the column a marker of text takes (see below); any other drawn marker is followed by a space.
- **A list whose siblings at one depth carry different markers.** A Word list definition
  names one marker per level, and silently replacing one of them with the other would be
  worse than writing both as text.
- **A marker holding a percent sign before a digit** — `%1 `, `Step %2: `. Word reads `%1`
  to `%9` in a level's text as that level's number: written as a level, neither marker showed
  in Word (measured).

The marker column of a list's top level is the page's when the layout set the marker in a
column of its own — a `hangingIndent(true)` list — and the gap after it covers what Word may
set the marker wider: the marker's width and `markerGap`. Word sets a marker of text at its
size to the half point, in the page's face where the export embeds it or in a standard face
set in the same widths, so that is nothing at a size on the half-point grid and a fraction of
a point otherwise (`10.` at 10.25pt is set a third of a point wider); the gap must leave half
a point past it. (A face the export may not embed is the reader's editor's to substitute, and may set
the marker wider.) A Word list's top level then takes that column as its indent and hanging;
a list that is not one — a drawn marker, say — writes the marker, a tab to a stop
there, and hangs the item's lines there, so its wrapped lines stand under its text as on the
page. A marker made of runs of text alone takes that column too, each run weighed at its own
size; one that holds a chip, draws a picture beside its text, or has a space at either end
keeps its space.

A Word list without `hangingIndent` takes the page's column too. The page sets its first line
as the marker, a space and the text, and every wrapped line after the spaces that cover the
marker and that space; the top level's indent and hanging are the width of those spaces in
the list's style, and its marker is followed by a space rather than a tab (`w:suff`), so
both lines stand where the page sets them. Such a level names the list's face and size, which
Word draws the marker and its space in. Where Word sets the list's size to the half point,
wider or narrower than the page's, an item that wraps is given a right indent that grows or
shrinks its measure in the same proportion, less a point and never short of its widest line
as Word sets it and a point more, so it breaks at the page's words; an item of one line, and
one whose lines the layout does not report — every item of a list one of whose items runs
onto the next page —, is only given room. The item's own indent is its right side alone, so
it keeps its level's column and follows the level when it is edited. A list built as a tree of
items is laid out flattened, its markers in its text, and keeps the stated column.

A list that nests items keeps stated columns throughout — its nested levels are not
measured, and one kept stated could stand left of its parent's text. So does any other list
the layout did not place: the column is then a stated constant, 180 twips plus 120 for each
nesting level, chosen near the single space the old text form left. In a list of paragraphs,
a nested rich item with no marker — a description under a name — is the exception: every line
of it stands where the layout set its text, as far past the list's edge, rather than two
spaces a level in, and its measure is weighed at Word's half-point sizes as a paragraph's is,
so it breaks at the page's words. A list that nests only such items sets its top level at the
page's column too, its marker a tab ahead of its text, so a name and the description under it
start together. A nested item with a marker, one of plain text, one the layout sets no further
in than the list's edge, and every item of a list the layout did not place or whose items it
does not report one by one — an item split across pages — keep the spaces, and so does the
top level of a list that nests any of them.

The report names what a list's items lose, on the list (`ListNode`): its items are written
flush left where it is centred or right-aligned; its lineSpacing is not written where the
layout's items are not its own and one wraps — an item run onto the next page wraps, even split
a line apiece — nor in a list composed in a table cell that its table's lines are not matched
to, one holding an item of runs or an item the page reads as markdown, whose wrapping is not
measured; its
continuationIndent is not written in a list the page sets it in, a markerless list or a tree of
items without `hangingIndent`, where an item wraps or its wrapping is not measured; it counts
the items that stand at a stated column, a space past their marker or two spaces a level in,
rather than where the page sets them; it names the rows a `hangingIndent` list draws as a
marker alone for blank items, which the export does not write; and it names what items of plain
text the page reads as markdown lose.

An item of plain text the page reads as markdown is written as the page sets it, as a paragraph
is: matched to the lines the page laid it out in, and written in the pieces the page sets it in
where those lines hold them — its marks dropped, each piece in the page's face and size. A flat
list's item is read after the marker the page sets before its first line; an item whose marker
stands in a column of its own, as its text alone; an item, at any level, of a list built as a
tree of items without `hangingIndent`, which the page lays out after its indent and its marker
and reads with them, as its own text after them. The marker stays where it was: Word draws a
Word list's — regular, a bold list's too (measured in Word 16), where the parser sets the marker
it reads with a tree's item in the list's face, so a bold list's bullet stands bold on the page
and regular in Word, a difference the report does not name — and a list of paragraphs
writes its marker and nesting indent as characters before the pieces, in the face the page sets
them in. The font table ships the faces the page sets the pieces in. The report names a heading
written taller than its item's line, which Word cuts on screen. An item is written as authored,
its marks as letters, where its list's items are not matched one by one to the layout's — with
no layout, composed in a table cell — whose lines a list holding an item of runs, or one the page
reads as markdown, is not matched to — an item run onto the next page, a `hangingIndent` list with
a blank item the page draws as a marker alone — where its lines hold other letters than its
pieces, as Arabic, or where the parser reads the marker of a tree's item as markdown with it, as
`*a*`; the report names it where the page drops a mark from it. An item the parser reads into
nothing, as `***`, is written as authored, and named as an item the page sets none of the text
of. An item written as authored whose marks the page keeps all of is not named where the page
drops letters no mark is made of, as it drops a named HTML entity — the `&amp;` of
`R&amp;D node_js` in a list in a table cell; nor is a paragraph's.

## What a panel keeps and loses

A container that paints — a fill, per-side borders, a uniform stroke — exports as a table of
one cell, which is how a panel is built in Word by hand. Word has no element that wraps a
run of paragraphs, and a cell holds everything a card needs: its shading is the fill behind
whatever is inside, its borders are the card's edges at the card's full height, and its
margins are the padding on all four sides.

```java
page.addSection("Notice", card -> card
        .softPanel(surface, 8, 14)     // fill and padding land; the radius does not
        .accentLeft(accent, 3)         // the cell's left border
        .addParagraph(p -> p.text("The panel grows with this text when it is edited.")));
```

What is inside is written by the same writers as anywhere else, so it stays paragraphs,
lists, rows, tables and pictures a reader edits as usual, and the panel grows as they do —
which is the point of exporting DOCX rather than PDF. A container with no paint is not a
table: its children are written where it stood, indented by its margin and padding.

How it lands:

- **Width.** The table is as wide as the layout placed the container, which is as wide as
  its content when the content is short. Its text is given a point of slack past that, so an
  editor setting the text in its own face keeps the page's line breaks, and the slack comes out
  of the panel's right margin, so its fill and borders end where the page ends them. Widened by
  it instead, `CompactMono`'s and `EngineeringResume`'s cards stood their right border 1.6pt
  right of the page's in Word, and 0.6pt with the slack in the margin. Where the margin cannot
  hold it, a heading underlined by its bottom border with no padding, or where a line Word sets
  wider than the page, at its size to the half point, runs further into the margin than the rest
  of it holds, the table keeps that much of the slack, and the report names it (`right end`):
  Word cuts off what passes a panel's edge, the stop ending a line of a role card set at 7.5pt
  where the page sets 7.25. A panel its cell already holds in, its right border held clear of
  the cell's edge or its left border hanging out of the cell, keeps nothing of the slack in its
  table, and gives no more of its margin than holding it in takes.
- **Borders.** The page centres a border on the panel's edge; in a cell, Word keeps a cell's
  border inside the cell. Half of each border comes off that side's margin and the table
  widens by the other half, so the text and the border land where the page draws them. On the
  left, a nested panel set in from its cell's text keeps of that half what it is set in by,
  and all of it set in half its border or more, as both editors set its text its border's centre
  and its margin in (see the left edge, under **Nesting**). A panel in the body is the exception
  on its left: Word 16 and LibreOffice on Windows centre a
  body table's left border on its edge, as the page does, and start its text at its indent,
  the margin past that edge, so its left margin is the whole padding and the table is no
  wider on that side. An older LibreOffice — the build on the Linux CI — reads the indent as
  the table's edge, its text a margin further in, and sets such a panel's text about a
  padding right of the page's.
  Measured on `ModernInvoice`'s 4pt accent, half of it taken off the margin stood every line in
  the panel 2pt left of the page's, in Word and LibreOffice alike.
- **Borders above and below.** Word sets a panel's content below its whole top border and its
  margin, and ends the row its margin and its whole bottom border past the content; the page
  strokes both borders on the panel's edge. So half a border reaches past the panel above and
  below, and as much of its inner half as the padding falls short of it. The space round the
  panel takes that first, the border then standing where the page strokes it; then the panel's
  padding, the border drawn that much inside the panel's edge and the content where the page
  sets it; above, then, the room over its first line. What none of them takes stands the
  content, or the block below, that much lower, and the report names it: on the panel for its
  top border, on the block below for its bottom one (`space above`). A panel's border is
  written from two to ninety-six eighths of a point, as a table cell's rule and a rule are: a
  width that, rounded to the eighth Word counts in, is thinner than a quarter of a point or
  wider than twelve is drawn at Word's thinnest or widest, and named (`border width`). A shape container's
  borders, its layers centred in it, stay inside its outline, which its row holds less them as
  wide as Word draws them, two and a half twips an eighth of a point rounded down (measured:
  taken off at the 0.7pt the page strokes, a 20.3pt chip whose border Word draws 0.75pt wide
  stood a twip taller in Word and LibreOffice on Windows). Measured in Word 16 and
  LibreOffice on Windows alike on 2pt borders with no padding and with 1 and 4pt of it, every
  line stood where the page sets it, or as much lower as the report names: within 0.15pt in
  Word and 0.05pt in LibreOffice.
- **Height.** Word and LibreOffice on Windows read a panel's row's written height as its
  content's, its margins and both borders round it, so a panel the layout measures is held to
  the page's height less its padding, and a shape container to its outline's, less its borders
  and margins.
- **What hangs below.** What a panel's content leaves below itself past where the page ends it
  — a last line held to an icon, the border of a card ending the panel, which that card's own
  padding takes first — comes out of the panel's padding below, then out of the space under the
  panel; the rest is named (`space above`). A card's border ending a row's cell reaches past the
  row only by what the row's room under that cell does not hold; ending a table's composed cell,
  whose content the layout does not measure against its row, it is named on the card, its row
  standing up to that much lower. So is the tenth of a point of the paragraph Word keeps between
  any two tables, which it would otherwise merge, where the space between them does not take
  it.
- **Indent.** In the body the table's `w:tblInd` places its cell's text, the padding in, and
  is written even when it is 0 — a panel bled to the paper's edge by a negative margin its
  padding takes back. Unwritten, Word 16 puts the table's edge on the margin and the text a
  padding further in (measured).
- **Nesting.** A panel inside a panel is a table inside its cell. So is a row, its cells
  unshaded, so the panel shows through them. A row that paints its own box
  (`RowBuilder.fillColor`, `stroke`, `borders`) is a panel of its own, in or out of another
  outside a table cell, holding its columns as a nested table without its padding. A table keeps its own cell fills, and a cell
  no style fills is written white, as the page draws it on the card. Word draws a table's
  right border outside its right edge and, on screen, cuts off what passes its cell's edge
  and draws the cell's gridline there; a bordered panel reaching its cell's edge ends its
  whole right border plus half a point short of that edge, the points taken from its right
  margin and no more than it holds, so its text keeps its place and width. The cell's own
  right margin, a row's gap beside the cell, holds what of the border passes the cell's text,
  where the cell draws no right rule of its own that may cover it:
  held in at the text, the borders of cards beside a gap stood 0.6 to 0.9pt left of the page's
  in Word, and stand 0.3 to 0.6pt right of it. The report names how much narrower than the page
  draws the panel its table is written (`right border`); where its border then stands is
  Word's (measured: 0.8pt left of the page's for a table 1.7pt narrower). What the
  right margin cannot take in, a shape container's included, since its padding is set round its
  outline, still passes the cell's edge where the cell's own margin does not hold it, and is
  named with it, about how far: reckoned, as Word drew them, with the table starting at the
  cell's text and its whole border outside it. On the left, the page centres a panel's left
  border on its cell's text edge, half of it outside, or sets the panel further out by a margin
  below zero. LibreOffice and Word start a nested table at its cell's text: the panel stands up
  to that much right of the page's, its left border and fill, and with a margin below zero its
  text too, and the report names how far (`left edge`). Measured, 3pt accents stood 1.5pt right
  of the page's in LibreOffice; in Word, 1.55 to 1.73pt in every cell measured — a row's or a
  table's, filled or not, a filled panel's, and a row's inside a filled or a ruled panel. Its
  table, half that border wider than the panel, gives up the whole border — the half it is
  wider by, and what its left margin gave back of the other — so its right end stands where the
  page's does, where it ran the whole border further right (measured: a rail with a 3pt accent
  ended its fill 3.07pt right of the page's in Word and 2.99pt in LibreOffice, and 0.07 and
  −0.01pt once given up; `CompactMono`'s rail 0.9 and 0.86pt, now 0.06 and −0.04pt; bordered
  cards 0.43 to 0.64pt in Word and 0.35 to 0.54pt in LibreOffice, now 0.24 to 0.35pt and 0.09
  to 0.22pt, as a bordered panel's right border stands in a cell).
  What holding its right border in from the cell's edge takes counts towards it. A line set
  past its text further than its margin holds takes back what of it the cell does not take,
  and the panel is named wider (`right end`): `EngineeringResume`'s role card would lose the
  stop ending its line otherwise.
  Both editors set a nested panel's text its left border's centre and its margin in. A panel
  set in from its cell's text by half that border or more keeps its whole left padding as its
  margin, and one set in less keeps what it is set in by of that half: less the half,
  `CharcoalGold`'s headings, set in from their column's edge, stood their text 0.72pt left of
  the page's in Word and 0.71 to 0.81pt in LibreOffice, and a card set in 5pt from a filled
  panel's text, with a 2pt accent, 1 and 0.9pt (measured; now 0.12pt and 0.04 to 0.14pt, and
  0.06 and 0.1pt, their bars where they were).
- **Keeping together.** A `keepTogether()` panel the layout placed on one page is a row
  Word may not split. Anchors on the blocks inside a panel carry as they do anywhere else, and
  so do their keeps, but Word and LibreOffice do not hold them where the panel's row breaks over
  a page: they break it where its lines run out (measured: a stack of three lines, or a section
  kept together, that the layout moved whole to the next page inside a panel stood with two of
  its lines at the foot of the page above, in both, and a heading kept with the line under it
  stood there with that line on the next page). The report names a block kept together, a layer
  stack, a shape container, a canvas, an alignment wrapper or a block kept with the next that the
  layout moves to a new page inside a panel that runs on there. One moved whole that Word cannot
  split — one line, one picture, a drawing, a row that may not split — is not named: a painted
  section kept together, whose own row may not split, and a row in the panel move whole, as the
  page sets them.
- **Page breaks.** Word breaks no page inside a table cell (measured in Word and LibreOffice
  24.2: a run's page break and a paragraph's break before it, in a table of the body or one
  nested in a cell, left what follows on the same page), so a page break among a panel's
  children, or among those of a section or a panel inside it, at any depth, closes the panel
  there and opens it again after the break, each table holding its part of every section and
  panel the break runs through. The page goes on with them at the top of the next page, with
  no padding above, its own or theirs, so the tables after the first have none; what follows
  the break stands the spacing of the container it is in below that top, as the page sets it.
  The page breaks no page in a row's column, a table's composed cell, a layer stack's layer — a
  stack of one layer included — a shape container's layer or a canvas: there a break is a box of
  no height, the spacing of its container on either side of it, and the export writes no break,
  the spacing on both sides (measured: a section of two parts with a break between them, in a
  row's column, a stack's column, a band, a stack of one layer or a table's cell, came out on
  two pages in Word and LibreOffice 24.2, the break written after the table or between the
  stack's layers, where the page has one). A margin set on such a break, which the page counts
  there, is not written. A panel there is written whole. A break in an alignment or
  an anchor's wrapper inside a panel is not cut; the page breaks no page in an alignment either,
  and the export still writes that break — in its place in the body, after the table in a
  panel.

  In the body a break stands on a line as tall as the document's text. Where that line does not
  fit, Word and LibreOffice move it to the next page and break that page too. So where the page
  has less than two lines of the document's text free above the break (35pt at the default
  14pt), in an export without a layout, and where one break object is added at two places, the
  line is 0.1pt tall. Bottom padding and margins above the break count as taken, also where the
  document leaves them out. Under text that hangs out of a canvas, a layer stack or a circle, a
  shape or space beside it counts from the foot of that text, as the document holds it. Do not
  type on such a line: the text prints over the line above. Press
  Enter at the end of the last text instead. With formatting marks shown, Word writes no "Page
  Break" there. A break keeps its line where the document, or one of the documents of
  `GraphCompose.documents()`, ends with it, before a break at which the page margins change, and
  where its paragraph also holds a drawing, a bookmark or the room of a canvas. A page too many
  is still possible: where less is free than the bottom padding or margin under the last text,
  and where the editor sets a page lower than the layout, by about 19pt or more in the default
  size and by less in a smaller one.
- **Over pages.** A panel in the body that the layout breaks over pages inside a table it holds
  — one of its own children, and the only one it breaks over pages — is a table a page: cut at
  the row each page starts with, the part after a cut opening with copies of the table's header
  rows and no padding above, as the page goes on with it, a part before a cut with no padding
  below, as the page sets the rows down to the page's foot, and a hairline paragraph between the
  parts breaking the page before itself, which adds no page where the part above fills its own;
  where the page after the cut has other top and bottom margins, that paragraph ends a Word
  section instead (*Margins that change from page to page*, above). Written as one table, Word
  broke the panel's row where its lines ran out and repeated no header
  row of the table nested in its cell (measured in Word 16 and LibreOffice 24.2:
  `ObsidianInvoice`'s and `SubscriptionInvoice`'s line items over two pages stood 24 to 30pt
  high in Word on the second, its header missing, and over three pages a row stood a page early
  in both; cut, every line stands on the page the layout sets it on, there and in cards padded 6
  and 12pt). The page breaks are fixed there, and the report names the cut; a part after a cut
  stands about its top border's width lower than the page sets it, Word and LibreOffice drawing
  the border inside the row where the page strokes it on the panel's edge (1.1pt under a 1pt
  border, 2.8pt under `SubscriptionInvoice`'s ruled top). A panel is not cut where the page it
  runs onto starts outside its table, where that page's first row continues a merged cell or a row
  from it on holds a field, where the table's header rows hold a bookmark — an anchored card's —,
  a drawing, a numbered item or a field, nor where the page above sets the panel's rows nearer its
  foot than the borders Word sets inside the part there take, and a point for the editor's lines,
  where Word would set the last row on a page of its own; the report names each such page, and a
  panel cut at no page as written whole. Anything else the layout moves or breaks over
  a page inside a panel — a block kept together, a stack, a paragraph — is left to Word, a block
  kept named as above.
- **Measured.** Cards stacked in a row's columns, panels nested in its table, and a card set in
  from a filled panel's text stand where the page sets them in Word 16 and LibreOffice on
  Windows, as far as the left edge and the right end above say.

Not representable:

- **The corner radius.** A cell is rectangular. The panel renders with square corners, the
  report names it on each panel (`corner radius`, `APPROXIMATED`), and the export logs one
  warning per export.

## Pictures and icons in a line

A picture, an SVG icon or an emoji in a line of text is a picture in Word, in its own run
between the words around it, at its size:

```java
page.addParagraph(p -> p
        .inlineSvgIcon(phone, 12, InlineImageAlignment.CENTER)
        .inlineText(" +44 20 7946 0000 ")
        .inlineEmoji(":rocket:", 14));
```

- **Where it sits.** Word stands a picture on the line's baseline; the page centres it on
  the line, or sets it on the baseline or at the text's top or bottom. The picture is
  raised or lowered by `w:position` to where the page's alignment and `baselineOffset`
  put it, from the layout's measure of the paragraph's first line — in a list, the list's
  text on a line as tall as the item's own tallest picture. Word honours that on a picture;
  LibreOffice does not — measured, a picture written at 0, −2, −10 and +10pt stood in the
  same place, on the baseline. So a picture this export draws itself — an icon, an emoji, a
  shape — that the page raises above the baseline carries the rise as transparent rows
  below what it shows and needs no `w:position`: it stands where the page puts it in both
  editors (measured in LibreOffice, a 3pt separator dot within 0.06pt of the page). One the
  page lowers below the baseline — an arrow or a checkbox as tall as its line, a 12pt icon
  on a line of 14pt text — keeps `w:position`, and in LibreOffice stands on the baseline,
  higher than on the page by as much as the page lowers it: 1.5 to 3pt for those. An
  author's own picture is written as given and always moved by `w:position`.
  Every picture of a paragraph is moved by its first line's measure, so one on a later line
  of another height stands apart from where the page sets it on its own; and where the
  paragraph's lines are not read — with no layout, for one — nothing moves a picture beside
  text, and it stands on the baseline. The paragraph's report note names either: one the page
  sets by its alignment where no line says how far, and otherwise from half a point. A list
  item's pictures, its marker's and its own, are all moved by the list's first line, its height
  raised to the item's own tallest picture, where the page moves each by the item's line that
  holds it, a marker's by the item's first: an item in another size or face than that line, or
  a picture on a later line of another height, stands higher or lower than the page sets it
  — measured, a 20pt item after a 9pt one, its dot 2.8pt lower in Word 16 and 2.9pt in
  LibreOffice 24.2 — and the report names it where the raise, in Word's half points, is not
  the one that line gives (`list picture`), and where the item's lines are not known, as for
  an item the layout runs onto the next page. Where no line of the list is read — composed in a table cell and not
  matched to its lines — they stand on the baseline, named as a paragraph's are there; with no
  layout, the section's note says it where the page sets them off the baseline.
- **Line height.** Lines are written at an exact height, and the editor clips a picture
  to it — where in that height it puts the baseline is its own, so no fixed room is
  enough: measured in LibreOffice, a 14pt icon centred over 9pt text lost its top up to
  a 17.6pt line. A paragraph holding a picture that rises above its text's ascent or hangs
  below its descent — where Word puts it, or on the baseline where LibreOffice does — is
  written with its lines *at least* the height the picture reaches where Word puts it
  instead, so the editor grows the line to the picture rather than clip it: LibreOffice,
  standing it higher, grows the line further on its own. Word has one line height for a
  paragraph, so every line of it is then at least that reach and otherwise as tall as the
  editor's own font makes it — for 14pt text, about 2.5pt taller than the page's in
  LibreOffice. A picture that stays inside the text in both editors keeps the exact
  height; a 12pt icon on a line of 14pt text leaves it, since on the baseline it rises past
  the ascent.
  Such a paragraph of one line of text, in a Word paragraph of its own, keeps an exact line
  at the page's height of it instead — the page makes that line tall enough for its pictures —
  and Word sets the text on the page's baseline and the pictures with it, where the page
  puts them. What a picture's ink reaches past the line, into the gap above or below as the
  page draws it, the line takes from that gap, so the lines keep the page's pitch:
  `TimelineMinimal`'s contact lines, a 10.5pt icon beside smaller text, had grown 0.9pt each
  in Word and 2.2pt in LibreOffice. The line keeps half a point past the ink on either side
  as well, taken the same way where there is room: Word rounds the picture's position and
  the text's to half points each, and an icon as tall as its line lost 0.2 to 0.4pt at an
  edge without it. Where the space above is shorter than the ink's reach above the line —
  as it can be for the first line of a page or a cell — the line is grown "at least", as
  before. The ink below is taken from the space above what follows, as much as that space
  holds. A paragraph
  of several lines, a line holding only a picture — not seated
  on the page's baseline, having no text — a list item, a table's text cell and a line set
  beside another are grown as above. At the end of a cell, the ink below the last line comes
  out of the space the cell holds under it. In a row, or a stack written as columns, what
  passes that, less the room the row leaves the cell or the column on the page, makes Word's
  row taller and comes out of the gap under it; in a panel it comes out of the panel's padding
  below first; at the end of a table's composed cell, whose content the layout does not measure
  against its row, it still makes the row taller. LibreOffice stands such a picture on
  the baseline, higher than the page does, and cuts what passes the line's top: a lowered
  icon stands up to its drop too high there, its top cut, where its text is in place.
- **What an icon is.** An SVG icon — an emoji among them — is drawn into a transparent
  picture from the same layers the page draws, by the raster the PPTX export falls back
  to, so it looks as it does on the page, but for a gradient, which that raster draws flat,
  in its first colour. The text it stands for is the picture's
  description, which a screen reader reads; it is not a character a reader copies or
  searches. The report names every icon a picture, an icon's text its description, and a
  gradient drawn flat.
- **Links.** A picture carrying a link, or in a linked paragraph, is inside the link.

- **What a shape is.** An inline shape — a `dot(...)`, an arrow, a chevron, a checkbox,
  any `shape(...)` — is drawn into a transparent picture the same way, from the outline,
  fill and stroke the page draws, each layer centred in the run's box as the page centres a
  checkmark in its frame. The page draws a stroke centred on the outline, so half of it lies
  outside the run's box — more at a sharp corner, where the miter runs out to the point —
  and the pixels that smooth an edge lie just past it; the picture takes, on each side, as
  far as that ink reaches there, and a pixel of the raster (a quarter point, at its four
  pixels a point), and is lowered by what it takes below, so the
  outline stands where the page has it, no edge is cut, and a shape takes that much more
  room in the line than on the page. The text beside it gives that room back, its letters
  set closer in whole tenths of a point, where it has letters on one line. Where none does — a
  shape opening its paragraph or following a picture or a line break, the right of one before
  pictures alone, a shape in a list item or a right-to-left line — the shape's report note
  says, from half a point, up to how far that moves it and what stands beside it in its line.
  Word sets the line from the side its alignment names: from the left, the room on a shape's
  left moves it, and the room on either side what stands right of it; from the right, the
  other way about; centred, each by half. The paragraph is taken as one line, so a shape the
  page sets at the start or the end of a later line is reckoned as one among its words. Nor is
  what the tenths miss named: rounded a letter at a time, they come to as much as a twentieth
  of a point a letter more or less than the room, and to none of it in a run too long for a
  tenth a letter — a quarter point at most on the corpus's 62 documents. A list
  marker that draws a disc is written the same
  way, followed by the space a text marker gets. Word could hold a shape in the line, which
  this export does not write: the report names each shape among the words a picture.

## What a chip keeps and loses

A chip is a fill behind a phrase, and Word has one: `w:shd` on the run, taking any RGB.
So a status badge still reads as a badge and an inline `code()` span still reads as code,
in a paragraph and inside a list item alike.

```java
page.addParagraph(p -> p
        .inlineText("Invoice ")
        .inlineChip("overdue", DocumentColor.WHITE, accent)   // fill lands
        .inlineText(" — settle by Friday."));
```

What Word has no way to say is the chip's *shape*. Shading covers the glyph box, so:

- **The corner radius** is square in Word.
- **The padding beside the letters** is written as the room it takes. It becomes character
  spacing after the chip's last letter, which Word shades with the chip, and after the letter
  before the chip, which it does not — or, where that letter ends another chip, does in that
  chip's fill. The text after the chip then stands where the page puts it, and a
  right-aligned or centred line holding one starts where the page starts it. The chip's fill
  shows its padding on the right only. There are exceptions:
  - A chip that opens its line, or that follows a picture, has no letter before it, so its
    left padding is not in the file.
  - No space is written after right-to-left letters, so a right-to-left paragraph has
    neither side in the file, and Hebrew or Arabic in a left-to-right one neither. In run
    order such a letter stands at the word's left, and an Arabic one in a run of its own would
    lose its join.
  - No space is written after a symbol or an emoji. Java 17 does not keep a flag or a joined
    emoji sequence whole, and a run boundary inside one draws it as its parts.
  - LibreOffice sets no spacing after the last letter of a line, so a chip ending a
    right-aligned line has its letters its right padding further right there than in Word.
    One ending a centred line should be off by half that, though only the right-aligned case
    is measured.
- **The padding above and below** the letters is not in the file.
- **Spaces closing the paragraph.** Word draws nothing for the spaces at the end of a
  paragraph, their shading included, so a chip of spaces closing its paragraph — a white
  cut-out behind a heading — would lose its fill, and a centred or right-aligned line would
  stand half its width or its width right of the page's. The export writes those spaces as
  no-break spaces, which Word fills and counts in its line, so such a line stands where the
  page sets it (measured in Word 16). A last line they would fill to its end is not measured.
  LibreOffice 24.2 draws neither kind: its fill ends at the letters and such a line stands
  right of the page's, and the chip's note says so.
- **A padding below zero**, on any side, is not in the file either. The page draws the fill
  inside the letters' box there, and moves it up or down by padding above and below that sum
  to nothing; Word shades the letters' box whatever the padding is.

What is lost is recorded as `APPROXIMATED` in the export report, per chip, so a caller can
see which phrase lost what — down to whether its left padding is unshaded space, in another
chip's fill, or not in the file.

A `w:shd` fill is opaque, so a translucent chip — `inlineCode(...)` is a fifth-opacity
grey — is flattened first against what Word paints underneath it: the paragraph's own
shading, the cell's, or else the colour the page paints under the paragraph, a page
background included. Written at full strength the default code chip would be a solid slab
where the page has a tint; flattened, it is the colour the PDF shows. The chip agrees with
the file it is in — a translucent *container* fill is flattened too, and a chip on it
composites over what was written. And the chip stops being translucent: shade that
paragraph another colour in Word and it keeps the tint it was flattened to. That is
recorded with the rest.

## Translucent colours

A colour with an alpha below full (`DocumentColor.rgba(...)`, `withOpacity(...)`) keeps it
wherever Word holds an alpha, and is flattened where it does not:

- **Text** keeps it: the run's colour is written with its transparency as Word's text fill
  (`w14:textFill`, Font → Text Effects → Transparency in Word), and `w:color` keeps the
  colour as authored. Word takes the colour from the text fill and LibreOffice from
  `w:color`, each with the fill's transparency, so both draw the page's tint (measured in
  Word 16.0 and LibreOffice). A body colour that is translucent is the Normal style's, which
  both editors take the fill from; a run of another, opaque colour writes an opaque text fill
  of its own, as does a list's marker, so neither takes the style's. The fill is the last of
  a run's properties, as Word writes it, and each part holding one — the body, the styles,
  the numbering, a header or footer — marks Word 2010's namespace as one a reader that does
  not know it may skip (`mc:Ignorable`). Word sets such text as drawing when it saves the
  file as a PDF, so that PDF holds no text layer for it; the Word file holds the text.
- **Drawings and pictures** keep it: a shape's fill and outline carry their alpha in
  DrawingML, and a page background's too; an inline shape, an icon and a barcode are
  pictures with an alpha channel.
- **A cell's shading, a border and a rule** hold an opaque colour only. A translucent panel
  fill, a table cell's fill and a rule drawn as a paragraph border are flattened against
  what Word paints under them, so the file shows on first opening the colour the PDF shows.
  Inside a panel or a cell the export shaded, that is the shading as written: a panel
  flattened at its centre is one colour wherever its content stands. On the page, it is the
  colour the page paints there — the fills the layout draws before the block, composited at
  its centre: a white rule at half strength over a navy sidebar is a pale navy, not white. A
  page background counts; a row's own fill does not: what stands on it is written in the row's
  panel, on its shading as written. A panel's borders and a cell's rules are flattened against the block's own fill
  where it has one, since the page draws them over it. A wholly transparent fill is no
  shading; a wholly transparent border is drawn in the colour under it, so it keeps its room
  in the row.
- **Where the page's colour is not known** — a picture, a barcode or a gradient there, a fill
  drawn under a transform, content composed in a table cell, or no layout at all — white
  stands in for it. A text header's or footer's separator runs across the page, over
  whatever it crosses, and is flattened against white.

Each flattened colour is named in the export report as `translucency` — once for a panel,
once for a table, for each rule, and once for each separator, however many headers it is
written into; a chip's on its `inline chip` note. What it stops being is translucent:
recolour what is under it in Word and it keeps the colour it was flattened to.

## What falls back

- **A document the engine cannot lay out → the same export, without measured geometry.**
  The export asks the session for the resolved layout (see "Measured geometry" above). A
  document that the fixed-layout pipeline refuses — a list item made of inline runs
  without marker geometry, for instance — still exports: the failure is logged once, the
  report's note on the section ends with what stopped the layout (`…; the layout failed:
  Table 'TableNode' width 1000.0 exceeds available width 360.0.`), and the writer falls back
  to what the document itself states. A backend reads the same reason from
  `SemanticExportContext.layoutFailure()`. In that fallback a table's
  width is written only when the author stated one or every column is fixed, a row's
  columns only when they are weights, an even split or fixed, and no line height is
  written at all. An `auto` column and the flex path are measurements, and a guess in
  their place would be right for a table whose text fills the line and wrong for one
  holding three short values. A table's fixed column beside an `auto` one is written with no
  width either, the grid being every column's or none, and so is a row's fixed or weighted
  column beside an `auto` one. A row its arrangement or a growing spacer divides has columns
  Word sizes; what an alignment or a stack's layer is set at across the width is written from
  the left, and a layer its offset moves up or down is written where its stack starts; a
  paragraph's vertical alignment in its line is not written, and a list item's pictures
  stand on its text's baseline; and the keeps the page makes — a block kept together or with the next, a table's row
  in one piece, a row of columns — are written only where the layout shows the page held them on
  one page, so none is (a repeated header row is still kept with the row under it). The
  report's note on the section names each of these the section holds. A drawing, which stands
  where the layout puts it, has no place and is dropped, each with a note of its own saying so;
  a rule is written as one still.

- **Charts → Word charts.** A chart is written as Word's own chart: a chart part drawn inline,
  in a paragraph of its own, at the size the page draws it, with its numbers in a workbook
  embedded with it, so a reader edits them in Word through *Edit Data* and the chart redraws.
  LibreOffice opens and draws it as well. The part carries what the page's chart is built from:
  - bars vertical or horizontal (the first category at the top, as on the page), grouped or
    stacked, their gap and overlap taken from the page's bar width;
  - lines straight or smoothed, with point markers, value labels and an area fill;
  - pies and donuts with the page's start angle and hole size, a slice's label as value,
    percentage or category, and a legend listing only the slices the page draws, a zero or
    missing one left out;
  - each series' or slice's colour, the value axis's bounds and step as the page computes them,
    its number format, its grid lines and tick labels, the legend's side, and the axis, legend
    and label text styles.

  Measured in Word 16 and LibreOffice 24.2 against the PDF on one chart of each kind: the text
  after a chart stands within 0.1pt of where the page puts it, and a chart the page moves to the
  next page moves there in both. Where a paragraph near a page's foot leaves one line on the
  next page, Word carries a second with it: the export writes no widow control.

  The chart's plot is pinned where the page draws it — a pie's disc, the rectangle a bar or line
  chart's value grid spans — so its grid lines stand where the page's do in both editors; left
  to itself, Word set a 483pt bar chart's plot 16pt shorter. Where the page leaves the axes'
  labels less room than Word wants, Word takes a few points from the plot (4.4pt and 3.9pt
  measured). A donut's slice labels are laid out by hand where the page sets them, outside its
  ring, and Word sets them there; LibreOffice sets them about 11pt nearer the hole. A donut's
  centre text is a text box of the chart's own over its hole — within 0.4pt of the hole's centre
  in Word and 0.1pt in LibreOffice. The legend is placed where the page draws it as well — left
  to Word, a legend under a pinned plot stood on the category labels — and both editors keep a
  legend at the top inside the chart's frame, about 9pt lower; LibreOffice sets a pie's legend at
  the foot higher, 4pt on a pie 302pt tall and 16pt on one 483pt tall. Word lays the rest of the chart out
  itself — its axes' labels, the legend's keys and spacing — and the chart's report note says so.
  The note also names what Word's chart has no setting for:
  - a monotone curve is written as straight segments between its points: Word's and
    LibreOffice's smoothing passes beyond the points (below a point's value, measured in both),
    which a monotone curve is chosen not to do;
  - a smoothed line over an area fill: Word fills under straight lines between the points, so
    the fill stands off the curve in wedges, and LibreOffice draws the line straight as well;
  - an area chart's missing value, which Word leaves as a gap as the page does and LibreOffice
    fills down to the axis;
  - a stacked bar chart's totals, rounded bar corners, a gradient series paint (written as its
    first colour), bars so many that the gap between their groups passes the widest Word takes, a
    gap between slices, a counterclockwise pie (written clockwise) and point markers that are not
    round;
  - Word's legend keys and spacing, a key about half the page's square swatch, a line series' a
    stroke through a marker, so a legend above or below the plot starts where the page's does and
    ends short of it, its last entry 18 to 23pt left of the page's in a row of two and 41 to 47pt in a row of four in both editors; and a legend at the top set about 9pt lower; a pie's legend at the foot, which LibreOffice sets 4 to 16pt higher; and a legend beside a stack of columns, which Word and LibreOffice list from the top of
    the stack down;
  - a number format with a divisor, separators other than `.` and `,`, grouping other than by
    thousands, or more than digits, grouping and decimals. An Excel format code's optional
    decimals (`#`) show as the page's do, but where no decimal must show, Excel keeps a whole
    number's decimal point (1 reads "1."): numbers shown both whole and fractional — an axis's
    ticks 0, 0.5, 1 — are written with as many fixed decimals as they need, and the note says so.

  The chart's left margin and padding are not in the file, as a picture's are not. A chart that
  is all a table cell draws — alone, or with text, lists and wrappers that paint nothing beside
  it — is a Word chart in that cell, and nothing of its drawing is drawn there. One beside other
  drawings in its cell, whose strokes the export cannot tell from the others', or in a table
  composed in a cell, is still written as its data table, a categories-by-series table in the
  chart's own value format, and is drawn as well, over that table; its note says so. See
  [charts.md](charts.md).
- **A canvas → its contents.** A canvas's drawings stand where it places them; what it
  writes — text, pictures, tables — is written one block after another inside its margin and
  padding, unless it is written over its page (next item). The places it gives them and the
  width its text wraps at are not carried, and the report names each one it loses. Its height
  is held: the room under what it writes is the
  space below it, which the next block takes or the cell it ends holds. One that only draws
  holds its whole box in a flow, a cell, a column, a band's layer or a shape container's
  layer — not before the first block a band's layer writes, nor in drawings held whole round
  it, which measure that room already, nor as a layer of a stack of several layers, a shape
  container or a canvas. The report names what Word cannot hold: what it writes, one block
  under another, running past its height; a drawing in what it writes, which takes no room in
  Word; and a height not measured, in a table's composed cell or with no layout. A canvas's
  clip policy paints nothing on the page either. So a canvas whose text runs top to bottom in
  reading order from its corner reads in Word as on the page. One whose blocks read down — each
  at or below the foot of the one before, however far across or apart — is written so too, where
  a reader of the flow reaches its text, a CV's name over its title included, and each block
  stands as far below the one before as it places it, the first as far below its corner; the
  room owed under it is what it leaves below the foot of the last. Written one block under
  another from its corner, `MintEditorial`'s banded masthead — a canvas pulled up to the page's
  top edge by its margin — lost the 3pt between its name and its title and owed 48pt too much
  room under them, and the CV took three pages in Word 16 and LibreOffice 26.8 where the page
  takes two; its lines now stand within 0.24pt and 1.3pt of the page's, as without the band. A
  negative top margin's pull comes out of the space above the first block, so a table first stands
  where the page sets it, and on a page the canvas opens the line holding its top edge holds that
  space. Each block also stands as far across as it places it, and as wide as it lays it out —
  the canvas's width less the block's margins, or the width the block sets itself — where the
  page breaks its lines: a paragraph placed 40pt across stood 40pt left, and a canvas narrower
  than its column broke its text at the column's width; paragraphs, a list, a picture, a table
  and a section placed across now stand within 0.2pt of the page in Word 16 and LibreOffice 26.8,
  their lines breaking where the page breaks them. In a table cell or a painted panel, whose
  text Word keeps inside it, such a canvas still writes its blocks at its left edge, and the
  report names one that places a block elsewhere there. The report names a block it places higher than
  the foot of the one before or than its corner, which Word sets at that foot or corner, a first block that
  a negative top margin pulls up further than it places it below the corner (for a paragraph
  first, further than the space owed above the canvas too), which Word sets up to that much lower, and — for a canvas pulled up
  past the page's margin that opens a later page — the space above its first block where a
  paragraph opens that page with it, which Word drops there; a table, a row or a panel first holds
  it in a line of its own.
- **A canvas placing its text side by side → over its page.** A canvas in the body's flow that
  places what it writes side by side or out of reading order — a block starting above the foot
  of the one before it, as on a poster or a slide — and holds only drawing and plain paragraphs
  on one page is
  written over its page, as a block laid over the flow is: its drawings stand where the page draws
  them, each paragraph in a text box where the page sets it, anchored in a paragraph on its page,
  and the flow holds the canvas's room as space owed to what follows it on its page. A canvas
  alone on its page — a cover, a page of a deck — holds it in an empty line there, which carries
  its text boxes, and a
  page break right after it goes in that line. Where the canvas opens a page —
  one the layout moves it to, or one a page break starts — the room is an empty line as tall as
  the space above it there, its box and its bottom margin: Word and LibreOffice drop a
  paragraph's space above at the top of a page, and the paragraph under a canvas moved to a new
  page stood 139.8pt high in both while the room was that space. Written as its contents,
  `TwinOutputExample`'s one-canvas page had its 43 lines stacked at its left edge in Word 16 and
  LibreOffice, as much as 820pt across and 222pt down from the page; over its page, all 43
  stand within 0.6pt of it (Word 16 and LibreOffice 26.8, by baseline). A box set with one line
  is given a quarter again of its width to spare; one of several lines is given room for its
  lines as Word sets them and, where it can, none to take up another word. Set from its left,
  its box is its widest line at the size Word sets — a size the file rounds to the half point,
  12.3pt written as 12.5pt, comes out that much wider or narrower — and two points more, held a
  point short of a line the page broke with the word it broke before, but never narrower than
  that widest line. Centred or right-aligned, it keeps the measure the page broke it in, its
  letters spaced to the page's width where Word sets them a point or more off, as in the flow.
  A block of the canvas's own flow laid over that flow on its page — a sidebar its margins give
  no room — writes no paragraph there either, so a canvas that shares its page only with such
  blocks still holds its room in a line of its own, which carries their text boxes too, and a
  page break after them on that page goes in the line. A link, a
  bookmark, an anchor, a picture, a table, a list, a spacer, a chart, a barcode, a row, a nested
  canvas or a transformed block it holds keeps the canvas written as its contents, as does a
  canvas spanning two pages, or in a table cell, a painted panel, a band, another overlay or a
  stack of one layer; the report names the
  places those lose. Text in a text box stands outside
  the flow: what is typed into it moves nothing round it, and a reader of the flow alone does not
  reach it. The report names the canvas and each paragraph.
- **Columns drawn as layers → one table row.** A two-column page can lay its
  columns out as the layers of one stack, each inset to its band, so the name
  is drawn before the sidebar. Word has no layers. When every layer is a plain
  container at the stack's top-left corner, and the bands their padding leaves
  are either the same or apart, the stack is written as one row with a cell per
  band. Where layers standing across the bands keep a stack from being columns, a
  layer holding only drawing or a picture alone — a card's mark over the edge of its
  text, the rule between two cards — in a container that paints nothing is left out
  of them and drawn where the page puts it, and a stack on one page keeps its height
  as the row's least height, which such a layer may have given it. Layers sharing a
  band follow one another in its cell. A spacer that only
  keeps the place of another layer's content is not written, and the space above
  a later layer's first block is the gap the page shows, measured from the foot of
  a painted panel the block above sits in. Where a spacer inside a filled or bordered
  panel keeps the place of a later layer's content — a hero strip drawn with its name
  in one layer and its subtitle in the next — that content is written in the spacer's
  place, inside the panel, with the block enclosing it, held in across to where its
  own layer put it and at the page's distance from the spacer's top, and not again in
  its own layer. The content has to lie between the spacer's top and foot, and across
  within the content of the block the spacer sits in, to half a point; one that does not stays where its
  layer writes it. Two limits: a panel's table ends half its bottom border below the
  panel's edge, so the gap under it is that much too tall; and an `anchor()` on a
  container inside the later layer whose first block moved marks the next block
  written, and one whose blocks all moved is named as writing no paragraph. The later
  layer's own anchor, where the stack is written as columns, is marked from the
  moved block.
- **Overlapping layers → one band.** Any other layer stack of two or more layers
  writes them one after the other, as one band that keeps the page's distances: a
  spacer level with another layer's content only keeps its place and is not
  written, the space above the first block written and below the last is the
  page's distance from the stack's edges, and a later layer resumes the page's
  distance below the blocks above it, to its first block's content. Where a panel holds
  the band's first or lowest written block, the space above the band and below it is
  measured to that panel's box, since the panel writes its padding itself, as its cell's
  margins — and so is the resume between its layers, below a panel the layers before a
  later layer end in and above one that layer opens with:
  the outermost panel holding the block, as every panel between writes its own padding
  inside the cell above it. Which of the two is taken shows wherever the measured block
  sits inside an inner panel: below the band whenever its lowest block does, whether or
  not the outer panel has text of its own; above it only where the outer panel has none,
  since a leaf it holds directly is the first one either way. What stands above the
  panel's box, its own margin, is in that distance and not written by the panel: a table
  carries no space of its own, and the margin it owes above itself is replaced by the
  space the band resumes with. Measured to
  the text instead, a card of 14pt padding under an icon laid over its corner stood its
  text 13.99pt low in Word 16 and 13.98pt in LibreOffice, and the paragraph under it 28.02
  and 27.98pt, one of 20pt padding 19.99 and 40.02pt in Word, one with a 10pt margin of
  its own 13.95 and 28.06pt, and one holding a further panel of 6pt 13.99 and 34.02pt —
  the card's padding over again above its text, and both paddings over again below it;
  measured to the panel's box, all of them stand within 0.06pt of the page. Measured to
  the text, a band's resume did the same one layer down: a caption laid under a panel of
  6pt padding stood 6.0pt low in Word 16, under one of 12pt 12.0pt, and a panel written as
  a later layer its top padding low; measured to the panel's box, while it stands on one
  page with the block it holds, each stands within 0.1pt of the page. A panel in a row of
  a later layer keeps its own margin in the row's cell, since the row's table takes the
  resume: left in the gap, it stood 8.1pt low. The icon, anchored in the
  card's text, stands on the card's corner as each editor sets the card
  (`icon_over_card` in the fidelity corpus holds the lines, not where the icon stands). What a
  later layer's first block holds above its content past the page's distance — a
  margin, a padding, a contained picture's room reaching above where the layers before
  it end — comes out of its own
  edge, in a band as in a column's cell, where the block is a paragraph, a picture, a
  list or a table in its layer's own flow — under plain sections and containers, and
  alignment and anchor wrappers — its edge above at zero or more; not in a row,
  a panel or a nested stack: a row or a nested stack keeps the gap to the block's box,
  a panel on its page the gap to its own box, whose padding it writes itself — which
  wins where the panel stands in a row, less the margin the panel writes in the row's
  cell — and each names the overlap from it: a panel the layer opens with from its box,
  so one the page starts over the layers before it is named though its text starts
  below their end. Kept whole, a caption with a 20pt margin 7pt under the line above stood 12.7pt
  low in Word and LibreOffice, a picture contained in a box level with that line 12.9pt,
  and a table with a 20pt margin 12.6pt. A list a layer opens keeps its own margin and
  padding after the layer's resume, as a table does: lost there, a list with a 20pt
  margin opening a band stood 20pt high, and one in a later layer 7pt. A badge — a ring,
  drawn, with initials centred
  in it, over a spacer that keeps its place in the flow — writes its initials where
  the ring centres them and keeps its height below them. Each layer is held in across
  to its box in the stack, with a few points to spare on the side its text does not
  lean on. A shape container written as a panel holds its layers in from the cell's
  edges, inside its outline. One written as inline layers holds them in by as far as
  their box stands in from the container's edges, but from the edges of the block the
  container stands in, set in by its margin and padding: in a container narrower than
  that block the right edge of their room runs that much further right, past its
  outline, so text that wraps runs past the outline and centred or right-aligned text
  stands right of where the page sets it (see "Shape containers → panels or inline
  layers"). A block in `addAligned(...)` is held in
  the same way, to where the alignment puts it — composed in a table cell, a paragraph
  where the lines its table laid out for it stand and a picture where the alignment sets
  one of its written width; any other block there, or one inside a panel or another table
  in its cell, is written from the cell's left and named, a drawing aside, which its table
  draws where the page draws it. A layer the page sets past the stack's edge stands out
  past it as far, by an indent below zero, its box's own width and no more: a stack at the
  page margin with a layer offset 20pt left of it has that layer in the margin. In a table
  cell, whose text starts no further left than the cell's own, it stands left only as far
  as the indents round it give, and the report names the rest (`layer offset`); its right
  side stays at the edge. Drawing is drawn as a shape where the
  page draws it (see "What is skipped") and does not count as content. A later layer
  the page starts above where the layers before it end — a caption over the foot of
  its photo, a label in a card's corner, text over text — is written under them, as
  Word writes one block under another; the report names it (`overlapping layer`) with
  how far above their end the page starts its highest block, a panel among them ending
  at its box's foot. A badge drawn over them is named for the line its initials hold
  there. So is a layer over the one before it in a column's cell. A layer stack
  composed in a table cell, or exported with no layout, has no place of its own, so it
  is no band: its layers are written one after another, and where more than one of
  them writes in the flow, its note says whether the page lays one over another is not
  measured. Where it writes one layer beside what it draws — a label over a drawn tile —
  that layer is set as the cell's text, across as its own text is aligned and as high as the
  cell's alignment sets it, and the report says where the page sets it is not measured
  (`overlapping layer`): measured, in a cell the export centres, Word 16 and LibreOffice
  24.2 set a top-left label 13.9 and 10.3pt lower than the page, and a centred layer of
  text set left 83pt left of it. A layer the page starts under the layers before it, but nearer them than
  its own margin above it, is written that margin below them, unnamed.
- **A layer stack of one layer → its layer, where the page sets it across.** It lays
  nothing over anything and is written as its contents, in the flow. Its layer is held
  to its box in the stack, as a band's layer is: an offset across moves it whole, past
  the stack's other edge as far, and it keeps the page's measure, its lines breaking at
  the page's words. In a table cell, whose text Word holds inside the cell, it is written
  where the stack starts; so it is composed in a table's cell, where the stack has no place
  of its own in the layout and its offset is named as given. An offset down or up moves
  the layer without making room for it, over what follows the stack or what comes before
  it, which Word's flow cannot do: it is written where the stack starts. The report names
  each (`layer offset`), but not a layer that only draws, which is drawn where the page
  draws it, nor one written where a band or a layer of a column sets the next block at the
  page's distance below what is above it: that distance holds the offset.
- **Text at the left and the right of one band → one line split by tabs.** A
  container or a layer stack holding two or more single-line paragraphs, all level with
  one another and each at least 4pt apart from the next across the page — a CV entry's
  title and its dates, or a title, a place in the middle and dates — is one Word
  paragraph: the leftmost paragraph's runs, then a tab and the next one's runs for each
  paragraph further along. The last one takes a right-aligned tab stop where its text
  ends on the page. A last text set from
  its start — aligned left in a layer placed from the left, with room past its end, as
  a bank detail's value is — takes a left-aligned stop where it starts instead, so an
  editor setting it a little narrower moves its end, not its start. A paragraph between
  the first and the last is held where the page sets it: a centred one by a centre stop at
  its middle, a right-aligned one by a right stop at its end, and a left-aligned one —
  whose box the layout shrinks to its text, so its layer places it — by a left stop at its
  start in a layer placed from the left, a centre stop at its middle in a centred layer,
  a right stop at its end in one placed from the right. A band with a paragraph the page sets over two lines or more, or
  in a right-to-left direction, or reaching onto another page, is written as before — as
  its layers, a band or a panel — and named as that form is. Its line runs from the
  top of the highest text to the bottom of the lowest; text standing out of its band
  takes that much from the gap on that side, as it does on the page. A Word paragraph
  cannot reach above its cell, so text standing above a cell of a table's first row
  takes that much out of the cell's top padding first, then — unless the cell is painted
  or framed — lifts the table out of the gap above it, as far as that gap goes, and the
  row's other cells start that much lower inside. Each paragraph
  keeps its bookmark; the line is the heading of the first paragraph along it that has one,
  listed in Word's outline by all its texts, and the report names a title that is not that
  line and the outline entry of every other paragraph on it, which is not written.
  Two texts closer than 4pt keep the whole band one after the other. Drawing in the band is drawn as shapes
  where the page draws it.
- **Shape containers → panels or inline layers.** A rectangle or a rounded
  rectangle, filled or outlined, holding text is written as a panel, as a
  section with a fill is: a table of one cell, its outline's size, the fill
  and border on the cell and its padding round it, its row kept on one page
  as the layout moves the shape whole. So is one composed in a table's cell —
  held to the cell where it is wider than the room the cell leaves, which the page draws
  it past: the report names how much narrower from a tenth of a point (`panel width`;
  measured, a 160pt panel in a 100pt cell stood 92pt wide in Word 16 and LibreOffice
  24.2, LibreOffice breaking its word) —
  and one placed in the body, outside any cell, laid over nothing and given
  room in the flow. Its corners are square, and a turned one stands upright; the
  report names both. Its layers stand in the cell at the height its first
  written layer is set — top, middle or foot, the top where the page starts
  a layer taller than the outline there — and across where the layout places them,
  a block set at the outline's left keeping the room the page laid it out
  in — the whole room, or a width it is given. Word sets a cell's content below its whole top border, where the page
  sets the layers from the outline's top, under the border: a shape set
  from its top takes the border out of the space above its first line, and
  the report names one with nothing there to take it. The row is held at
  least the outline's height, so the panel grows with text added to it in
  an editor. A clip that cuts what the layers paint past the outline's foot
  holds it at exactly that height instead: Word and LibreOffice cut a
  cell's content at an exact row's foot, as the page cuts it at the
  outline, but square, and hide text an edit adds there, which the report
  says. Layers running past the foot with no clip to cut them grow it, and
  the report says how far. Measured in Word 16 and LibreOffice 24.2: a note
  the page wraps over three lines inside a box 220pt wide stands in three,
  inside the box, within 0.03pt of the page's in Word; a clipped box shows
  the five lines the page shows, 1pt low under its border; the block under
  either box stands within 0.02pt of the page's in Word. LibreOffice 24.2
  counts a cell's borders inside the least height its row is held at, as it
  counts the row's margins (see "Line height"), where Word and LibreOffice
  26.8 add them round it: there a panel whose content is shorter than its
  outline stands up to its borders short — the narrow box 1pt, the block
  under it 1pt high, and the block under a card 0.6pt high, where Word sets
  it within 0.1pt. A card lengthened in Word grows with its text, and the
  block under it moves down with it.
  Any other container — an ellipse, a polygon or a star, one holding no
  text, one set as a band beside a drawing, one inside a layer stack, a
  row's cell or a panel — is written as inline layers, or drawn where it
  holds only drawing; a badge centring a few letters is drawn as one shape
  holding them, and a pill holding a title and its dates is written as one
  line (see "Text at the left and the right of one band → one line split by
  tabs"). DOCX has no portable equivalent of
  a graphics-state path clip, so the container's layers are written
  inline, in source order, without clipping — again with one warning per
  export, and a note on each container that writes a layer in the flow.
  The outline is drawn at its size and does not grow with what is written
  in the flow, and the layers take the room of the flow, not of the
  outline: in a container narrower than the block it stands in, the right
  edge of their room runs past the outline, so text that wraps runs past
  it, and the block under the container stands where the flow puts it,
  over the outline where its layers are written shorter than the page sets
  them. A
  container whose layers are all drawn — a tile, an icon, a badge holding
  its glyph — writes none: each layer is drawn where the page draws it, in
  the order the page stacks them, by their z-index. Word stacks drawings by
  the place each is given, a later one over an earlier one, and every drawing
  takes its place from where the page paints it, wherever and whenever the
  export draws it: a stack's layers, a band's and columns' marks, a table's
  cell drawings. Text is written in the order given. The places order the
  drawings behind the text among themselves, and those in front of it: Word
  draws every one behind under every one in front, and on a painted panel a
  layer framing text stays behind while one that does not stands in front,
  whatever their z-index.
  A panel's shading is part of the text layer, so it is painted over every
  drawing behind that layer — including one that belongs to a *neighbour* of
  the panel rather than to the panel itself. A drawing left behind the text
  on a layer above a painted layer beside it, an icon laid over a card's
  corner among them, was covered by that card wherever the two boxes met,
  in Word and in LibreOffice alike, however the page stacked them: measured
  at 300 dpi, an 18pt icon over a card drew 4343 pixels of its ink in the
  engine's PDF and none at all in either editor's. So the stack's order is
  carried into the document, and the same icon now draws 4339 of them in
  Word, where the page puts it, and all of them in LibreOffice 24.2 — there
  13.9pt to the right, LibreOffice placing a shape anchored in a table cell
  that cell's left padding further across than Word and the page do,
  whether it stands in front or behind. A shape a node paints itself,
  standing on a layer the page paints after a painted layer of an overlay it stands in — by z-index, the
  layers sharing one in the order they were given — is drawn in front of
  the text, where no shading reaches it. The order is the tree's, not the
  geometry's: such a shape stands in front whether the two boxes meet or
  not. A neighbour counts as painted where it, or anything it holds,
  carries a fill in the tree — wider than what the export shades in one
  direction and narrower in another, both deliberately. Wider, because
  whether a node that paints becomes a cell with shading is decided as it
  is written and the tree cannot be asked: a neighbour counted that writes
  no shading only lifts a shape nothing would have covered. Narrower,
  because a shape container's own fill is not counted, being usually drawn
  rather than written as a cell — where one is written as a cell, holding
  text, a shape above it is still covered, and named. A node bearing
  borders alone carries no fill and is not counted at all; a fill inside
  either of those is.
  Five things leave such a drawing behind the text. A box holding a line of
  the flow or a picture, which in front it would cover, as inside a painted
  panel. A line of text painted after it that lies over part of its box.
  A kind of the caller's own holding it, at any depth: its definition
  decides what it lays over what, which the export cannot read. Its node
  standing at more than one place. And anything drawn after it — in any
  overlay it stands in, or among what it holds, as a container's outline is
  painted before its layers — since
  Word draws every shape in front over every shape behind and lifting a
  shape the page covers with another drawing puts the lower of the two over
  the higher; a drawing the page paints before the shape is not asked
  about, the file keeping it below as the page does. That rule asks whether
  something is drawn over the shape, not whether it would have stayed
  behind — asking the second question was wrong at a picture drawn where
  the page puts it, at a badge handed over already in front, and at a shape
  whose node stands at more than one place. A table or a barcode drawn
  after the shape counts whatever it holds, both being written in the text
  layer from no shape. Only the overlays the shape stands in, and what it
  holds, are asked: a later block of a section or of the flow, which the
  page sets after the stack rather than over it, is not — so a layer offset
  past its stack's edge onto the next block can be lifted over it. Its price is that a shape with anything drawn over it
  carries no order at all, which
  `cv-sidebar_portrait` pays: it draws thirty-seven times over its painted
  sidebar, so nothing of it is lifted. A drawing that is not a shape a node
  paints itself — a picture drawn where the page puts it, a pass of the
  layout's own such as a timeline's rail — is never lifted, so over a
  painted neighbour it stays covered.
  The report names a drawing left behind wherever a panel it wrote a fill
  for lies under it, naming the drawing and one such panel, and in a
  document of several sections the section the loss is
  in. Five cases it names nothing for: a drawing under a panel the layout
  breaks across pages, whose box is the one its first page gave it; one
  under a panel composed in an authored table cell, which the layout gives
  no box of its own; one under a table cell's own shading, which belongs to
  a cell rather than to a node; a cell's paint the table draws itself; and
  the second panel over a drawing lying over two, one note naming one
  panel.
  The report names the clip — a shape container's, and a layer
  stack's that clips to its bounds — wherever it cuts what the layers paint:
  a square tile's corners in a disc, a label run past its chip, an ornament
  set past a sidebar's side. One composed in a table's cell, which has no
  place of its own, is named on its table. What is painted is measured from
  the layout's fragments as the page paints it, upright as the file writes
  it, and text from the outlines of its letters. A clip that cuts nothing is
  not named: an icon inside its box, a disc's initials, a photo filling its
  circle, a label whose line stands past its chip while its letters stay
  inside. Exported with no layout behind it, every node that clips is named.
  The outline is drawn as a shape where the page draws it — a
  star, a diamond or a path as custom geometry — and a picture that fills
  a container clipped to an ellipse takes the ellipse's shape: a portrait
  is round inside its ring. A picture the layout placed is written the
  size it placed it, less its padding, not the width left inside the
  containers round it, and a container's one layer set in from its
  content's top and bottom — a
  photo centred in a ring wider than it — keeps that much space above and
  below it; so do its paragraph layers written one under another — each
  starting at or below the one before, or held as a stack of lines — as one,
  from the top of the first and the foot of the last: a monogram's two
  initials centred in a ring. A row's cell left with nothing written in it, its
  content all drawn where the page draws it — a skill's meter beside its
  label — ends with a hairline paragraph, not a line of the document's font.
  An inline shape is written as a picture a quarter point wider than its box
  on either side, and its ink's overhang wider still, and Word sets a picture
  at its width whatever its run's spacing: the text before it gives back the
  room on the left and the text after it the room on the right, its letters set
  closer in whole tenths of a point, so the shape and what follows stand where
  the page puts them. A run too long for a tenth a letter gives back nothing.
  A row's last cell whose line ends in a shape reaching past the cell is
  widened by that much, as Word cuts a cell's content at its edge. What a table cell composes
  (`DocumentTableCell.node(...)`) has no place of its own in the layout:
  its drawing belongs to the table, and the table draws it — an icon, a
  tile, a disc under a number — where the page draws it, anchored in the
  paragraph whose text is nearest it, within reach: it has no node of its own for
  a block to hold (see "drawn as shapes" below). A layer stack of shapes that is all its cell holds — an icon alone in
  the first column of a band — is anchored in that cell instead: the cell's
  paragraph is held at the drawing's height and carries it, placed from its
  top and the cell's text column, which is taken to start where the drawing
  does, so it moves with its row wherever Word sets the rows above it. Its
  drawing is the table's drawings still waiting inside that cell, where the
  layout first placed it, when those are the stack's own shapes, each of its
  kind and size, and the only drawing the cell holds; a stack with a margin
  or padding is left to the page. Word repeats a repeated header row with
  the drawing anchored in it, so the header's copies on later pages are not
  drawn again. In a row of the flow, a layer stack or shape container that
  only draws — shapes, a drawn picture, a badge's initials — and is all its
  cell holds is anchored the same way, when it has no margins, stands on one
  page and paints nothing outside its box. Word and LibreOffice place it from
  the paragraph's top, the space above the paragraph's line included, so space
  added there once the drawing is placed — a lifted row's cell starting lower,
  or a cell's padding past the row's written above its paragraph — moves the
  drawing down with the line. Left where it was, Northline's step badges stood
  1.35pt above their row in both editors, and Editorial's goal ticks up to
  3.1pt. A drawing holding a line, a lone
  shape, a composed tile and a drawing sharing its table cell with another
  are not held in their cell so: what a node draws goes by the block holding it,
  a composed tile to the text nearest it within reach, as "drawn as shapes" says. A box framing text is left to the panel it is written as;
  the layout does not say which of a cell's boxes is which node, so in a cell
  such a box reaches into a box node is reported dropped, and in any other
  the table draws it and does not report it dropped.
  A filled or outlined rectangle or rounded rectangle holding text there
  is written as a panel is, a table of one cell in its fill and outline, its
  outline's width within the cell and a point for the editor's face, which its
  margin, round the outline, does not hold, named where it paints (`right end`), its row
  held at least its outline's height less the borders both editors draw
  outside it, with its layers inside,
  its corners squared and reported — a rota's shift chips keep their colour and their
  size. Its padding stands round the outline, as the page sets it, written as a margin
  is: the table's indent and the space above and below it. Word and LibreOffice set a
  cell's content at its middle or its foot without the space below a table that ends
  it: where the shape's table ends its cell, in a row held at the page's height, a
  centred cell's space above gives that up, and the shape stands where the page centres
  it; what it cannot give, and the space below in a cell set at its foot, is named on
  the shape. Its cell sets what it writes at the top, the middle or the
  foot, where the first written layer's alignment sets that layer. A paragraph whose own alignment does
  not lean the way its layer's does, or that an offset moves across, is held in to its
  box: the cell's room less the width its table laid its lines out at, set at the
  alignment's share and moved by its offset. What the cell cannot set where the page does
  is named (`layer offset`): a written layer after the first, which the cell writes under
  the layers before it; an offset down or up; a box set past the shape's right edge or
  left of it; and a layer set across by a box the layout does not give — not a paragraph,
  or one whose lines are not found. A one-line label the shape centres top to bottom, on
  a line taller than the outline leaves it, is written that much shorter, down to the
  room Word leaves the cell's content — the outline less the margins written
  and the borders, which Word keeps outside its content, as wide as it draws
  them — its text seated
  where the page sets it, from the shape's top where the line is taller than
  its outline, as the page starts it there and draws it past the outline
  below — where Word sets the line on the shape's middle, as it does where the
  line fits the height the shape's row holds or the cell round the shape gives
  back all Word grows it by, and from the middle elsewhere:
  both sides cut alike, as the cell centres the line, no closer to its
  letters where the page sets them than three quarters of a point, so an
  outlined chip is cut as far as its letters allow. Composed in a table cell, the
  shape's row is held and its label cut in whole twips rounded down: the row
  the cell is in holds the page's height, rounded once, and anything in it
  rounded up grows it. What the letters keep an outlined chip's label past
  its room comes out of the margins of the cell it is in, half above and half
  below, as far as they hold, where the chip is all that cell holds and the
  cell all its row holds — as a rota's shift chips are, one to a slot — so
  that row keeps the page's height too. Beside another cell it would not:
  both editors give every cell of a row the row's largest margins. A label
  the shape holds whole is written at the height that stands its text on the
  page's baseline: Word and LibreOffice stand an exact line's baseline four
  fifths of the way down it and the cell centres the line, and the page sets
  the text its face's descent above the foot of a line it centres there — a
  quarter of a point apart in Carlito, which a position, counted in half
  points, does not move. The line is written shorter, or taller for a face
  the page sets lower, no closer to its letters than three quarters of a
  point and no taller than the room; the shape and its row keep their
  height. Less than a tenth of a point is not moved, nor a label in a standard
  face the export does not embed, whose letters are read through a stand-in. A label
  set from the shape's top or bottom edge, or moved up or down, is written as
  it was. A badge's glyph — a smaller picture in a filled or outlined
  container that clips it to its outline (`CLIP_PATH`) and holds nothing
  else but drawing — is drawn as a floating picture over the
  badge, where the page draws it, rather than written as a line of its own
  above the text beside the badge. Inside a filled panel the badge and its
  glyph are drawn in front of the panel's shading, which both editors paint
  over what lies behind the text. One that carries an anchor and one cropped
  to cover its box stay in the flow. A container with written content in one layer
  only, laid beside drawing — a section title beside its badge or its icon
  — is written as a layer stack's band is: the title stands where the page
  places it, with the page's space above and below it inside the
  container. So is one whose picture stands beside a layer of text, clear
  of it across and at most twice its height, in a shape container neither
  painted, clipped to its outline nor transformed, or in a layer stack — an
  icon left of a label over a value: the picture is drawn where the page
  puts it, in front inside a painted panel, rather than written as a line
  above the text. Single lines of text a container written layer by layer
  lays over one another — a title set a pitch apart, tighter than its
  face's line — keep the page's pitch: Word draws an exact line's text on
  screen only inside the line, so each line laid over by the next across
  ends halfway between its letters and the next line's, read from the
  glyphs' outlines, and its text is seated in it by `w:position`. Where
  the last layer of a shape container on one page runs past the
  container's foot, it ends at the foot, or below its letters where they
  hang past it, the overhang taken from the gap below. Where the page
  sets two lines' letters into each other the edge still falls halfway,
  so the page does not move; a stack whose letters cannot be read, or
  that holds a picture, keeps its lines' own heights, and a line with
  space above or below it stays out of a stack. Any other last line
  running past a shape container's foot takes its overhang from the gap
  below. An outline no
  shape shows is reported as dropped.
- **`hangingIndent(true)` → the ordinary list form, in the page's column.** A
  list that opts into marker/content geometry exports as one that did not — the
  same Word list, the same levels, the same markers, the same items, text and
  nesting — but its top level's marker column is the page's, where the gap
  covers what Word may set the marker wider (see "What a list becomes"): its
  text and its wrapped lines stand where the layout puts them. A list that nests
  items, and a marker the gap does not clear, keep the stated columns.

  Word places content at absolute indents and has no way to be told "start the
  text one marker width plus a gap from here", so the distance beside a marker
  is the column less the marker's width as Word sets it. Without the layout's
  measure that was a number only Word knew, and the approximations built and
  rendered through Word were rejected — a reserved column renders a gap that is
  not the one configured, and a marker wider than the column misaligns outright.
  The layout's column, the page's face (embedded, or a standard one set in the
  same widths), and the gap kept clear of the marker's half-point growth are
  what make it the page's distance.

## What is skipped

A horizontal rule is not skipped. A horizontal line stroked no thicker than 12pt,
Word's thickest border, or a divider no taller than that — what `addDivider`
draws, and the `Divider` widget of the templates module — is Word's own rule: an empty paragraph
whose bottom border is the stroke, in its colour and thickness, from where the
line starts to where it ends, with the space above and below the stroke kept.
A rule the layout moves to a new page in the flow keeps the space the layout leaves above it
there — its margin, the edges of the containers opening with it and the gap before it where the
gap did not fit at the foot of the page above — as an empty line that tall before it, kept with
it, as a body paragraph does: Word and LibreOffice drop a paragraph's space above at the top of
a page they break themselves (measured: `ObsidianInvoice`'s footer divider, moved under its info
cards to a new page with its 13pt margin, stood 13pt high in both, with everything under it;
held, it stands where the page sets it).
Word draws a paragraph's border past both its indents, and LibreOffice between
them, so each indent is taken in by Word's reach: 1.42pt at the left and 1.51pt at
the right (measured on nine rules in the body, half a point to 4pt thick: 1.36 to
1.49pt past the left, 1.44 to 1.59pt past the right, whatever the paragraph's mark or a
side border written as none; rules of 1 and 3pt in a row's column and in a table cell
fell in the same range, and a dashed and a dotted one reached as far as a solid one).
Word sets the rule where the page ends it; LibreOffice sets each end that much further
in. A rule
running past the width it is written in is held at that width's edge, and only what
Word draws further than the page ends it is taken in. A rule whose column the export
starts right of the page's — the weight column after a row's auto column given an
editor's point — starts that much right in Word too, where Word's reach used to cover
part of it (measured on the corpus: in Word 280 strokes nearer the page's and 13
further, `ReceiptModern`'s leaders and `VioletGrid`'s separators starting 1pt right
instead of 0.45pt left; in LibreOffice 281 rules moved in, 249 by 1.4pt at the left and
1.5pt at the right; no word moved in either). A row's auto column takes its point from the
gap after it where it can, and `ReceiptModern`'s leaders start within 0.06pt of the page's
in Word, `EditorialProposal`'s signature lines within 0.18pt; `VioletGrid`'s section heading
rules, against their words with no gap between, still start a point right, and the row's
report names it (`right end`). In a row's column a rule's left margin is counted once, the
column starting past it: counted again, `CharcoalGold`'s heading rules started 9.25pt right
of the page's in Word, their 9pt margin again, and `VioletGrid`'s credential rules 12.3pt,
their 11.3pt margin again and the point. A rule shorter than both keeps a tenth of
a point of its paragraph, which Word still draws its reach past (measured: rules of 1, 2
and 3pt stood 3.0, 2.88 and 3.12pt long in Word, each centred where the page centres
it). A header's or footer's separator is its text's own paragraph
border, so its indents stay its text's, and Word draws it that much past the
margins.
Word makes the paragraph a tenth of a point of line where the stroke has no room
above it, and the border as wide as it draws it, in eighths of a point: what that
stands past the stroke's box comes off the space owed below the rule first, and the
rest hangs below it, as a line hanging below a block does, for the space above what
follows to take; what that space cannot take is named (`space above`), but where the
hang is let go, below a table's composed cell, or a row's cell or a layer stack's
column whose room the layout does not report, it is let go unnamed
(measured: under `MeteredInvoice`'s title rule, a tenth past its box, the row below
stood 0.13pt low in Word and 0.11pt in LibreOffice, and 0.01pt once that was taken).
It flows with the text, and a reader moves or deletes it as a line of the
document. A dashed line keeps a dash, in Word's own lengths; a translucent one is
flattened against the colour the page paints under it, since a border is opaque, and the
report names it (see "Translucent colours"). A thicker line is drawn as a shape at
its thickness, as a vertical one is, and holds its room where a rule would — in the
flow, and among the text of a stack of one layer; composed in a table's cell it holds
none, and the report says so. A rule composed in a table's cell
(`DocumentTableCell.node(...)`) is written once, as its border, where the page draws
it — centred where an `addAligned(...)` centres it in its cell — and its table, which
draws what its composed cells paint as shapes, does not draw it again; where it is
written in a panel or a row inside the cell, or another drawing of its kind and size
there keeps the two from being told apart, both stay, and the report says it stands
twice. Three limits:

- A line laid over something else — a layer in a layer stack of two or more layers
  or a canvas, such as a skill meter's track and the fill over it — is not a rule in
  the flow, and is drawn as a shape like other drawing. A layer stack of one layer lays
  nothing over anything, and a line among the text in it is a rule; its other shapes, and
  a line in a stack that holds nothing but drawing, stay drawing.
- Of filled boxes, only a divider is written as a rule (a horizontal line is one too, above).
  `addDivider` builds a `ShapeNode` whose `thickness`
  is its height, carrying a fill and no stroke, and a colour swatch or a brand strip's
  segment of the same height is that same node: no geometry of the box tells the two apart,
  so the node carries the divider signal itself (`ShapeNode.divider()`, which the DSL's divider
  builder sets — `addDivider`, `ModuleBuilder.divider`, `DocumentDsl.divider` — as does the
  templates module's `Divider` widget, nothing else in the library does, and the
  canonical constructor states for a node you build yourself). A box of a colour
  that did not ask to be a divider goes to the drawing path however thin it is — drawn where
  the page puts it, or dropped with a note where the export cannot draw it — so a
  plate, a swatch and a brand strip's segment keep their own place on the page instead of
  becoming a paragraph a reader moves or deletes as a line of text. Measured on a page holding a
  10×10pt plate, a 6pt progress bar — its track and its fill laid over each other in a layer
  stack — and a 1pt divider across the column, converted by Word 16.0.20527 and LibreOffice 24.2
  against the engine's own PDF: the plate and both layers of the bar stood at the page's place
  and size to within 0.01pt in both editors, each in its own colour and the fill over the track,
  and Word drew the divider as its rule within 0.17pt of the page's line (LibreOffice draws it
  between its indents, as above). `DocxPlateBarAndDividerTest` holds the record the editors
  draw that from. A divider inside a layer stack —
  one of a single layer too, which lets only a line through —, a canvas or a shape container
  is drawn too, as any other drawing there is, and one that paints nothing — no fill and no
  stroke — or only a gradient is dropped. A divider written as a
  rule is named in the report, at its own path, since a box in the tree is a line in the
  file; a `LineNode` written as a rule is not named for its form.
- A rule in a page zone is not written, as a zone takes paragraphs, fields, spacers
  and pictures.
- Word draws one border for consecutive paragraphs whose borders and indents are
  the same, whatever the space between them, so two identical rules with no other
  paragraph between them show as one.

The placement was measured in LibreOffice; Word has not been measured yet.

Vertical and slanted lines, ellipses, rectangles and rounded bars — standalone, in a
layer stack, as a shape container's outline, or drawn by the layout itself, such as a
timeline's rail — are **drawn as shapes**: each is a floating DrawingML shape, behind
the text, at the place, size, fill and outline the layout gives it, and the report lists
it as approximated. A shape belongs to the node that draws it and to the blocks holding that
node — an icon laid over a card's corner to the card's stack, a skill's bar to its row, a
portrait to its sidebar — and is anchored in a paragraph the nearest of them writes on its
page, placed down from that paragraph's top, so it moves with that block when a reader
edits the text above it. Which of that block's paragraphs is the one whose line the shape
stands level with or below that places it at the smallest offset — usually the last of them,
and where the block writes two columns it may be one of the other column's, which places the
shape out of that column; both editors draw it where they drew it before, and over the fidelity
corpus that is what carries a shape to the text it stands beside. A block writing a list writes
its heading first, and anchoring every shape there put the whole list's height into the offsets
of its last bars; the first paragraph is still the one a shape laid over the block's top stands
below, so an icon on a card's corner stays on it when an edit inside the card moves the text
under it. However far from the paragraph's text it stands, where it stands
gives only its offset: measured in Word 16.0.20527 and LibreOffice 24.2, a shape anchored in a
table cell's paragraph stands where both say when it rises above its row or its table, hangs
below them, stands out of its cell, is taller than its row, or sits in a row of an exact height
or in a nested table, in front of the text or behind it — from 155pt above its paragraph to
620pt below across the fidelity corpus; neither editor clips it or moves a line for it, and both move it with the row when the text above is edited. The page's flow,
which holds every block on its pages, is not such a block. In a table cell, the cell of the
paragraph's row that holds the shape across takes it, from its text column: the paragraph's
own cell, or the shape's own of its row from that cell's first paragraph — a timeline's dot in
a column of its own beside its entry's text. Both editors start each cell's first paragraph at
the row's top where the cells set their content from the top, and give every cell of a row the
row's largest top margin, so that cell's first paragraph starts where the text's does; one with
a border above it is not used. A cell that holds the shape across in no other way keeps it in
the paragraph, placed out of its column — unless the shape holds text, a text box or a badge's
letters: LibreOffice 26.8 pulled a text box placed 120pt left of its column back to the column's
start, where Word and LibreOffice 24.2 draw it where it is placed, so such a shape goes on to a
paragraph that holds it across, or to the page. A cell that sets its content from the middle or the
bottom, or sits in one, carries none: LibreOffice 24.2 sets the text of a cell carrying a
drawing from the cell's top, whatever the cell says — 16pt high in a cell set to the middle,
32pt in one set to the bottom, its row three lines tall — so the shape goes to that block's
next paragraph able to place it, or else to the next block up that writes one. A line not set from the cell's left and a repeated
header row carry none either. A shape no node draws — a timeline's rail — belongs on each page
to the timeline entry it starts in there, or to that entry's marker where it starts in it, and
is anchored in that block's paragraphs as a shape is in its blocks', not in a heading above the
timeline that stands nearer its top. A shape none of whose blocks writes such a paragraph on its page — a badge beside a
table holding its stack's text — is anchored in the paragraph nearest it on its page that can
place it, however far off.
A shape the export can place from no paragraph at all stays placed from the page: it keeps its
place on the sheet while the text it belongs to is edited away from under it, and the note naming
how it is anchored says that this may be where it ends up.
The paragraph's top is where Word places from: the space written above its first line
included, and the line where Word stands it — an exact line's baseline four fifths of the way
down it, raised by the run's position — measured in Word 16.0.20430 and LibreOffice to a tenth
of a point; a paragraph with a border above its line, contextual spacing or space reckoned in
lines carries none. Three writers of text offer their paragraphs, and the first
paragraph of each piece of text that holds text takes the place: a paragraph node's own
paragraph, in a column's cell too; each item of a list, so that a card whose only text is a
list's items carries the drawings laid over it, and a shape standing beside the third item takes
that item; and the one line the parts of a band share — a title at the left, its dates at the
right — offered as the part that starts the line, since every part is written in that one
paragraph. That line's text starts where the line's own indent puts it, at that part's inked
start rather than at the edge of the box it is laid out in, which is as wide as the band where
the part is set in it by its alignment: a shape anchored in a cell is placed from the cell's text column, and the
column is read from the place's left edge less the indent written on the paragraph, so the two
must be the one edge — stated as the box, the column comes out the band's width to the left and
the cell carries the shape from there. How far the line reaches across is the whole line's, to the
end of the box the last part is laid out in, so that a shape beside the dates at its right end,
or in a gap between two of its texts, stands beside the line and not beside some other paragraph.
A line the layout starts left of its cell's text column offers no place — a band pulled out by a
margin below zero, into the cell's padding or past it: Word draws no text past a cell's left edge,
so the indent written for such a line is held at nought and its text does not start where the
layout puts it, and the shapes beside it keep to the text nearest them.
An item offers its place only where the export matched the layout's items to the list's one by
one, which its line gap and its own seating need as well: a list with an item split across a
page is laid out as more pieces of text than it has items, and none of its items offers a place.
A table's own cell text offers none yet either: a table's cells state no width of their own,
their table's grid holding it, and a shape anchored in a cell is placed from the cell's text
column, which cannot be read without that width; a text cell is also set to the middle by
default, and such a cell carries no drawing (above). So a shape whose block's text is written
only as a table's cells goes to the paragraph nearest it.

What a table's composed cell draws has no node of its own: a composed cell's content is laid out
under its table, and its drawings stand among the table's own fragments. The cell whose box the
layout placed such a drawing in stands for the block holding it, found by geometry, and the
drawing is anchored in the paragraph of that cell able to carry it which places it nearest,
ordered as a block's paragraphs are above, and placed from that cell's text column and the
paragraph's top, by the rules above; the paragraph is found by the cell that holds it rather than
by a path, since the layout names a node standing in two cells once. A cell
set to the middle or the bottom takes one only where the page fills its box — where what the
layout placed in it reaches within a stroke's width of the room its margins leave, above and
below, so that an editor setting the cell's content from its top has nothing to move — and the
cell carrying the drawing must then either be set from its top or, where it stands inside the cell
the page fills, hold nothing an editor would set lower
(measured in Word 16.0.20527 and LibreOffice 24.2: a cell set to the middle with room to centre in
had its own text set 4pt and 23.75pt higher when it carried a drawing, and the text of the cell
holding its table 43.7pt higher in LibreOffice, while a cell the page fills moved no line in
either editor, and nor did one holding no text whatever room it was left; the page must fill the
cell either way, because a cell with room to centre in centres the drawing along with the
paragraph carrying it, and where the drawing stands then no longer tells where that paragraph
starts). What a cell between the composed cell and the drawing's own leaves its content the layout
does not say, so a drawing in a row nested inside a cell set to the middle keeps the nearest-text
rule below. So does one in a cell composed of a node that stands in more than one place: such a node
is laid out once, so the lines of the paragraphs written for it in the second cell are the first
cell's. So does one in a repeated header row, which Word repeats on every page the table reaches
with what is anchored in it, beside the copy the layout placed there. The cell that does carry a
drawing is written to be read from its top, which it holds no text to be read any other way by:
Word centres a cell set to the middle along with the drawing its paragraph carries, which stood a
tile 7.10pt below where the page puts it in a row four lines tall, and 0.30pt from it once the
cell was read from its top (in a row the cell's own content fills, the two are the same place).
A drawing no cell's box holds — one the table paints across its cells — and one whose cell writes
no paragraph that can carry it keep that same rule: all of them are anchored in the paragraph whose
text is nearest, within 48pt across and down together, when they rise above that paragraph's top by their
own height at most, 24pt at most, as a dot centred on a first line does — in a table cell no
further above it than they are then placed at that top, since a rule a stroke's width above its
paragraph in a cell moved that row's text 1.8pt up in the Linux LibreOffice the build checks with
— or else stay where the page puts them. A neighbouring cell takes such a drawing only where it,
and each cell holding its table, sets its content from its top, as a block's does.

A shape is placed from its paragraph's top only as far above it as Word reads back: measured in
Word 16.0.20527, an offset of 0.05, 0.13, 0.21, 0.25 or 0.29pt above a paragraph is drawn where
it says but reported to a reader as one of Word's position keywords (−999999, −999997, −999994,
−999993), while 0.30pt and every larger offset — 0.40, 0.50, 0.60, 0.75, 0.97 — is reported as
itself. A shape standing less than 0.30pt above its paragraph is placed at its top, where it
practically stands; one standing further keeps its own offset.

A shape no paragraph on its page can carry stays where the page puts it whatever the text does. It is
anchored at the start of the first body paragraph written on its page,
whether that was written before the shape or after — not in a table cell's, which Word
measures it from. A page with no body paragraph — one laid out entirely in a
table, as a two-column CV is — gets one: on the section's first page a paragraph a
hairline tall opens before the table; on its last, the paragraph closing the section
carries it; on any other page, the first paragraph of a cell on it does, where Word may
print it clipped and the report says so, or, with none, the paragraph of a page break
ending the page, which stands on it; and a page with no paragraph at all — a shape
filling a page the next block leaves for the one after — drops it, the note on the shape
saying it is not in the document. A shape inside a filled panel is drawn in front of the text rather than
behind it, since a panel is a table cell and both editors paint a cell's shading over what
lies behind the text — unless it frames a line of text or a picture on the page, as a ring
round a photo does, which stays behind what it frames and hidden; a filled table cell counts
as a panel here. A progress track with its label laid over it in a painted panel is that
case: in front, the track would cover the label, so it stays behind, and neither editor
shows it — measured at 300 dpi, a 200pt track and its fill draw none of their pixels in
Word 16.0.20527 or LibreOffice 24.2. The report names it, `APPROXIMATED`, as behind the
text it frames where the panel's shading hides it. A track whose container holds only its
label, with no fill shape inside, is the single shape holding its text described next, and
both are seen. A filled or outlined rectangle, rounded rectangle or ellipse whose one
layer, centred, is a line of at most four characters in one style — initials, a monogram, a
step number — is one shape holding that text centred in it, drawn in front. Four characters is
a policy, not a measure: a label that short is a mark, while a fifth character makes it a word in
a pill — content, which stays a paragraph of the flow you edit as any other, written as the
container's layers or as its panel, however much room the shape leaves it. The shape wraps
its text in its own box, reaching out to its edges past the preset's inner text rectangle:
Word shrinks a text box that does not wrap to the width of its letters, and wraps an
ellipse's text in the square inscribed in it. Text seated by its cap band (`verticalAlign`)
stands off the shape's middle by as much as the page seats it, its insets set apart by twice
that: centred, Northline's monogram stood 0.9pt low and its step numbers 0.3pt high in their
badges. Where the line and twice the seat fit the preset's text rectangle, the seat is one
inset, at the bottom to raise the text or at the top to lower it, and Word and LibreOffice
both set it so. Where they do not, Word set the text low by half the excess, so the insets
reach out at both sides instead: Word sets it where the page does, and LibreOffice, which
takes an inset below zero for none, moves it only by half the inset it reads, short of the
seat. Initials in a corner,
in two styles, right to left or linked are written in the flow as before. A shape beside text
in a panel is anchored in
that text's paragraph in the cell and laid out in the cell, placed from the cell's text
column and the paragraph's top, which Word and LibreOffice both measure from the paragraph,
nested or not; placed from the page's edges instead, Word measured a nested cell's shape from
the outer cell's top. Word sets a panel's content below its whole top border and ends its row past
its whole bottom border, where the page strokes both on the panel's edge; what
of them reaches past the panel's box is taken, or named, as "What a panel
keeps and loses" says. The body's
shapes stand above the page backgrounds, which LibreOffice stacks together with them. An
outline ends and turns its corners as the page strokes it — a butt, round or square cap; a
mitred, round or bevelled join, mitred up to ten times the stroke's width as the page mitres.
Written with neither, Word and LibreOffice end an outline flat and round its corners: a
rectangle's 10pt frame came out with rounded corners, and a star's points 4pt short. Neither
editor reads the miter limit: Word's own is the page's, so it mitres and bevels where the page
does, and LibreOffice bevels a corner sharper than 30 degrees. A drawn line or path is dashed
as the page dashes it (`a:custDash`), from the end the page starts it at: a line built with
`vertical(h)` starts at its foot, so its preset is flipped to run up from there, and each part
of a path starts its dashes again at its first point, as the page does (measured with a path of
two parts: Word and LibreOffice both start the second part with a whole dash). A pattern of odd length is written twice, as the page repeats
it. The page's dash is the stroke's length before its caps, Word's the length it shows: a round
or square dash is written an outline's width longer, and its gap as much shorter, and a gap the
caps close as none, which moves the dashes after it in a pattern whose other gaps stay open
(measured, a 6pt dash and 6pt gap with round caps on a 3pt line, written as 6 and 6, came out 6
and 6 where the page shows 9 and 3). LibreOffice 24.2 reads a round dash as Word does, and a
square one as the stroke's length before its caps, so there a square dash stands an outline's
width longer and its gap as much shorter; and it keeps at most two dash lengths and one gap
length of a pattern (written as 8, 4, 2, 6 it drew 8, 4, 2, 4). No template has a square dash
or a pattern of more than one dash and gap. What a drawing does not carry is named in the
report:

- A transform is not carried: a rotated or scaled shape is drawn upright at its size, and so
  is what a turned shape container holds — named with its outline, or on its own where the
  outline draws nothing.
- A drawing carries no link, no outline entry and no bookmark: a link to a drawn shape's
  anchor points at none, and a page reference to it is a fixed number. A section, a container
  or a layer stack's column of drawings alone is bookmarked all the same, at the start of the
  paragraph its first drawing is anchored in, where one carries it (see the links and anchors
  row). A gradient fill and
  unequal corners (drawn at the largest radius; corners whose radii differ only past half the
  box's shorter side, where the page holds them, are drawn alike and not named — a shape
  composed in a table cell is held to half its own shorter side, so one in a cell narrower than
  it can still be named) are not carried either. A drawn line's or path's dash pattern is
  carried (above).
  A rule — a line or a thin bar written as a paragraph border — keeps its anchor; its note
  names a lost outline entry, caps (a border ends flat) or a bar's link, a line's link being
  reported as `rule link`.
  A picture, a table, a section or a container names a link or an outline entry it loses the
  same way.
- A timeline's rail stands under every other shape on its page, where the page puts it
  under the markers only; a filled card drawn under a timeline covers it.
- A timeline's rail, like every side of a box the page strokes on its own, is a filled bar the
  stroke's width, centred on that side, not a line: LibreOffice 24.2 drew three of the ten rails
  of the fidelity corpus as a line turned a quarter round its middle, a horizontal stroke, and
  draws all ten bars where the page does. In the corpus only a timeline's rail is drawn as such a
  side; the other sides were not measured. A drawn rail keeps the length the layout gives it on each page:
  an entry that grows in Word or LibreOffice pushes the entries after it past the rail's end, and
  an entry moved onto another page stands off the rail there. The report names it.
- A timeline whose entries are each a row alone — every timeline the templates write — has its rail
  written instead as the border of the cells it runs along, and the drawn rail removed, so the rail
  stretches with the entries when one is edited. Its entries are one table, an entry a row, each gap
  between two entries a row of the gap's exact height. The column the rail runs down is cut where the
  rail stands, read off where the drawn rail was placed in its cell, and the cell right of the cut
  carries the rail as its left border; a rail beside the markers gets a column of its own in the
  gutter, the table moved left by it. Where the rail starts or ends at a marker, that entry's row is
  cut at the marker's centre into a row of that exact height and the rest — the other cells merged
  down both, a height the row was held to shared between them, the upper row kept with the lower
  one — and only the part along the rail is bordered. Every entry's row is one the page never breaks
  inside, as the layout keeps it, but for a timeline of one entry left whole, which stays a table of
  one row, let break as any such table is.
  Measured on the ten rails of the fidelity corpus, in Word 16 and LibreOffice 24.2: one unbroken
  line, within 0.35pt of the page at both ends in Word and where LibreOffice sets the text there; after
  an entry's text grows, its foot at the last entry's marker within 0.12pt, where the drawn rail ended
  10 to 38pt short; no line of text moved more than 0.05pt. A gap is a row and not a margin of the row above: of two
  cells merged down two rows, Word reads a cell's bottom margin off the lower one and LibreOffice off
  the upper one. Unkept, a page breaking between the two rows of a cut entry left its marker and text
  at the foot of one page in Word, the rail starting above nothing on the next, and in LibreOffice
  started the rail above the marker (measured, a timeline pushed down past the foot of its page 3pt at
  a time). A timeline keeps its drawn rail, and its note, where:
  - any entry has a body laid out below its row;
  - its rail stands beside the markers of a timeline set in a cell (a table there stays in its cell
    whatever its indent, so the gutter column would push the entries right);
  - its rail is see-through (a border has no translucency);
  - the column the rail cuts holds text in any entry — a numbered marker's figure, a symbol, a tab,
    a field, a link, a content control, an embedded object, a table — which would no longer stand
    where the page sets it, or, where the
    rail stands on a cell's left edge, that cell holds anything at all (a marker drawn in its line
    is kept in a cut cell: `SlateOrange`'s stood where it did in both editors);
  - the drawn rail was not written or has no fill, or was not placed from a cell of its first entry
    — measured across that cell's row and any table it stands in, which takes every cell before it
    to have a width in twips and no span, and every cell holding such a table no left margin;
  - the rail starts or ends on another page than its first or last entry, starts above the first
    entry's top or ends below the last entry's foot, stands right of the entries' last column, or
    starts and ends inside one entry;
  - its entries' tables are not each one row of plain cells of widths in twips, with the same grid
    (every column wider than nothing) and properties and only empty paragraphs of an exact height
    between them, or a later pass removed or moved them.
  The report then names it as before. Entries kept with what follows keep every row they become with
  the next, and a gap row keeps with the entry after it as the gap paragraph did: measured with a
  timeline pushed down past the foot of its page 3pt at a time, kept together or not, each entry
  stood on the page it stands on in the drawn rail's export, in both editors.

Polygons and paths — a star, a chevron, an SVG icon's layers, a portrait drawn as paths —
are drawn the same way, as custom geometry through the same points and curves, their fill
and stroke colours carried, and the outline's caps, joins and dashes as above; the clip round
an SVG icon is not. A path's note names a gradient it loses, and a clip that cuts the icon's
art, parked outside its box, is named in the report. A shape filled only with a gradient paint shows nothing the export
carries and is **skipped**, and the report names each one. In the flow a drawn or skipped
shape still takes its room:
its placed height and margins are owed as space above what follows, and so are
those of a layer stack or shape container holding only drawing, counted once
however deeply it is nested. A cell holding nothing else keeps that space on a
paragraph a tenth of a point tall. In a row nested through a layer stack of one
layer — the way a template puts a row in a row cell — a drawing with a block after
it in its section takes its room too; one alone in its section, an icon beside a
heading, is left to the row it sits in, which is held as tall as the page makes it.

A barcode in the body is not skipped: it exports as a picture of the symbol at
its size, the same matrix the PDF draws, so it scans, with its data as the
picture's description. Its data is part of the picture — changing it means
exporting again — and the report says so, and names a link, a transform or an
outline entry on it as not carried. In a page zone a barcode is still skipped.
A watermark, a protection and viewer preferences are not written; the export report names
each one the document sets (`watermark`, `protection`, `viewer preferences`), so a file
asked to be protected is not handed back open in silence.

A text header or footer (`session.header(...)` / `session.footer(...)`, a
`DocumentHeaderFooter`) is not: it exports as a line of a real Word header
or footer. Its left slot starts the line, its centre slot stands at a centre
tab in the middle of the margins and its right slot at a right tab against
the right margin, as the page sets them; `{page}` and `{pages}` are live
fields, and `{date}` is the date of the export, as the page prints the date
it was rendered. Its separator is the paragraph's border, and the line
stands as far from the page edge as the page sets the text — its baseline
within 0.1pt, its separator within 0.6pt (measured in LibreOffice at 7, 9
and 12pt). The separator's width is held to Word's range, as a panel's border
is, and named where it falls outside it (`border width`); one
of no width, which the page strokes as the thinnest
line a screen or a printer shows, is drawn at Word's thinnest, a quarter of
a point, and named, and one set below zero is named and not written. A band that shares its kind with another band or a page zone — an
invoice's legal lines and its page number — stands in a frame at its own
height on the page, since one after another in the footer they would keep
the order they were added in rather than the page's order by height. A
band kept off the first page (`showOnFirstPage(false)`, or counted from page
2) leaves the first page's header or footer empty. Two numbering settings
are not carried and are reported: a band that starts after the second page,
which has no Word part to hold it off, is written on every page but the first,
and page numbers that do not count from 1 on the first page are written
without their offset, so Word numbers the pages from 1 — a section's
`w:pgNumType` could start them elsewhere. A band alone of
its kind that reaches past the page margin, by more than a twentieth of a point, writes that
margin negative: the page lets the
band overlap the body, and Word holds the body at a negative margin whatever the band
reaches, where it moves the body clear of a band past a positive one. LibreOffice reads the
margin as positive and still moves the body clear, which is reported. A band and a page zone of the same
kind share Word's one header or footer. A `{date}` token keeps a
deterministic export byte-identical only within one day unless
`-Dgraphcompose.renderDate` pins it, as for the PDF.

The report names four things a band shows otherwise in Word, each measured in Word and
LibreOffice on Windows:

- **A band too shallow for its line.** Its line is written from the page's edge, the top for a
  header and the foot for a footer. So in a band shallower than its line needs — a header under
  about one and a half times its type size, a footer under about one and a quarter — the text
  stands further in. With 9pt text in a header 11pt tall, it stood 2.14pt lower in Word than on
  the page, 2.10pt in LibreOffice. A separator ruled past a line taller than its band moves too:
  in a footer 10pt tall it stood 0.92pt higher in Word, 1.06pt in LibreOffice. The report names
  the band with about how far each moves.
- **Page numbers in letters past 26.** Word letters them by repeating one letter: page 28 reads
  `bb`, where the page and LibreOffice read `ab`. The report names such a band where the layout
  runs to 28 pages or more, and with no layout behind the export, says where it would.
- **Slots that overlap where the page sets them.** A left slot that reaches past where the
  centre one starts is one example. The page draws such slots over one another. Both editors set
  a slot that would overlap the text before it after that text instead: Word on the same line, as
  far as past the right margin, LibreOffice on it or on a line below. The report names the band
  with on how many of its pages.
- **A slot wider than the line.** The page runs it past the margins, and both editors wrap it
  onto a line below. The report names the band.

A page zone (`session.chrome().zone(...)`) exports as a real
Word header or footer part, with the page number as a live field, and its text stands on the
baseline the page sets it on. The zone's line is an exact line as tall as its tallest part's
line on the page, and it stands as far from its page edge — `w:pgMar/@w:header` or `@w:footer`,
rather than Word's 36pt — as puts that part's baseline where the page has it, both editors
standing an exact line's baseline four fifths of the way down it. So what a lone part's padding
and margin hold above and below its text is in that distance. The line is taller where a
picture in it needs the room above the baseline, as Word stands a zone's picture on it, and
where a part is written at its style's size because its lines do not tell the size the page
fits it to. A tallest part the page sets
in more lines than one is as many exact lines; Word grows a footer up from its distance, so a
footer of two lines stands a line further from the edge, its first line on the page's first
baseline. Measured in Word 16.0.20430 and LibreOffice 26.8 on 8pt and 18pt Lato headers and 8pt
Lato footers, a lone part's text, and a line's tallest part's, stood within 0.1pt of the page's
baseline; a smaller part beside it is raised to its own (see below). Where the page sets text
right against the edge, the line stops at the edge, its baseline lower in a header by what the
text's ascent falls short of four fifths of its line, and higher in a footer by what its descent
falls short of a fifth — about 0.4pt at 18pt in the default face, 1.8pt at 80pt — and the text is
raised or lowered back onto the page's baseline, as a part on a baseline of its own is. Only text
the page sets past the edge itself stands off its baseline, and the report names it. Lines reaching past the page margin, into the
body, by more than half a point are held there as a text band is: the margin is written
negative, and the report names it. Within half a point, as text under about 22pt set against the
margin reaches in the default face, Word moves the body down by as much, unnamed; a framed zone
moves nothing.

A zone the layout measures that shares its kind with another page zone — a cover's header on
the first page, the running header on the rest — stands in a frame (`w:framePr`) at its own
height, at least its lines tall, since Word holds one distance from the edge for a kind; written
in the flow, the cover's header stood 16pt high. Beside a text band of its kind, the band is
framed. Where the layout shows none of the zone's text or pictures, or the page draws the zone
otherwise on the first page it is measured on than it is written — other text, another face
or size, another picture or picture box: content that asks `isPaginated()`, say — the line is
Word's, the distance is read from where its
content landed, and the report says where its text or picture stands is not measured. Such a zone is not framed: two of one kind
share Word's one distance, the last one's, and stand one under the other. A zone whose content
is none for every page Word writes it on is not written, and the report names it; so is one
that builds none for the first page, or for the pages between it and the last, where the page
draws it there. A zone is written
from its paragraphs, page fields, spacers and pictures. A picture — a logo — is an inline
picture in the line, at the size the page draws it: fitted inside its box where it is
contained, the box's size and cropped where it covers it, its link its run's. Word stands it on
the line's baseline, so where it is the line's tallest part the line is placed by its foot,
which then stands where the page draws it. Anything else in a zone — a shape, a panel, a table
— is not written, and the export report names it once (`page zone content`).

A row the page sets on one line keeps its columns: each part stands at a tab stop where the page
sets it (`w:tabs`), one tab before each part that does not start where the part before it ends,
so a label and the page number beside it no longer read as one word ("Kept blocks1",
"Page1of4"). A part is held by its own alignment in its column — a left stop at its start, a
centre stop at its middle, a right stop at its end. A picture and a page field are held by their
start: the page sets a field in a box as wide as its number and a point, and grows the box to the
right on a page where the number is wider. After a grow spacer a part is held by its end, a right stop.
Measured in Word 16.0.20527, LibreOffice 24.2 and LibreOffice 26.8 on the four documents of the
fidelity corpus that set a row in a zone — two of a label beside a page number, "Page 1 of 4" in
four columns, a logo beside a line of text — every part of the line stood within 0.1pt across of
where the page sets it, where before most ran together and the text after the logo stood 8pt
left, its gap lost; on rows over twelve pages, where the number reaches two digits, Word and
LibreOffice 26.8 set every part within 0.2pt on every page. A row is not held at stops where a
part of it takes more lines than one or the layout does not show one; nor where a part starts
right where one held at a right or centre stop ends, since Word aligns all the text after such a
tab, up to the next one, at its stop; nor where the row is sized to its content — a grow
spacer, an arrangement other than `START`, or a page field in an `auto()` column — and a page
field in it would move another part on a page where the number is wider: a field anywhere but
last before the row's one grow spacer or first after it. Then, as any other zone's
line, Word sets the parts one after another from the page's left margin, and those after the
first spacer against its right margin, at the right tab the line holds. The line has one
baseline, its tallest part's. In a zone of one line, a one-line part the page sets on a
baseline of its own — the text beside a logo, set from the logo's top, or a smaller text beside
a larger one — is raised or lowered to it (`w:position`), and the exact line grows to hold what
is raised; it is lowered only as far as the line holds below Word's baseline, a fifth of it or
as far as its tallest part reaches. A run is raised by whole half points, to the next one
towards the line's baseline where the nearest would pass the line's edge. Measured on a 48 by
24pt logo beside 8pt text and beside a page number, each text's baseline stood within half a
point of the page's in Word. LibreOffice raises a run about a seventh further than
`w:position` says, does not raise a page field, which stands on Word's baseline there, and
stands every picture on the line's baseline, a raised one included. Where the page sets a part
elsewhere than Word — in a line not held at stops, by the zone's padding, a row's columns and
gap, a paragraph's alignment or a part's own sides; in a row held at stops, where Word cannot
set it at its stop, the parts before it reaching it — or sets it lower than the line holds,
past the page's edge, over more than one line or after a prefix, the export report counts it
(`page zone`): "1 of its 3 parts stands off where the page sets them". In a row held at stops,
where the parts after one Word cannot set at its stop stand is not measured. A page field's alignment
moves its number up to a point: the page sets it in a box a point wider than it. Past a part Word sets
at another width — after a prefix, auto-sized to a size its lines do not tell, over more
lines than one — or in a zone whose nodes the page names or nests otherwise than the file, it
says where a part stands is not measured. It names what a paragraph in the zone loses of its
own too: its right-to-left direction, a prefix's letters, the size an auto-sized one is fitted
to where its lines do not tell it, the markdown marks the page reads where they are written as letters, a markdown heading Word cuts on screen, its outline entry, its anchor, which has no bookmark — a zone is written into a part each
kind of page repeats, no one place a bookmark could mark, and a link to it points at none — and
a picture the page sets anywhere but on the baseline, where Word stands it. Of a picture part
it names its transform, which an inline picture does not carry, its outline entry and its
anchor.

A zone drawn on some pages only (`appliesTo(...)`) lands on the same pages when Word can
say so. Word has a header and footer for the first page, for even pages and for the rest,
so the predicate is asked over sample pages and sorted into those kinds:

| Predicate | In Word |
|---|---|
| `PageContext::isFirst` | the section's first-page header, with a title page stated |
| `page -> !page.isFirst()` | the ordinary header, and an empty one on the first page |
| even or odd page numbers | the even-page header or the ordinary one, with different even and odd pages stated for the whole document |

A predicate that picks pages within a kind — the last page, the third — has no Word part.
Such a zone is written on every page and the export report says so.

The sample is a document of six pages, or of as many as the layout ran to where that is more.
A shorter layout is asked as well, each of its pages as the page asks it: one page of as many
as the layout ran to. Those answers decide the kinds of page the layout has, and the sample's
the rest; a predicate that answers otherwise for two pages of a kind in either has no Word part.
So a predicate that reads the total is answered for the layout's pages as the page answers it.
A footer on one-page documents only, `page -> page.total() == 1`, is the title page's footer of
a one-page document. One on documents of more than two pages, `page.total() > 2`, is on neither
page of a two-page document: it is the footer of the odd pages after the first, which that
document has none of, and the document states different even and odd pages for it.

The same kinds hold for what a zone builds. Its content is built for the first page and for
the pages after it — and for the last, to name what it builds otherwise there — in a context
that still refuses the numbers (`PageContext.unpaginated(first, last)`), so content built
otherwise for the first page —
`page.isFirst() ? "Original keep" : "Continuation sheet"` — becomes the title page's footer
and the ordinary one, each measured on a page the layout draws it on, where there is one. Where
the two lines cannot share Word's one distance from the edge — they stand at different ones, or
one is not measured — each measured one stands in a frame at its own height, as two zones of a
kind do. Built alike, value for value, it is written once. A document the layout runs to one
page builds its first page as the last. Word has no footer for the last page: content built
otherwise for it is written there as it is built for the pages between the first and the last,
and the report says so — content
reading `page.number()` there included, unless the first page is the last. Content that reads
`page.number()` for the pages after the first is refused there, as it is on the first.

The rule of thumb: if the document leans on geometry — shapes, layered
designs, precise placement — export PDF for the reader and DOCX only as
an editable companion.

Round-trip coverage (paragraphs, tables, metadata, a Word chart and its workbook) lives in
[`DocxSemanticBackendTest`](../../render-docx/src/test/java/com/demcha/compose/document/backend/semantic/docx/DocxSemanticBackendTest.java).

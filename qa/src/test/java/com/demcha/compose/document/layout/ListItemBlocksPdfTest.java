package com.demcha.compose.document.layout;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A list item's blocks reach the PDF in the item's text column: drawn at the x the item's
 * text starts at, after the item's lead and before the next item, and on every page the
 * blocks run onto.
 *
 * <p>Pages are 300×600 with 12pt margins, in the default 14pt style.</p>
 */
class ListItemBlocksPdfTest {

    private static final double LEFT = 12.0;

    @Test
    void aNumberedItemsBlocksAreDrawnWhereItsTextStarts() throws Exception {
        byte[] pdf = render(list -> {
            list.hangingIndent(true).numbered();
            for (int i = 1; i <= 10; i++) {
                int n = i;
                list.item(item -> item.text("Lead " + n).blocks(b -> b.addParagraph("Body " + n)));
            }
            list.item(item -> item.text("Lead table").blocks(b -> b.addTable(t -> t
                    .columns(DocumentTableColumn.fixed(120)).row("Cell"))));
        });

        List<List<TextPosition>> lines = lines(glyphsByPage(pdf).get(0));
        List<Double> leads = lineStarts(lines, "Lead");
        List<Double> bodies = lineStarts(lines, "Body");
        assertThat(leads).hasSize(11);
        assertThat(bodies).hasSize(10);
        double textX = leads.get(9);
        assertThat(textX).as("past the widest number").isGreaterThan(LEFT + 15);
        assertThat(leads).allSatisfy(x -> assertThat(x).isCloseTo(textX, within(0.01)));
        assertThat(bodies).allSatisfy(x -> assertThat(x).isCloseTo(textX, within(0.01)));
        // The table's edge is at the text; its cell's text, past the cell's padding.
        assertThat(lineStarts(lines, "Cell")).singleElement()
                .satisfies(x -> assertThat(x).isBetween(textX - 0.01, textX + 10));
        // Each item reads lead, then body, then the next item.
        List<String> order = lines.stream().map(ListItemBlocksPdfTest::text).toList();
        assertThat(order).startsWith("1.Lead1", "Body1", "2.Lead2", "Body2");
        assertThat(order).endsWith("10.Lead10", "Body10", "11.Leadtable", "Cell");
    }

    @Test
    void aListAmongTheBlocksIsDrawnNumberedFromItsOwnStart() throws Exception {
        byte[] pdf = render(list -> list.hangingIndent(true).numbered().start(7)
                .item(item -> item.text("Seventh").blocks(b -> b.addList(inner -> inner.hangingIndent(true)
                        .numbered().items("Inner one", "Inner two"))))
                .addItem("Eighth"));

        List<String> order = lines(glyphsByPage(pdf).get(0)).stream().map(ListItemBlocksPdfTest::text).toList();
        assertThat(order).containsExactly("7.Seventh", "1.Innerone", "2.Innertwo", "8.Eighth");
    }

    @Test
    void aBlockRunOntoTheNextPageIsDrawnAtTheSameX() throws Exception {
        String body = "lorem ipsum dolor sit amet ".repeat(80).trim();
        byte[] pdf = render(list -> list.hangingIndent(true)
                .item(item -> item.text("Lead").blocks(b -> b.addParagraph(body)))
                .addItem("Next"));

        List<List<TextPosition>> pages = glyphsByPage(pdf);
        assertThat(pages).hasSizeGreaterThan(1);
        double textX = lineStarts(lines(pages.get(0)), "Lead").get(0);
        StringBuilder drawn = new StringBuilder();
        for (List<TextPosition> page : pages) {
            for (List<TextPosition> line : lines(page)) {
                String text = text(line);
                if (Character.isLowerCase(text.charAt(0))) {
                    assertThat((double) line.get(0).getXDirAdj()).as("line \"%s\"", text)
                            .isCloseTo(textX, within(0.01));
                    drawn.append(text);
                }
            }
        }
        // Spaces are not drawn: the glyphs read back are the body's letters, every one of them.
        assertThat(drawn.toString()).isEqualTo(body.replace(" ", ""));
        List<List<TextPosition>> lastPage = lines(pages.get(pages.size() - 1));
        assertThat(text(lastPage.get(lastPage.size() - 1))).isEqualTo("•Next");
    }

    private static byte[] render(Consumer<ListBuilder> list) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 600)
                .margin(DocumentInsets.of(12))
                .create()) {
            session.pageFlow().name("Root").addList(l -> list.accept(l.name("L"))).build();
            return session.toPdfBytes();
        }
    }

    private static List<Double> lineStarts(List<List<TextPosition>> lines, String prefix) {
        List<Double> out = new ArrayList<>();
        for (List<TextPosition> line : lines) {
            String text = text(line);
            int at = text.indexOf(prefix);
            if (at >= 0) {
                out.add((double) line.get(at).getXDirAdj());
            }
        }
        return out;
    }

    private static String text(List<TextPosition> glyphs) {
        // A space is not drawn as a glyph: a line reads as its letters, one per glyph, so an index
        // into the text is an index into the glyphs.
        StringBuilder out = new StringBuilder();
        glyphs.forEach(glyph -> out.append(glyph.getUnicode()));
        return out.toString();
    }

    /** The page's glyphs grouped into lines by baseline, top to bottom, each left to right. */
    private static List<List<TextPosition>> lines(List<TextPosition> glyphs) {
        Map<Long, List<TextPosition>> byBaseline = new LinkedHashMap<>();
        for (TextPosition glyph : glyphs) {
            byBaseline.computeIfAbsent(Math.round(glyph.getYDirAdj() * 10.0), y -> new ArrayList<>()).add(glyph);
        }
        return byBaseline.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> e.getValue().stream()
                        .sorted((a, b) -> Float.compare(a.getXDirAdj(), b.getXDirAdj())).toList())
                .toList();
    }

    private static List<List<TextPosition>> glyphsByPage(byte[] pdf) throws IOException {
        List<List<TextPosition>> out = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                List<TextPosition> onPage = new ArrayList<>();
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override
                    protected void processTextPosition(TextPosition text) {
                        if (!text.getUnicode().isBlank()) {
                            onPage.add(text);
                        }
                    }
                };
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                stripper.getText(document);
                out.add(onPage);
            }
        }
        return out;
    }
}

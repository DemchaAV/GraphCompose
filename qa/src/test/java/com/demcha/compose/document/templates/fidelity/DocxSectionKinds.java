package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.ShapeBuilder;
import com.demcha.compose.document.dsl.TimelineMarker;
import com.demcha.compose.document.node.DocumentBookmarkOptions;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentStroke;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The kinds of section {@link DocxSectionPairsTest} puts before and after one another: small ones,
 * each ending or starting with something the export keeps a value for while it writes, such as the
 * space owed below a paragraph, a list's level, a table just closed, a drawing waiting for the
 * paragraph that carries it, or a block moved to the next page.
 *
 * <p>They are laid out on a page of 360 by 340 points with a margin of 24. The kinds that push a
 * block onto the next page count on that size.</p>
 */
final class DocxSectionKinds {

    private static final DocumentTextStyle STYLE = DocumentTextStyle.DEFAULT;
    private static final DocumentTextStyle LONG = DocumentTextStyle.builder().fontName(FontName.COURIER).size(9)
            .color(DocumentColor.rgb(122, 40, 16)).build();
    private static final DocumentColor GREEN = DocumentColor.rgb(9, 99, 9);

    private DocxSectionKinds() {
    }

    /**
     * Every kind by its name, in one order.
     *
     * @param mark what each kind's text starts with, so that the text of two sections differs
     */
    static Map<String, Consumer<PageFlowBuilder>> marked(String mark) {
        Map<String, Consumer<PageFlowBuilder>> kinds = new LinkedHashMap<>();
        kinds.put("paragraph", page -> page.addParagraph(p -> p.text(mark + " para").textStyle(STYLE)));
        kinds.put("spaced paragraph", page -> page.addParagraph(p -> p.text(mark + " gap").textStyle(STYLE)
                .margin(new DocumentInsets(17, 0, 23, 0))));
        kinds.put("pulled paragraph", page -> page.addParagraph(p -> p.text(mark + " neg").textStyle(STYLE)
                .margin(new DocumentInsets(-3, 0, -9, 0))));
        kinds.put("list", page -> page.addList(list -> list.addItem(mark + " one").addItem(mark + " two")
                .itemSpacing(7).lineSpacing(3)));
        kinds.put("table", page -> page.addTable(table -> table.row(mark + " a", "b").row("c", "d")));
        kinds.put("panel", page -> page.addSection("P", section -> section
                .fillColor(DocumentColor.rgb(230, 240, 250)).stroke(DocumentStroke.of(DocumentColor.BLACK, 6))
                .padding(DocumentInsets.of(1)).addParagraph(mark + " panel")));
        kinds.put("row", page -> page.addRow(row -> row.addParagraph(mark + " left")
                .addParagraph("right\nsecond\nthird")));
        kinds.put("stack", page -> page.addLayerStack(stack -> stack
                .topLeft(paragraph(mark + " under", 0, 0)).topLeft(paragraph(mark + " over", 20, 4))));
        kinds.put("stack of shapes", page -> page.addLayerStack(stack -> stack
                .back(shape(80, 30, GREEN)).center(shape(10, 10, DocumentColor.BLACK))));
        kinds.put("canvas", page -> page.addCanvas(300, 120, canvas -> canvas
                .position(paragraph(mark + " on canvas", 0, 0), 10, 10)
                .position(paragraph(mark + " low", 0, 0), 150, 90)));
        kinds.put("page break", page -> page.addPageBreak(pageBreak -> {
        }));
        kinds.put("spacer", page -> page.spacer(10, 3));
        kinds.put("shape", page -> page.addShape(40, 40, DocumentColor.rgb(200, 0, 0)));
        kinds.put("line", page -> page.addDivider(divider -> divider.width(200)));
        kinds.put("container", page -> page.addContainer(container -> container.rectangle(120, 40)
                .fillColor(DocumentColor.rgb(200, 220, 255)).center(paragraph(mark + " box", 0, 0))));
        kinds.put("kept block on the next page", page -> {
            page.spacer(10, 250);
            page.addSection("K", section -> section.keepTogether().margin(new DocumentInsets(12, 0, 8, 0))
                    .addParagraph(mark + " k1").addParagraph(mark + " k2")
                    .addParagraph(mark + " k3").addParagraph(mark + " k4"));
        });
        kinds.put("stack on the next page", page -> {
            page.spacer(10, 262);
            page.addLayerStack(stack -> stack
                    .topLeft(paragraph(mark + " under", 0, 0)).topLeft(paragraph(mark + " over", 20, 4))
                    .margin(new DocumentInsets(15, 0, 0, 0)));
        });
        kinds.put("stack of shapes on the next page", page -> {
            page.spacer(10, 262);
            page.addLayerStack(stack -> stack
                    .back(shape(80, 30, GREEN)).center(shape(10, 10, DocumentColor.BLACK))
                    .margin(new DocumentInsets(15, 0, 0, 0)));
        });
        kinds.put("timeline", page -> page.addTimeline(timeline -> timeline
                .entry(TimelineMarker.dot(8, DocumentColor.BLACK), entry -> entry.title(mark + " e1"))
                .entry(TimelineMarker.dot(8, DocumentColor.BLACK), entry -> entry.title(mark + " e2"))));
        kinds.put("canvas after a page break", page -> {
            page.addPageBreak(pageBreak -> {
            });
            page.addCanvas(300, 280, canvas -> canvas.position(paragraph(mark + " on canvas", 0, 0), 10, 10));
        });
        kinds.put("heading", page -> page.addParagraph(p -> p.text(mark + " head").textStyle(STYLE)
                .anchor(mark + "-h").bookmark(new DocumentBookmarkOptions(mark + " head", 0))));
        return kinds;
    }

    /**
     * A section that is none of the kinds: one paragraph of more characters than any of them has, in a
     * font, a size and a colour that none of them is set in.
     */
    static Consumer<PageFlowBuilder> longParagraph() {
        return page -> page.addParagraph(p -> p.text("A long paragraph in a style that none of the kinds is set in, "
                + "with more characters in it than any one of them has.").textStyle(LONG));
    }

    private static DocumentNode paragraph(String text, double above, double below) {
        return new ParagraphBuilder().text(text).textStyle(STYLE)
                .margin(new DocumentInsets(above, 0, below, 0)).build();
    }

    private static DocumentNode shape(double width, double height, DocumentColor fill) {
        return new ShapeBuilder().size(width, height).fillColor(fill).build();
    }
}

package com.demcha.compose.document.templates.data;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.ImageBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.ShapeContainerBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.style.ClipPolicy;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.style.DocumentTransform;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.templates.data.VisibleText.Fault;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Small documents that have one fault each, which a reader would see and a search of the PDF's text would not. Each can
 * be drawn without its fault too, and is otherwise the same then.
 */
enum PlantedDocument {

    /**
     * The last line stands where the letters that are cut away would be, and is over nothing a reader sees: it is as far
     * below the frame as keeps it clear of what the frame leaves of them.
     */
    CUT_AWAY(Map.of(Fault.CUT_BY_A_FRAME, "Thankyou", Fault.NOT_SEEN, "Thankyou"), (page, broken) ->
            page.addContainer(frame -> frame.rectangle(200, broken ? 11 : 40).clipPolicy(ClipPolicy.CLIP_BOUNDS)
                    .topLeft(text("Paid by card\nThank you", DocumentColor.BLACK)))
                    .addSpacer(gap -> gap.height(2)).add(text("Paid by cash", DocumentColor.BLACK))),

    CUT_IN_HALF(Map.of(Fault.CUT_BY_A_FRAME, "Paidbycard", Fault.NOT_SEEN, "Paidbycard"), (page, broken) ->
            page.addContainer(frame -> frame.rectangle(200, broken ? 5 : 20).clipPolicy(ClipPolicy.CLIP_BOUNDS)
                    .topLeft(text("Paid by card", DocumentColor.BLACK)))),

    UNDER_A_PICTURE(Map.of(Fault.NOT_SEEN, "Paidbycard"), (page, broken) ->
            page.addContainer(frame -> {
                DocumentNode words = text("Paid by card", DocumentColor.BLACK);
                DocumentNode picture = new ImageBuilder().source(picture()).size(200, 20).build();
                frame.rectangle(200, 20).topLeft(broken ? words : picture).topLeft(broken ? picture : words);
            })),

    WHITE_ON_WHITE(Map.of(Fault.NOT_SEEN, "Paidbycard"), (page, broken) ->
            page.add(text("Paid by card", broken ? DocumentColor.WHITE : DocumentColor.BLACK))),

    OVER_THE_EDGE(Map.of(Fault.OFF_THE_PAGE, "card", Fault.NOT_SEEN, "card", Fault.OUT_OF_ITS_BLOCK, "Paidbycard"),
            (page, broken) -> page.add(moved(broken ? 200 : 0))),

    IN_THE_NEXT_CELL(Map.of(Fault.OUT_OF_ITS_BLOCK, "bycard"), (page, broken) ->
            page.addTable(table -> table.columns(DocumentTableColumn.fixed(80), DocumentTableColumn.fixed(120))
                    .rowCells(DocumentTableCell.node(moved(broken ? 52.5 : 0)), DocumentTableCell.text("")))),

    BELOW_ITS_CARD(Map.of(Fault.OUT_OF_ITS_BLOCK, "Thankyou"), (page, broken) ->
            page.addContainer(card -> card.rectangle(200, broken ? 15 : 40).fillColor(DocumentColor.rgb(230, 230, 230))
                    .clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                    .topLeft(text("Paid by card\nThank you", DocumentColor.BLACK)))),

    BELOW_ITS_DISC(Map.of(Fault.OUT_OF_ITS_BLOCK, "Thankyou"), (page, broken) ->
            page.addContainer(card -> card.ellipse(200, broken ? 15 : 40).fillColor(DocumentColor.rgb(230, 230, 230))
                    .clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                    .topLeft(text("Paid by card\nThank you", DocumentColor.BLACK)))),

    TOUCHING_ANOTHER_LINE(Map.of(Fault.OVER_ANOTHER_TEXT, "pT"), (page, broken) ->
            page.addContainer(frame -> frame.rectangle(200, 40).clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                    .topLeft(text("p", DocumentColor.BLACK))
                    .position(text("T", DocumentColor.BLACK), 0, broken ? 9.4 : 10.5, LayerAlign.TOP_LEFT))),

    OVER_ANOTHER_LINE(Map.of(Fault.OVER_ANOTHER_TEXT, "PaidbycardPaidbycash"), (page, broken) ->
            page.addContainer(frame -> frame.rectangle(200, 40).clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                    .topLeft(text("Paid by card", DocumentColor.BLACK))
                    .position(text("Paid by cash", DocumentColor.BLACK), 0, broken ? 2 : 16, LayerAlign.TOP_LEFT))),

    HALF_A_POINT(Map.of(Fault.TOO_SMALL, "Paidbycard"), (page, broken) ->
            page.add(text("Paid by card", DocumentColor.BLACK, broken ? 0.5 : 11))),

    SHRUNK_TO_FIT(Map.of(Fault.TOO_SMALL, "Paidbycard"), (page, broken) ->
            page.add(text("Paid by card", DocumentColor.BLACK, broken ? 4.5 : 5.1))),

    /** The layout has the text at its full size, so what is drawn is out of its box as well. */
    SCALED_DOWN(Map.of(Fault.TOO_SMALL, "Paidbycard", Fault.OUT_OF_ITS_BLOCK, "Paidbycard"), (page, broken) ->
            page.addContainer(frame -> frame.rectangle(200, 20).clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                    .topLeft(text("Paid by card", DocumentColor.BLACK))
                    .transform(broken ? DocumentTransform.scale(0.05) : DocumentTransform.none()))),

    SQUEEZED(Map.of(Fault.TOO_SMALL, "Paidbycard"), (page, broken) ->
            page.addContainer(frame -> frame.rectangle(200, 20).clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                    .topLeft(text("Paid by card", DocumentColor.BLACK))
                    .transform(broken ? DocumentTransform.scale(1, 0.05) : DocumentTransform.none()))),

    /** As in {@link #SCALED_DOWN} the text is out of its box as well, by its sides. */
    NARROWED(Map.of(Fault.TOO_SMALL, "Paidbycard", Fault.OUT_OF_ITS_BLOCK, "Paidbycard"), (page, broken) ->
            page.addContainer(frame -> frame.rectangle(200, 20).clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                    .topLeft(text("Paid by card", DocumentColor.BLACK))
                    .transform(broken ? DocumentTransform.scale(0.05, 1) : DocumentTransform.none())));

    private final Map<Fault, String> faults;
    private final BiConsumer<PageFlowBuilder, Boolean> content;

    PlantedDocument(Map<Fault, String> faults, BiConsumer<PageFlowBuilder, Boolean> content) {
        this.faults = faults;
        this.content = content;
    }

    /** What is wrong with the document, each with the letters it is wrong with, in the order they are drawn. */
    Map<Fault, String> faults() {
        return faults;
    }

    /** The document, with its fault or without it. */
    DrawnDocument drawn(boolean broken) throws Exception {
        return drawn(page -> content.accept(page, broken));
    }

    /** A document of one small page. */
    static DrawnDocument drawn(Consumer<PageFlowBuilder> content) throws Exception {
        try (DocumentSession session = GraphCompose.document().pageSize(260, 160).margin(DocumentInsets.of(20)).create()) {
            session.pageFlow(content::accept);
            return DrawnDocument.of(session);
        }
    }

    static DocumentNode text(String text, DocumentColor color) {
        return text(text, color, 11);
    }

    private static DocumentNode text(String text, DocumentColor color, double size) {
        return new ParagraphBuilder().text(text)
                .textStyle(DocumentTextStyle.builder().size(size).color(color).build()).build();
    }

    /** The words in a box that is as wide as they are, so far to the right of its left edge. */
    private static DocumentNode moved(double right) {
        return new ShapeContainerBuilder().rectangle(70, 20).clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                .position(text("Paid by card", DocumentColor.BLACK), right, 0, LayerAlign.TOP_LEFT).build();
    }

    private static DocumentImageData picture() {
        BufferedImage grey = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        grey.setRGB(0, 0, 0xCCDDEE);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try {
            ImageIO.write(grey, "png", png);
        } catch (IOException broken) {
            throw new UncheckedIOException(broken);
        }
        return DocumentImageData.fromBytes(png.toByteArray());
    }
}

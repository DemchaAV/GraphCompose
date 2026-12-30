package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.templates.data.TextPlaces.Text;
import com.demcha.compose.document.templates.data.VisibleText.Placed;

import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What {@link VisibleText} reads of a document, text by text, for the tests that stand in a family's own package beside
 * its samples.
 *
 * @param layout   where the layout put everything
 * @param texts    the texts, in the order they are drawn
 * @param findings what a reader does not see right, in words
 */
public record CvLetterReceiptRotaDrawnTexts(LayoutGraph layout, List<Drawn> texts, List<String> findings) {

    /**
     * The letters of a paragraph or a cell that the PDF draws.
     *
     * @param page the page, from 0
     * @param path the layout's path of the text
     * @param says the letters, without the spaces
     * @param ink  the box round their ink, in points from the page's left and bottom edge
     */
    public record Drawn(int page, String path, String says, Rectangle2D ink) {
    }

    /** Draws the session's document as a PDF and reads it. */
    public static CvLetterReceiptRotaDrawnTexts of(DocumentSession session) throws Exception {
        DrawnDocument document = DrawnDocument.of(session);
        VisibleText.Reading reading = VisibleText.of(document);
        Map<Text, List<Placed>> letters = new IdentityHashMap<>();
        List<Text> order = new ArrayList<>();
        for (Placed each : reading.letters()) {
            letters.computeIfAbsent(each.line().text(), text -> {
                order.add(text);
                return new ArrayList<>();
            }).add(each);
        }
        return new CvLetterReceiptRotaDrawnTexts(document.layout(),
                order.stream().map(text -> drawn(text, letters.get(text))).toList(),
                reading.findings().stream().map(finding -> finding.text().says() + " on page " + (finding.text().page() + 1)
                        + ": " + finding.fault()).distinct().toList());
    }

    private static Drawn drawn(Text text, List<Placed> letters) {
        StringBuilder says = new StringBuilder();
        Rectangle2D ink = null;
        for (Placed each : letters) {
            says.append(each.letter().text());
            if (each.letter().ink() != null) {
                Rectangle2D own = each.letter().ink().getBounds2D();
                ink = ink == null ? own : ink.createUnion(own);
            }
        }
        if (ink == null) {
            throw new IllegalStateException("no letter of " + text.name() + " has ink");
        }
        return new Drawn(text.page(), text.name(), says.toString(), ink);
    }
}

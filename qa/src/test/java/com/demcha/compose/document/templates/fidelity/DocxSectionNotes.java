package com.demcha.compose.document.templates.fidelity;

import com.demcha.compose.document.backend.semantic.docx.DocxExportReport.Note;
import org.w3c.dom.Element;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What an export of two sections says about the second of them.
 *
 * <p>A note belongs to a section by a sign it carries in its path or its detail: the section's
 * number, or the name of its flow, which every path into it starts with. The flows are named
 * {@link #FIRST_FLOW} and {@link #SECOND_FLOW}, words no note uses for anything else. A note that
 * carries neither section's sign, or both, belongs to nobody and is refused, not passed over.</p>
 *
 * <p>One note is given once for the whole document and carries no sign: "line height", which counts
 * the paragraphs of text written at an exact height, in both sections and their headers and footers.
 * It is taken as that note only where it has no path and its number is the number of such paragraphs
 * the file holds, and it has to be there whenever the file holds any.</p>
 *
 * @param ofTheSecond the second section's notes, in the order they were given
 * @param refused     what is wrong with the rest, empty where every note has its place
 */
record DocxSectionNotes(List<Note> ofTheSecond, List<String> refused) {

    static final String FIRST_FLOW = "FlowOne";
    static final String SECOND_FLOW = "FlowTwo";

    private static final Pattern FIRST = Pattern.compile("\\bsection 1\\b|\\b" + FIRST_FLOW + "\\b");
    private static final Pattern SECOND = Pattern.compile("\\bsection 2\\b|\\b" + SECOND_FLOW + "\\b");
    private static final Pattern HEADER_OR_FOOTER = Pattern.compile("word/(header|footer)\\d+\\.xml");

    /**
     * Gives each note its section.
     *
     * @param document what to call the document where a part of it cannot be read
     * @param notes    every note of the export
     * @param docx     what the export wrote
     */
    static DocxSectionNotes of(String document, List<Note> notes, byte[] docx) throws IOException {
        List<Note> ofTheSecond = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        int exact = exactLinesOfText(document, docx);
        int counts = 0;
        for (Note note : notes) {
            String said = note.path() + "\n" + note.detail();
            boolean first = FIRST.matcher(said).find();
            boolean second = SECOND.matcher(said).find();
            if (first && second) {
                refused.add("a note names both sections: " + note);
            } else if (second) {
                ofTheSecond.add(note);
            } else if (!first && isTheCountOfExactLines(note, exact)) {
                counts++;
            } else if (!first) {
                refused.add("a note names neither section: " + note);
            }
        }
        if (counts != (exact > 0 ? 1 : 0)) {
            refused.add("the file holds " + exact + " paragraphs of text at an exact height, and " + counts
                        + " notes say so");
        }
        return new DocxSectionNotes(List.copyOf(ofTheSecond), List.copyOf(refused));
    }

    private static boolean isTheCountOfExactLines(Note note, int exact) {
        return note.subject().equals("line height") && note.path() == null
               && note.detail().startsWith(exact == 1 ? "the lines of one paragraph are "
                : "the lines of " + exact + " paragraphs are ");
    }

    /** How many paragraphs of the body, the headers and the footers hold text at an exact height. */
    private static int exactLinesOfText(String document, byte[] docx) throws IOException {
        int exact = 0;
        for (Map.Entry<String, byte[]> part : DocxSectionReading.parts(document, docx).entrySet()) {
            if (part.getKey().equals("word/document.xml") || HEADER_OR_FOOTER.matcher(part.getKey()).matches()) {
                Element root = DocxSectionReading.root(part.getKey(), part.getValue());
                for (Element paragraph : DocxSectionReading.under(root, DocxSectionReading.W, "p")) {
                    if (DocxSectionReading.isExact(paragraph) && holdsText(paragraph)) {
                        exact++;
                    }
                }
            }
        }
        return exact;
    }

    private static boolean holdsText(Element paragraph) {
        List<Element> runs = new ArrayList<>(DocxSectionReading.elements(paragraph, "r"));
        DocxSectionReading.elements(paragraph, "hyperlink")
                .forEach(link -> runs.addAll(DocxSectionReading.elements(link, "r")));
        return runs.stream().flatMap(run -> DocxSectionReading.elements(run, "t").stream())
                .anyMatch(text -> !text.getTextContent().isBlank());
    }
}

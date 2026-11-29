package com.demcha.compose.engine.text.markdown;

import com.demcha.compose.engine.components.content.text.TextDataBody;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.vladsch.flexmark.ast.*;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.ast.Node;
import com.vladsch.flexmark.util.ast.NodeVisitor;
import com.vladsch.flexmark.util.ast.VisitHandler;
import com.vladsch.flexmark.util.data.MutableDataSet;

import java.util.ArrayList;
import java.util.List;

public class MarkDownParser {
    private static final ThreadLocal<Parser> PARSER = ThreadLocal.withInitial(
            () -> Parser.builder(new MutableDataSet()).build());

    public List<TextDataBody> getBody(String markdown, TextStyle style) {
        Node document = PARSER.get().parse(markdown == null ? "" : markdown);

        List<TextDataBody> resultList = new ArrayList<>();

        final NodeVisitor[] visitor = new NodeVisitor[1];
        visitor[0] = new NodeVisitor(
                // 1) Ordered list items keep the number and delimiter typed before them ("1.", "3)"),
                // which the parser holds as the item's marker, not as text: set before the item's
                // text in the paragraph's style, as the page sets a typed "- " marker. Handlers
                // match a node's own class, so a bullet item (BulletListItem) takes none: the page
                // keeps a typed bullet marker itself and hands the parser the rest of the line.
                new VisitHandler<>(OrderedListItem.class, node -> {
                    // The space a body apart, as the page sets a typed marker's: a line that breaks
                    // after the marker drops it, where it would count a trailing space in a body
                    // holding letters.
                    resultList.add(new TextDataBody(node.getOpeningMarker().toString(), style));
                    resultList.add(new TextDataBody(" ", style));
                    visitor[0].visitChildren(node);
                }),

                // 2) Preserve line breaks
                new VisitHandler<>(SoftLineBreak.class,
                        br -> resultList.add(new TextDataBody(" ",
                                new TextStyle(style.fontName(), style.size(), TextDecoration.DEFAULT, style.color(),
                                        style.letterSpacing())))),
                new VisitHandler<>(HardLineBreak.class,
                        br -> resultList.add(new TextDataBody(" ",
                                new TextStyle(style.fontName(), style.size(), TextDecoration.DEFAULT, style.color(),
                                        style.letterSpacing())))),

                // 3) Headers
                new VisitHandler<>(Heading.class, node -> {
                    int level = node.getLevel();
                    double scale = switch (level) {
                        case 1 -> 2.0;
                        case 2 -> 1.5;
                        case 3 -> 1.25;
                        default -> 1.0;
                    };
                    double newSize = style.size() * scale;
                    TextStyle headerStyle = new TextStyle(style.fontName(), newSize, TextDecoration.BOLD,
                            // Tracking is carried across unchanged, deliberately.
                            // Scaling it with the heading breaks two things: the
                            // value arrives already quantised to the hundredth of a
                            // point that DrawingML can state, and 0.33 x 1.5 is
                            // 0.495 — which the engine would measure and PPTX would
                            // have to round back to 0.50, reopening the very gap
                            // between measurement and file the quantisation exists
                            // to close. It would also scale an absolute points(1.2)
                            // that was never meant to follow the font size, and by
                            // here the unit is gone, so the two cannot be told
                            // apart.
                            style.color(), style.letterSpacing());

                    // Add newline before header for better separation
                    // resultList.add(new TextDataBody("\n",
                    //        new TextStyle(style.fontName(), style.size(), TextDecoration.DEFAULT, style.color())));

                    // We need to visit children (the text inside the header) but force our new
                    // headerStyle
                    // The problem is visitChildren(node) uses the global 'style' or doesn't pass
                    // context easily
                    // unless we refactor to pass style recursively.
                    // A simpler approach for this visitor structure: manually iterate children and
                    // apply style.

                    Node child = node.getFirstChild();
                    while (child != null) {
                        if (child instanceof Text) {
                            String text = child.getChars().toString();
                            resultList.add(new TextDataBody(text, headerStyle));
                        } else {
                            // If there are other nodes (like emphasis inside header), we might miss them if
                            // we don't recurse.
                            // But recursion here with a DIFFERENT style requires changing the getBody
                            // signature or helper.
                            // For now, let's just grab the text content of the header.
                            // Or better: use a helper method if we want to support bold inside header.
                            // Given existing recursive structure uses scope-scope variables or just 'style'
                            // param which is fixed for getBody...
                            // Actually, let's just grab the string content of the header node to keep it
                            // simple and robust for now.
                            resultList.add(new TextDataBody(child.getChars().toString(), headerStyle));
                        }
                        child = child.getNext();
                    }

                    // Add newline after header
                    // resultList.add(new TextDataBody("\n",
                    //        new TextStyle(style.fontName(), style.size(), TextDecoration.DEFAULT, style.color())));
                }),

                // 4) Text nodes (your current logic)
                new VisitHandler<>(Text.class, textNode -> {
                    TextDecoration decoration = determineStyle(textNode, style.decoration());
                    TextStyle newTextStyle = new TextStyle(style.fontName(), style.size(), decoration, style.color(),
                            style.letterSpacing());

                    String rawText = textNode.getChars().toString();
                    splitKeepingWhitespace(rawText).stream()
                            .filter(s -> !s.isEmpty())
                            .forEach(chunk -> resultList.add(new TextDataBody(chunk, newTextStyle)));
                }));

        visitor[0].visit(document);
        return resultList;
    }

    /**
     * The face a piece of text is set in: the paragraph's own, with the emphasis around the piece
     * added to it.
     *
     * <p>Text with no emphasis keeps the paragraph's face whatever it is, so a bold paragraph
     * holding an underscore inside a word stays bold. Emphasis adds bold or italic to a face that
     * is bold, italic, both or neither. An underlined or struck-through paragraph keeps its
     * decoration on text outside emphasis, while emphasised text takes the emphasis face alone:
     * a piece carries one decoration, and none of them is both underlined and bold.</p>
     *
     * @param node      the text node
     * @param paragraph the paragraph's own face, {@code null} read as none
     */
    private TextDecoration determineStyle(Node node, TextDecoration paragraph) {
        TextDecoration base = paragraph == null ? TextDecoration.DEFAULT : paragraph;
        boolean isBold = false;
        boolean isItalic = false;

        Node parent = node.getParent();
        while (parent != null) {
            if (parent instanceof StrongEmphasis)
                isBold = true;
            if (parent instanceof Emphasis)
                isItalic = true;
            parent = parent.getParent();
        }

        if (!isBold && !isItalic) {
            return base;
        }
        if (base == TextDecoration.BOLD || base == TextDecoration.BOLD_ITALIC) {
            isBold = true;
        }
        if (base == TextDecoration.ITALIC || base == TextDecoration.BOLD_ITALIC) {
            isItalic = true;
        }
        if (isBold && isItalic)
            return TextDecoration.BOLD_ITALIC;
        if (isBold)
            return TextDecoration.BOLD;
        if (isItalic)
            return TextDecoration.ITALIC;
        return TextDecoration.DEFAULT;
    }

    private List<String> splitKeepingWhitespace(String value) {
        if (value == null || value.isEmpty()) {
            return List.of();
        }

        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean currentWhitespace = Character.isWhitespace(value.charAt(0));
        for (int index = 0; index < value.length(); index++) {
            char ch = value.charAt(index);
            boolean whitespace = Character.isWhitespace(ch);
            if (whitespace != currentWhitespace && !current.isEmpty()) {
                chunks.add(current.toString());
                current.setLength(0);
                currentWhitespace = whitespace;
            }
            current.append(ch);
        }
        if (!current.isEmpty()) {
            chunks.add(current.toString());
        }
        return List.copyOf(chunks);
    }

}

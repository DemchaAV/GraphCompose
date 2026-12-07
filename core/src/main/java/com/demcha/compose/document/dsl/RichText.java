package com.demcha.compose.document.dsl;

import com.demcha.compose.document.emoji.EmojiLibrary;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.node.*;
import com.demcha.compose.document.style.*;
import com.demcha.compose.document.svg.SvgIcon;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Fluent builder for mixed-style text inside a single paragraph.
 *
 * <p>Use this when a paragraph needs more than one styled segment — for
 * example label/value pairs, status badges inline with body copy, or accented
 * keywords. Each chained call appends one {@link InlineTextRun} to the
 * builder; {@link #runs()} produces the immutable list that
 * {@link ParagraphBuilder#rich(RichText)} accepts.</p>
 *
 * <p>Example:</p>
 * <pre>{@code
 * RichText line = RichText.text("Status: ")
 *         .bold("Pending")
 *         .plain(" — last review on ")
 *         .accent("Mar 14", DocumentColor.of(new Color(40, 90, 180)));
 *
 * section.addRich(line);
 * }</pre>
 *
 * <p>Inside a configuration lambda — {@code rich(t -> ...)} or
 * {@code addRich(t -> ...)} — seed the supplied builder with
 * {@link #plain(String)}:</p>
 * <pre>{@code
 * section.addRich(t -> t.plain("Status: ").bold("Pending"));
 * }</pre>
 *
 * @author Artem Demchyshyn
 * @since 1.0.0
 */
public final class RichText {
    private final List<InlineRun> runs = new ArrayList<>();

    private RichText() {
    }

    /**
     * Starts a rich text builder with no runs.
     *
     * @return empty rich text builder
     */
    public static RichText empty() {
        return new RichText();
    }

    /**
     * Starts a rich text builder seeded with one plain text run.
     *
     * <p>This is a {@code static} factory for standalone chains such as
     * {@code RichText.text("Status: ").bold("Pending")}. Inside a
     * {@code rich(t -> ...)} / {@code addRich(t -> ...)} lambda, seed the
     * supplied builder with {@link #plain(String)} instead: {@code t.text(...)}
     * resolves to this factory (Java permits static calls through an instance
     * reference), builds a separate {@code RichText}, and appends nothing to
     * {@code t} — the paragraph would silently render empty.</p>
     *
     * @param text first plain text fragment
     * @return rich text builder ready for chained calls
     */
    public static RichText text(String text) {
        return new RichText().plain(text);
    }

    /**
     * Appends a plain (paragraph-style) text run.
     *
     * @param text text fragment
     * @return this builder
     */
    public RichText plain(String text) {
        runs.add(new InlineTextRun(text == null ? "" : text));
        return this;
    }

    /**
     * Appends a bold text run.
     *
     * @param text text fragment
     * @return this builder
     */
    public RichText bold(String text) {
        return decorated(text, DocumentTextDecoration.BOLD);
    }

    /**
     * Appends an italic text run.
     *
     * @param text text fragment
     * @return this builder
     */
    public RichText italic(String text) {
        return decorated(text, DocumentTextDecoration.ITALIC);
    }

    /**
     * Appends a bold-italic text run.
     *
     * @param text text fragment
     * @return this builder
     */
    public RichText boldItalic(String text) {
        return decorated(text, DocumentTextDecoration.BOLD_ITALIC);
    }

    /**
     * Appends an underlined text run.
     *
     * @param text text fragment
     * @return this builder
     */
    public RichText underline(String text) {
        return decorated(text, DocumentTextDecoration.UNDERLINE);
    }

    /**
     * Appends a strikethrough text run.
     *
     * @param text text fragment
     * @return this builder
     */
    public RichText strikethrough(String text) {
        return decorated(text, DocumentTextDecoration.STRIKETHROUGH);
    }

    /**
     * Appends a colored text run with the default decoration.
     *
     * @param text  text fragment
     * @param color text color
     * @return this builder
     */
    public RichText color(String text, DocumentColor color) {
        return styled(text, DocumentTextStyle.builder().color(color).build());
    }

    /**
     * Convenience overload accepting a {@link Color}.
     *
     * @param text  text fragment
     * @param color text color
     * @return this builder
     */
    public RichText color(String text, Color color) {
        return color(text, color == null ? null : DocumentColor.of(color));
    }

    /**
     * Appends a bold-and-colored "accent" text run — the typical pattern for
     * highlighting status keywords ("Pending", "Paid", "Overdue") inline.
     *
     * @param text  text fragment
     * @param color accent color
     * @return this builder
     */
    public RichText accent(String text, DocumentColor color) {
        return styled(text, DocumentTextStyle.builder()
                .decoration(DocumentTextDecoration.BOLD)
                .color(color)
                .build());
    }

    /**
     * Convenience overload of {@link #accent(String, DocumentColor)} accepting a
     * {@link Color}.
     *
     * @param text  text fragment
     * @param color accent color
     * @return this builder
     */
    public RichText accent(String text, Color color) {
        return accent(text, color == null ? null : DocumentColor.of(color));
    }

    /**
     * Appends a sized text run (e.g., for inline larger keyword) at the default
     * decoration and color.
     *
     * @param text text fragment
     * @param size font size in points
     * @return this builder
     */
    public RichText size(String text, double size) {
        return styled(text, DocumentTextStyle.builder().size(size).build());
    }

    /**
     * Appends a fully-styled text run.
     *
     * @param text  text fragment
     * @param style explicit style for this run; when {@code null}, falls back
     *              to the paragraph default
     * @return this builder
     */
    public RichText style(String text, DocumentTextStyle style) {
        return appendRun(text, style, null);
    }

    /**
     * Appends an inline run drawn on a rounded background "chip" — styled text on
     * a padded fill, on the text baseline (e.g. a GitHub-style inline {@code code}
     * span or a status badge). The chip wraps with the line; its background is a
     * PDF decoration (text-only backends keep the text and drop the fill).
     *
     * @param text         visible text
     * @param textStyle    glyph style; falls back to the paragraph style when {@code null}
     * @param background   chip fill colour; must not be {@code null}
     * @param cornerRadius corner radius in points, clamped to half the chip height
     * @param padding      inset between the glyphs and the chip edges
     * @return this builder
     * @throws IllegalArgumentException if {@code cornerRadius} is negative or non-finite
     * @since 1.9.0
     */
    public RichText highlight(String text, DocumentTextStyle textStyle,
                              DocumentColor background, double cornerRadius, DocumentInsets padding) {
        return highlight(text, textStyle, background, cornerRadius, padding, null);
    }

    /**
     * Appends a clickable highlight chip: as {@link #highlight(String,
     * DocumentTextStyle, DocumentColor, double, DocumentInsets)}, but the whole
     * chip (glyphs and padding) becomes an external link.
     *
     * @param text         visible text
     * @param textStyle    glyph style; falls back to the paragraph style when {@code null}
     * @param background   chip fill colour; must not be {@code null}
     * @param cornerRadius corner radius in points, clamped to half the chip height
     * @param padding      inset between the glyphs and the chip edges
     * @param link         external link metadata, or {@code null} for no link
     * @return this builder
     * @throws IllegalArgumentException if {@code cornerRadius} is negative or non-finite
     * @since 1.9.0
     */
    public RichText highlight(String text, DocumentTextStyle textStyle, DocumentColor background,
                              double cornerRadius, DocumentInsets padding, DocumentLinkOptions link) {
        Objects.requireNonNull(background, "background");
        runs.add(new InlineHighlightRun(text == null ? "" : text, textStyle,
                new InlineBackground(background, cornerRadius, padding), link));
        return this;
    }

    /**
     * Appends an inline code chip with engine defaults — a monospace font, a
     * muted code ink and a light rounded background (e.g.
     * {@code code("io.github.demchaav")}).
     *
     * @param text the code text
     * @return this builder
     * @since 1.9.0
     */
    public RichText code(String text) {
        runs.add(new InlineHighlightRun(text == null ? "" : text, CodeChip.STYLE, CodeChip.BACKGROUND));
        return this;
    }

    /**
     * Appends an inline code chip with an explicit glyph style (e.g. to match the
     * paragraph size), keeping the default chip fill and padding.
     *
     * @param text      the code text
     * @param textStyle the glyph style (typically a monospace font)
     * @return this builder
     * @since 1.9.0
     */
    public RichText code(String text, DocumentTextStyle textStyle) {
        runs.add(new InlineHighlightRun(text == null ? "" : text, textStyle, CodeChip.BACKGROUND));
        return this;
    }

    /**
     * Appends a coloured chip: {@code text} in {@code fg} on a {@code bg} fill,
     * with the default code radius and padding.
     *
     * <p>A rich-text builder is assembled without a paragraph, so — unlike
     * {@link ParagraphBuilder#inlineChip(String, DocumentColor, DocumentColor)},
     * which reads the paragraph it is called on — these glyphs are drawn at the
     * default family and size. In a paragraph styled to another size, reach for
     * {@link #highlight(String, DocumentTextStyle, DocumentColor, double, DocumentInsets)}
     * with an explicit style instead.</p>
     *
     * @param text the text
     * @param fg   the text colour
     * @param bg   the chip fill colour; must not be {@code null}
     * @return this builder
     * @since 1.9.0
     */
    public RichText chip(String text, DocumentColor fg, DocumentColor bg) {
        Objects.requireNonNull(bg, "bg");
        runs.add(new InlineHighlightRun(text == null ? "" : text,
                DocumentTextStyle.builder().color(fg).build(),
                new InlineBackground(bg, CodeChip.BACKGROUND.cornerRadius(), CodeChip.BACKGROUND.padding())));
        return this;
    }

    /**
     * Appends a clickable link run with default link styling.
     *
     * @param text    visible link text
     * @param options link metadata
     * @return this builder
     */
    public RichText link(String text, DocumentLinkOptions options) {
        return appendRun(text, null, options);
    }

    /**
     * Convenience link overload using a raw URI string.
     *
     * @param text visible link text
     * @param uri  link target URI
     * @return this builder
     */
    public RichText link(String text, String uri) {
        return link(text, new DocumentLinkOptions(uri == null ? "" : uri));
    }

    /**
     * Appends an internal-link run that jumps to a named {@code anchor(...)}
     * elsewhere in the same document, using the default link style.
     *
     * @param text   visible link text
     * @param anchor target anchor name
     * @return this builder
     * @throws IllegalArgumentException if {@code anchor} is blank
     * @since 1.9.0
     */
    public RichText linkTo(String text, String anchor) {
        return linkTo(text, null, anchor);
    }

    /**
     * Appends a styled internal-link run that jumps to a named {@code anchor(...)}
     * elsewhere in the same document.
     *
     * @param text   visible link text
     * @param style  explicit style for this run, or {@code null} for the link default
     * @param anchor target anchor name
     * @return this builder
     * @throws IllegalArgumentException if {@code anchor} is blank
     * @since 1.9.0
     */
    public RichText linkTo(String text, DocumentTextStyle style, String anchor) {
        runs.add(new InlineTextRun(text == null ? "" : text, style, new InternalLinkTarget(anchor)));
        return this;
    }

    /**
     * Appends a fully-customized run with both an explicit style and link
     * metadata.
     *
     * @param text  text fragment
     * @param style explicit style or {@code null}
     * @param link  link metadata or {@code null}
     * @return this builder
     */
    public RichText with(String text, DocumentTextStyle style, DocumentLinkOptions link) {
        return appendRun(text, style, link);
    }

    /**
     * Appends a single space, useful between styled keywords.
     *
     * @return this builder
     */
    public RichText space() {
        return plain(" ");
    }

    /**
     * Appends another rich-text builder's runs in source order.
     *
     * @param other another rich text builder
     * @return this builder
     */
    public RichText append(RichText other) {
        Objects.requireNonNull(other, "other");
        runs.addAll(other.runs);
        return this;
    }

    /**
     * Appends an inline image run with default {@link InlineImageAlignment#CENTER}
     * alignment and zero offset.
     *
     * @param imageData image payload
     * @param width     target width in points
     * @param height    target height in points
     * @return this builder
     */
    public RichText image(DocumentImageData imageData, double width, double height) {
        return image(imageData, width, height, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline image run with explicit vertical alignment.
     *
     * @param imageData image payload
     * @param width     target width in points
     * @param height    target height in points
     * @param alignment vertical alignment relative to surrounding text
     * @return this builder
     */
    public RichText image(DocumentImageData imageData,
                          double width,
                          double height,
                          InlineImageAlignment alignment) {
        return image(imageData, width, height, alignment, 0.0, null);
    }

    /**
     * Appends a clickable inline image run; the link annotation covers the
     * image rectangle on supporting backends.
     *
     * @param imageData      image payload
     * @param width          target width in points
     * @param height         target height in points
     * @param alignment      vertical alignment relative to surrounding text
     * @param baselineOffset extra vertical shift in points; positive moves up
     * @param linkOptions    optional link metadata
     * @return this builder
     */
    public RichText image(DocumentImageData imageData,
                          double width,
                          double height,
                          InlineImageAlignment alignment,
                          double baselineOffset,
                          DocumentLinkOptions linkOptions) {
        return image(imageData, width, height, alignment, baselineOffset, linkOptions, null);
    }

    /**
     * Appends an inline image run with optional link metadata and a text
     * description for readers that cannot see the image (alternative text).
     *
     * @param imageData      image payload
     * @param width          target width in points
     * @param height         target height in points
     * @param alignment      vertical alignment relative to surrounding text
     * @param baselineOffset extra vertical shift in points; positive moves up
     * @param linkOptions    optional link metadata, or {@code null}
     * @param altText        text description, or {@code null}/blank for none;
     *                       kept stripped of leading and trailing whitespace
     * @return this builder
     * @since 2.6.0
     */
    public RichText image(DocumentImageData imageData,
                          double width,
                          double height,
                          InlineImageAlignment alignment,
                          double baselineOffset,
                          DocumentLinkOptions linkOptions,
                          String altText) {
        runs.add(new InlineImageRun(
                imageData,
                width,
                height,
                alignment == null ? InlineImageAlignment.CENTER : alignment,
                baselineOffset,
                linkOptions == null ? null : new ExternalLinkTarget(linkOptions),
                altText));
        return this;
    }

    /**
     * Appends an inline image run that jumps to a named {@code anchor(...)}
     * elsewhere in the document, with default {@link InlineImageAlignment#CENTER}
     * alignment and zero offset.
     *
     * @param imageData image payload
     * @param width     target width in points
     * @param height    target height in points
     * @param anchor    target anchor name
     * @return this builder
     * @throws IllegalArgumentException if {@code anchor} is blank
     * @since 1.9.0
     */
    public RichText imageLinkTo(DocumentImageData imageData, double width, double height, String anchor) {
        return imageLinkTo(imageData, width, height, InlineImageAlignment.CENTER, 0.0, anchor);
    }

    /**
     * Appends a fully-specified inline image run that jumps to a named
     * {@code anchor(...)} elsewhere in the document.
     *
     * @param imageData      image payload
     * @param width          target width in points
     * @param height         target height in points
     * @param alignment      vertical alignment relative to surrounding text
     * @param baselineOffset extra vertical shift in points; positive moves up
     * @param anchor         target anchor name
     * @return this builder
     * @throws IllegalArgumentException if {@code anchor} is blank
     * @since 1.9.0
     */
    public RichText imageLinkTo(DocumentImageData imageData,
                                double width,
                                double height,
                                InlineImageAlignment alignment,
                                double baselineOffset,
                                String anchor) {
        return imageLinkTo(imageData, width, height, alignment, baselineOffset, anchor, null);
    }

    /**
     * Appends a fully-specified inline image run that jumps to a named
     * {@code anchor(...)} elsewhere in the document, with a text description
     * for readers that cannot see the image (alternative text).
     *
     * @param imageData      image payload
     * @param width          target width in points
     * @param height         target height in points
     * @param alignment      vertical alignment relative to surrounding text
     * @param baselineOffset extra vertical shift in points; positive moves up
     * @param anchor         target anchor name
     * @param altText        text description, or {@code null}/blank for none;
     *                       kept stripped of leading and trailing whitespace
     * @return this builder
     * @throws IllegalArgumentException if {@code anchor} is blank
     * @since 2.6.0
     */
    public RichText imageLinkTo(DocumentImageData imageData,
                                double width,
                                double height,
                                InlineImageAlignment alignment,
                                double baselineOffset,
                                String anchor,
                                String altText) {
        runs.add(new InlineImageRun(
                imageData,
                width,
                height,
                alignment == null ? InlineImageAlignment.CENTER : alignment,
                baselineOffset,
                new InternalLinkTarget(anchor),
                altText));
        return this;
    }

    /**
     * Appends an inline SVG-icon run sized to {@code size} points tall, with
     * default {@link InlineImageAlignment#CENTER} alignment and zero offset.
     *
     * <p>The icon is drawn as crisp vector layers on the text baseline, carrying
     * its own colours — so it renders independently of the active font's glyph
     * coverage. This is the inline path for vector colour emoji (e.g. Twemoji
     * SVG) and small vector marks. The icon keeps its aspect ratio: the width is
     * {@code size * icon.aspectRatio()}.</p>
     *
     * @param icon parsed vector icon; must not be {@code null}
     * @param size target height in points (the icon's vertical extent on the line)
     * @return this builder
     * @since 1.9.0
     */
    public RichText svgIcon(SvgIcon icon, double size) {
        return svgIcon(icon, size, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline SVG-icon run with explicit vertical alignment.
     *
     * @param icon      parsed vector icon; must not be {@code null}
     * @param size      target height in points
     * @param alignment vertical alignment relative to the surrounding text
     * @return this builder
     * @since 1.9.0
     */
    public RichText svgIcon(SvgIcon icon, double size, InlineImageAlignment alignment) {
        return svgIcon(icon, size, alignment, 0.0, null);
    }

    /**
     * Appends a fully-specified, optionally clickable inline SVG-icon run; the
     * link annotation covers the icon rectangle on supporting backends.
     *
     * @param icon           parsed vector icon; must not be {@code null}
     * @param size           target height in points
     * @param alignment      vertical alignment relative to the surrounding text
     * @param baselineOffset extra vertical shift in points; positive moves up
     * @param linkOptions    optional link metadata
     * @return this builder
     * @since 1.9.0
     */
    public RichText svgIcon(SvgIcon icon,
                            double size,
                            InlineImageAlignment alignment,
                            double baselineOffset,
                            DocumentLinkOptions linkOptions) {
        Objects.requireNonNull(icon, "icon");
        runs.add(new InlineSvgRun(
                icon,
                size * icon.aspectRatio(),
                size,
                alignment == null ? InlineImageAlignment.CENTER : alignment,
                baselineOffset,
                linkOptions));
        return this;
    }

    /**
     * Appends a colour emoji resolved from its GitHub-style shortcode (e.g.
     * {@code ":star:"}) as an inline vector glyph sized to {@code size} points
     * tall, with default {@link InlineImageAlignment#CENTER} alignment.
     *
     * <p>Resolution is lenient: when the shortcode is unknown, or no emoji set is
     * on the classpath (the {@code graph-compose-emoji} artifact), the literal
     * shortcode is appended as plain text — the way GitHub renders an
     * unrecognised {@code :code:}. Resolution uses {@link EmojiLibrary#getDefault()}.</p>
     *
     * @param shortcode emoji shortcode, with or without surrounding colons
     * @param size      target height in points
     * @return this builder
     * @since 1.9.0
     */
    public RichText emoji(String shortcode, double size) {
        return emoji(shortcode, size, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends a colour emoji (see {@link #emoji(String, double)}) with explicit
     * vertical alignment, baseline offset and optional link metadata.
     *
     * @param shortcode      emoji shortcode, with or without surrounding colons
     * @param size           target height in points
     * @param alignment      vertical alignment relative to the surrounding text
     * @param baselineOffset extra vertical shift in points; positive moves up
     * @param linkOptions    optional link metadata (ignored on the text fallback)
     * @return this builder
     * @since 1.9.0
     */
    public RichText emoji(String shortcode,
                          double size,
                          InlineImageAlignment alignment,
                          double baselineOffset,
                          DocumentLinkOptions linkOptions) {
        SvgIcon icon = EmojiLibrary.getDefault().find(shortcode).orElse(null);
        if (icon != null) {
            return svgIcon(icon, size, alignment, baselineOffset, linkOptions);
        }
        return plain(shortcode);
    }

    /**
     * Appends an inline filled circle ("dot") run — the building block for
     * skill rating dots, custom bullets and inline status indicators that
     * should not depend on font glyph coverage.
     *
     * @param diameter circle diameter in points
     * @param fill     fill color
     * @return this builder
     */
    public RichText dot(double diameter, DocumentColor fill) {
        return shape(ShapeOutline.circle(diameter), fill, null, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline circle run with an explicit fill and/or outline stroke
     * — for example a filled dot ({@code ●}) or an outlined one ({@code ○}).
     *
     * @param diameter circle diameter in points
     * @param fill     optional fill color
     * @param stroke   optional outline stroke
     * @return this builder
     */
    public RichText dot(double diameter, DocumentColor fill, DocumentStroke stroke) {
        return shape(ShapeOutline.circle(diameter), fill, stroke, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline ellipse run with default
     * {@link InlineImageAlignment#CENTER} alignment and zero offset.
     *
     * @param width  target width in points
     * @param height target height in points
     * @param fill   optional fill color
     * @param stroke optional outline stroke
     * @return this builder
     */
    public RichText ellipse(double width, double height, DocumentColor fill, DocumentStroke stroke) {
        return shape(new ShapeOutline.Ellipse(width, height), fill, stroke, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline diamond (rhombus) sized {@code size × size}.
     *
     * @param size figure width and height in points
     * @param fill fill color
     * @return this builder
     */
    public RichText diamond(double size, DocumentColor fill) {
        return shape(ShapeOutline.diamond(size, size), fill, null, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline upward-pointing triangle sized {@code size × size}.
     *
     * @param size figure width and height in points
     * @param fill fill color
     * @return this builder
     */
    public RichText triangle(double size, DocumentColor fill) {
        return shape(ShapeOutline.triangle(size, size), fill, null, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline five-pointed star sized {@code size × size}.
     *
     * @param size figure width and height in points
     * @param fill fill color
     * @return this builder
     */
    public RichText star(double size, DocumentColor fill) {
        return shape(ShapeOutline.star(size, size), fill, null, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline block arrow sized {@code size × size} pointing in
     * {@code direction} — a directional marker between text or a list bullet.
     *
     * @param size      figure width and height in points
     * @param direction the way the arrow points
     * @param fill      fill color
     * @return this builder
     */
    public RichText arrow(double size, ShapeOutline.Direction direction, DocumentColor fill) {
        return shape(ShapeOutline.arrow(size, size, direction), fill, null, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline arrow of the given {@link ShapeOutline.ArrowStyle} — the
     * swappable-design overload, so a caller (or a future "pick your arrow" UI)
     * can choose a block arrow, a triangular arrowhead, etc.
     *
     * @param size      figure width and height in points
     * @param direction the way the arrow points
     * @param style     the arrow design
     * @param fill      fill color
     * @return this builder
     * @since 1.7.0
     */
    public RichText arrow(double size,
                          ShapeOutline.Direction direction,
                          ShapeOutline.ArrowStyle style,
                          DocumentColor fill) {
        return shape(ShapeOutline.arrow(size, size, direction, style), fill, null,
                InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline chevron sized {@code size × size} pointing in
     * {@code direction} — a lighter directional separator for step lists.
     *
     * @param size      figure width and height in points
     * @param direction the way the chevron points
     * @param fill      fill color
     * @return this builder
     */
    public RichText chevron(double size, ShapeOutline.Direction direction, DocumentColor fill) {
        return shape(ShapeOutline.chevron(size, size, direction), fill, null, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends an inline shape of any {@link ShapeOutline} kind with a filled
     * interior, default {@link InlineImageAlignment#CENTER} alignment and zero
     * offset.
     *
     * @param outline figure geometry; supplies the run's size
     * @param fill    fill color
     * @return this builder
     */
    public RichText shape(ShapeOutline outline, DocumentColor fill) {
        return shape(outline, fill, null, InlineImageAlignment.CENTER, 0.0, null);
    }

    /**
     * Appends a fully-specified inline shape run of any {@link ShapeOutline}
     * kind. At least one of {@code fill} or {@code stroke} must be present.
     *
     * @param outline        figure geometry; supplies the run's size
     * @param fill           optional fill color
     * @param stroke         optional outline stroke
     * @param alignment      vertical alignment relative to surrounding text
     * @param baselineOffset extra vertical shift in points; positive moves up
     * @param linkOptions    optional inline link metadata
     * @return this builder
     */
    public RichText shape(ShapeOutline outline,
                          DocumentColor fill,
                          DocumentStroke stroke,
                          InlineImageAlignment alignment,
                          double baselineOffset,
                          DocumentLinkOptions linkOptions) {
        runs.add(new InlineShapeRun(
                outline,
                fill,
                stroke,
                alignment == null ? InlineImageAlignment.CENTER : alignment,
                baselineOffset,
                linkOptions));
        return this;
    }

    /**
     * Appends an inline filled shape that jumps to a named {@code anchor(...)}
     * elsewhere in the document, with default {@link InlineImageAlignment#CENTER}
     * alignment and zero offset.
     *
     * @param outline figure geometry; supplies the run's size
     * @param fill    fill color
     * @param anchor  target anchor name
     * @return this builder
     * @throws IllegalArgumentException if {@code anchor} is blank
     * @since 1.9.0
     */
    public RichText shapeLinkTo(ShapeOutline outline, DocumentColor fill, String anchor) {
        return shapeLinkTo(outline, fill, null, InlineImageAlignment.CENTER, 0.0, anchor);
    }

    /**
     * Appends a fully-specified inline shape that jumps to a named
     * {@code anchor(...)} elsewhere in the document. At least one of {@code fill}
     * or {@code stroke} must be present.
     *
     * @param outline        figure geometry; supplies the run's size
     * @param fill           optional fill color
     * @param stroke         optional outline stroke
     * @param alignment      vertical alignment relative to surrounding text
     * @param baselineOffset extra vertical shift in points; positive moves up
     * @param anchor         target anchor name
     * @return this builder
     * @throws IllegalArgumentException if {@code anchor} is blank
     * @since 1.9.0
     */
    public RichText shapeLinkTo(ShapeOutline outline,
                                DocumentColor fill,
                                DocumentStroke stroke,
                                InlineImageAlignment alignment,
                                double baselineOffset,
                                String anchor) {
        runs.add(new InlineShapeRun(
                List.of(new ShapeLayer(outline, fill, stroke)),
                alignment == null ? InlineImageAlignment.CENTER : alignment,
                baselineOffset,
                new InternalLinkTarget(anchor)));
        return this;
    }

    /**
     * Appends an inline <b>area sparkline</b> — a filled mini-chart silhouette
     * of the value run, rendered on the text baseline like any other inline
     * shape. The run's minimum maps to the bottom of the box, its maximum to
     * the top; pair it with {@link DocumentColor#withOpacity(double)} for a
     * softer fill.
     *
     * <pre>{@code rich.plain("Revenue ").sparkline(36, 9, accent, 65.2, 69.8, 74.1, 81.3, 88.2)}</pre>
     *
     * @param width  sparkline width in points
     * @param height sparkline height in points
     * @param fill   silhouette fill colour
     * @param values data run, at least two finite values
     * @return this builder
     * @since 1.8.0
     */
    public RichText sparkline(double width, double height, DocumentColor fill, double... values) {
        return shape(ShapeOutline.polygon(width, height,
                SparklineGeometry.areaPoints(values)), fill);
    }

    /**
     * Appends an inline <b>line sparkline</b> — the value run as a
     * constant-thickness stroked-looking band, without the filled area.
     *
     * @param width     sparkline width in points
     * @param height    sparkline height in points
     * @param thickness line thickness in points (must be smaller than {@code height})
     * @param color     line colour
     * @param values    data run, at least two finite values
     * @return this builder
     * @since 1.8.0
     */
    public RichText sparklineLine(double width, double height, double thickness,
                                  DocumentColor color, double... values) {
        if (thickness <= 0 || thickness >= height) {
            throw new IllegalArgumentException(
                    "sparkline thickness must be in (0, height): " + thickness);
        }
        return shape(ShapeOutline.polygon(width, height,
                SparklineGeometry.ribbonPoints(values, thickness / height)), color);
    }

    /**
     * Appends an inline checkbox — a rounded square frame with an optional
     * centred checkmark inside (the checked state), each in its own colour —
     * for todo / checklist markers between text.
     *
     * @param size       box width and height in points
     * @param checked    whether the checkmark is shown
     * @param boxColor   frame stroke color
     * @param checkColor checkmark fill color
     * @return this builder
     */
    public RichText checkbox(double size, boolean checked, DocumentColor boxColor, DocumentColor checkColor) {
        runs.add(InlineShapeRun.checkbox(size, checked, boxColor, checkColor));
        return this;
    }

    /**
     * Appends an inline checkbox using one colour for both the frame and the
     * checkmark.
     *
     * @param size    box width and height in points
     * @param checked whether the checkmark is shown
     * @param color   frame and checkmark color
     * @return this builder
     */
    public RichText checkbox(double size, boolean checked, DocumentColor color) {
        return checkbox(size, checked, color, color);
    }

    /**
     * Appends an inline checkbox whose checked-state tick uses the given
     * {@link ShapeOutline.CheckmarkStyle} — the "pick your tick" overload.
     *
     * @param size       box width and height in points
     * @param checked    whether the checkmark is shown
     * @param markStyle  design of the checked-state tick
     * @param boxColor   frame stroke color
     * @param checkColor checkmark fill color
     * @return this builder
     * @since 1.7.0
     */
    public RichText checkbox(double size,
                             boolean checked,
                             ShapeOutline.CheckmarkStyle markStyle,
                             DocumentColor boxColor,
                             DocumentColor checkColor) {
        runs.add(InlineShapeRun.checkbox(size, checked, markStyle, boxColor, checkColor));
        return this;
    }

    /**
     * Appends an inline checkbox whose checked-state mark is an arbitrary
     * {@link ShapeOutline} — the power-user overload. Size the mark to fit the
     * frame (≈ {@code 0.6 × size}); it is drawn centred in the box.
     *
     * @param size       box width and height in points
     * @param checked    whether the mark is shown
     * @param mark       checked-state mark geometry, already sized; must be non-null
     *                   when {@code checked} is {@code true}
     * @param boxColor   frame stroke color
     * @param checkColor mark fill color
     * @return this builder
     * @since 1.7.0
     */
    public RichText checkbox(double size,
                             boolean checked,
                             ShapeOutline mark,
                             DocumentColor boxColor,
                             DocumentColor checkColor) {
        runs.add(InlineShapeRun.checkbox(size, checked, mark, boxColor, checkColor));
        return this;
    }

    /**
     * Returns the accumulated runs as an immutable list.
     *
     * @return inline runs in source order
     */
    public List<InlineRun> runs() {
        return List.copyOf(runs);
    }

    /**
     * Returns the number of accumulated runs.
     *
     * @return run count
     */
    public int size() {
        return runs.size();
    }

    /**
     * Returns whether the builder has no runs yet.
     *
     * @return {@code true} when the builder is empty
     */
    public boolean isEmpty() {
        return runs.isEmpty();
    }

    private RichText decorated(String text, DocumentTextDecoration decoration) {
        return styled(text, DocumentTextStyle.builder().decoration(decoration).build());
    }

    private RichText styled(String text, DocumentTextStyle style) {
        return appendRun(text, style, null);
    }

    private RichText appendRun(String text, DocumentTextStyle style, DocumentLinkOptions link) {
        runs.add(new InlineTextRun(text == null ? "" : text, style, link));
        return this;
    }
}

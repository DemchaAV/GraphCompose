package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.backend.fixed.FixedLayoutBackend;
import com.demcha.compose.document.backend.fixed.FixedLayoutRenderContext;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.AnchorMarkerPayload;
import com.demcha.compose.document.layout.payloads.BarcodeFragmentPayload;
import com.demcha.compose.document.layout.payloads.BookmarkMarkerPayload;
import com.demcha.compose.document.layout.payloads.EllipseFragmentPayload;
import com.demcha.compose.document.layout.payloads.ImageFragmentPayload;
import com.demcha.compose.document.layout.payloads.LayoutAnchorPayload;
import com.demcha.compose.document.layout.payloads.LineFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphImageSpan;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.ParagraphShapeSpan;
import com.demcha.compose.document.layout.payloads.ParagraphSpan;
import com.demcha.compose.document.layout.payloads.ParagraphSvgSpan;
import com.demcha.compose.document.layout.payloads.ParagraphTextSpan;
import com.demcha.compose.document.layout.payloads.PathFragmentPayload;
import com.demcha.compose.document.layout.payloads.PolygonFragmentPayload;
import com.demcha.compose.document.layout.payloads.ShapeClipBeginPayload;
import com.demcha.compose.document.layout.payloads.ShapeClipEndPayload;
import com.demcha.compose.document.layout.payloads.ShapeFragmentPayload;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.layout.payloads.TransformBeginPayload;
import com.demcha.compose.document.layout.payloads.TransformEndPayload;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentOutputOptions;
import com.demcha.compose.document.style.ShapeOutline;
import com.demcha.compose.document.svg.SvgIcon;
import com.demcha.compose.document.templates.core.identity.SvgGlyph;
import com.demcha.compose.engine.components.content.ImageData;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The texts and the pictures of a drawn document, read from its layout and from the headers and footers it
 * is drawn with. Nothing is written: this is a backend that reads what another would draw.
 *
 * <p>A text is a paragraph, a table's cell or a part of a page's header or footer. In a header or a footer the
 * places of the page's number and of the number of pages stand as {@code {page}} and {@code {pages}}.</p>
 *
 * <p>A picture is an image, a drawing made of paths, a barcode, a polygon, or a disc with nothing in it. An
 * image or a drawing is called by the file of the templates' resources it is drawn from: by the file in the
 * preset's own folder where there is one, for many presets package the same drawing. An image from no such
 * file is called {@code image}, a drawing {@code drawn} and the name of its place in the layout.</p>
 *
 * <p>Not among the pictures: rules, panels and other rectangles, bars, a disc with a text or a picture
 * in it, which is a ground, and a disc or a rectangle set among the words or less than {@value #A_DOT} points
 * wide, which is a bullet, a rating or a mark on a line.</p>
 *
 * @param texts    the texts, in the order they are drawn
 * @param pictures what the pictures are called, in the order they are drawn
 */
record PageContent(List<String> texts, List<String> pictures) {

    private static final Path RESOURCES = Path.of("..", "templates", "src", "main", "resources", "templates");
    /** The widest disc that is a bullet or a mark on a line. */
    private static final double A_DOT = 10;
    /** Rules, panels and bars, and what is not drawn at all. */
    private static final Set<Class<?>> NEITHER_TEXT_NOR_PICTURE = Set.of(LineFragmentPayload.class, ShapeFragmentPayload.class,
            LayoutAnchorPayload.class, AnchorMarkerPayload.class, BookmarkMarkerPayload.class, ShapeClipBeginPayload.class,
            ShapeClipEndPayload.class, TransformBeginPayload.class, TransformEndPayload.class);

    /** Reads the content of a document of this preset. */
    static FixedLayoutBackend<PageContent> reader(String preset) {
        return new FixedLayoutBackend<>() {
            @Override
            public String name() {
                return "page-content";
            }

            @Override
            public PageContent render(LayoutGraph layout, FixedLayoutRenderContext context) {
                return render(layout, context, DocumentOutputOptions.EMPTY);
            }

            @Override
            public PageContent render(LayoutGraph layout, FixedLayoutRenderContext context, DocumentOutputOptions options) {
                return new Reading(preset).of(layout, options);
            }
        };
    }

    /** A disc, or a thing that may stand in one, by its middle. */
    private record Spot(int page, double x, double y, double width) {

        static Spot of(PlacedFragment fragment) {
            return new Spot(fragment.pageIndex(), fragment.x() + fragment.width() / 2,
                    fragment.y() + fragment.height() / 2, Math.min(fragment.width(), fragment.height()));
        }

        boolean holds(Spot other) {
            return page == other.page && Math.hypot(x - other.x, y - other.y) < width / 2;
        }
    }

    private static final class Reading {

        private final String folder;
        private final List<String> texts = new ArrayList<>();
        private final List<String> pictures = new ArrayList<>();
        private final List<Spot> discs = new ArrayList<>();
        private final List<Spot> others = new ArrayList<>();
        private final List<Object> paths = new ArrayList<>();
        private String pathsOf;

        Reading(String preset) {
            folder = "/" + preset.replaceAll("(Letter|Invoice|Proposal|Rota)$", "").replaceAll("(?<!^)(?=[A-Z])", "-")
                    .toLowerCase(Locale.ROOT) + "/";
        }

        PageContent of(LayoutGraph layout, DocumentOutputOptions options) {
            if (options.watermark() != null) {
                throw new IllegalStateException("a watermark, which PageContent does not read");
            }
            layout.fragments().forEach(this::read);
            endOfPaths();
            for (Spot disc : discs) {
                if (others.stream().noneMatch(disc::holds)) {
                    pictures.add("empty disc");
                }
            }
            for (DocumentHeaderFooter zone : options.headersAndFooters()) {
                Stream.of(zone.getLeftText(), zone.getCenterText(), zone.getRightText()).forEach(this::text);
            }
            return new PageContent(List.copyOf(texts), List.copyOf(pictures));
        }

        private void read(PlacedFragment fragment) {
            Object payload = fragment.payload();
            String parent = fragment.path().replaceFirst("/[^/]*$", "");
            // The layers of a drawing are paths that follow each other under one node.
            if (!(payload instanceof PathFragmentPayload) || !parent.equals(pathsOf)) {
                endOfPaths();
            }
            if (payload instanceof PathFragmentPayload path) {
                paths.add(path.segments());
                pathsOf = parent;
                others.add(Spot.of(fragment));
            } else if (payload instanceof TableRowFragmentPayload row) {
                for (TableResolvedCell cell : row.cells()) {
                    text(String.join(" ", cell.lines()));
                }
            } else if (payload instanceof ParagraphFragmentPayload paragraph) {
                read(paragraph, fragment);
            } else if (payload instanceof ImageFragmentPayload image) {
                picture(Resources.of(image.imageData()), "image", fragment);
            } else if (payload instanceof BarcodeFragmentPayload) {
                picture(Set.of(), "barcode", fragment);
            } else if (payload instanceof PolygonFragmentPayload) {
                picture(Set.of(), "drawn " + name(fragment.path()), fragment);
            } else if (payload instanceof EllipseFragmentPayload) {
                if (Spot.of(fragment).width() > A_DOT) {
                    discs.add(Spot.of(fragment));
                }
            } else if (!NEITHER_TEXT_NOR_PICTURE.contains(payload.getClass())) {
                throw new IllegalStateException(fragment.path() + " is a " + payload.getClass().getSimpleName()
                        + ", which PageContent does not read: say there whether it is a text, a picture or neither");
            }
        }

        private void read(ParagraphFragmentPayload paragraph, PlacedFragment fragment) {
            List<String> lines = new ArrayList<>();
            for (ParagraphLine line : paragraph.lines()) {
                StringBuilder words = new StringBuilder();
                for (ParagraphSpan span : line.spansInVisualOrder()) {
                    if (span instanceof ParagraphTextSpan text) {
                        words.append(text.text());
                    } else if (span instanceof ParagraphImageSpan image) {
                        picture(Resources.of(image.imageData()), "image", fragment);
                    } else if (span instanceof ParagraphSvgSpan drawing) {
                        picture(Resources.of(drawing.layers().stream().map(layer -> (Object) layer.segments()).toList()),
                                "drawn " + name(fragment.path()), fragment);
                    } else if (span instanceof ParagraphShapeSpan shape) {
                        shape(shape, fragment);
                    } else {
                        throw new IllegalStateException(fragment.path() + " has a " + span.getClass().getSimpleName()
                                + " among its words, which PageContent does not read");
                    }
                }
                lines.add(words.toString());
            }
            text(String.join(" ", lines));
            if (lines.stream().anyMatch(line -> !line.isBlank())) {
                others.add(Spot.of(fragment));
            }
        }

        /** A disc and a rectangle among the words are bullets and ratings; any other outline is a drawing. */
        private void shape(ParagraphShapeSpan shape, PlacedFragment fragment) {
            List<ShapeOutline> outlines = shape.layers().stream().map(layer -> layer.outline()).toList();
            if (outlines.stream().allMatch(outline -> outline instanceof ShapeOutline.Ellipse
                    || outline instanceof ShapeOutline.Rectangle)) {
                return;
            }
            picture(Resources.of(outlines.stream().map(outline -> outline instanceof ShapeOutline.Path path
                    ? (Object) path.segments() : outline).toList()), "drawn " + name(fragment.path()), fragment);
        }

        private void endOfPaths() {
            if (pathsOf != null) {
                pictures.add(called(Resources.of(paths), "drawn " + name(pathsOf)));
                paths.clear();
                pathsOf = null;
            }
        }

        private void picture(Set<String> files, String other, PlacedFragment fragment) {
            pictures.add(called(files, other));
            others.add(Spot.of(fragment));
        }

        /** The file's name, of several that are drawn alike the preset's own. */
        private String called(Set<String> files, String other) {
            Set<String> own = files.stream().filter(file -> file.contains(folder))
                    .map(file -> file.substring(file.lastIndexOf('/') + 1)).collect(Collectors.toCollection(TreeSet::new));
            return files.isEmpty() ? other : own.isEmpty() ? files.iterator().next() : String.join(" or ", own);
        }

        private void text(String words) {
            if (words != null && !words.isBlank()) {
                texts.add(words.replaceAll("[\\s\\u00A0\\u202F]+", " ").strip());
            }
        }

        /** The last name of a path in the layout, without its place among its neighbours. */
        private static String name(String path) {
            return path.substring(path.lastIndexOf('/') + 1).replaceAll("\\[\\d+]$", "").replaceAll("\\d+$", "");
        }
    }

    /** The pictures the templates package, by what is drawn of them. Without their folder nothing is read: it throws. */
    private static final class Resources {

        private static final Map<Object, Set<String>> FILES = new HashMap<>();

        static {
            try (Stream<Path> files = Files.walk(RESOURCES)) {
                for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                    String name = "/" + RESOURCES.relativize(file).toString().replace('\\', '/');
                    if (name.endsWith(".svg")) {
                        // A preset draws the file in its own colours, or its outline in one.
                        add(SvgIcon.parse(Files.readString(file)).layers().stream()
                                .map(layer -> (Object) layer.geometry().segments()).toList(), name);
                        add(List.of(((ShapeOutline.Path) SvgGlyph.fromFile(file).outline(1)).segments()), name);
                    } else {
                        add(ImageData.create(Files.readAllBytes(file)).getFingerprint(), name);
                    }
                }
            } catch (IOException broken) {
                throw new UncheckedIOException(broken);
            }
        }

        private static void add(Object drawing, String file) {
            FILES.computeIfAbsent(drawing, none -> new TreeSet<>()).add(file);
        }

        static Set<String> of(ImageData image) {
            return FILES.getOrDefault(image.getFingerprint(), Set.of());
        }

        static Set<String> of(List<Object> layers) {
            return FILES.getOrDefault(List.copyOf(layers), Set.of());
        }
    }
}

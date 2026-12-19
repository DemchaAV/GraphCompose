package com.demcha.examples.support;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNull;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

/**
 * What a rendered document can be compared by, once the machine is left out of it.
 *
 * <p>Two renders of an unchanged document are not the same file. A PDF carries a clock-seeded
 * {@code /ID}, and by default names the engine version that wrote it as its producer; an OOXML
 * package carries a zip timestamp on every entry and a creation stamp in its properties; POI ends
 * each XML declaration with the platform's line separator. None of that is the document, and a
 * comparison that reads it reports a change on every run, or on every release.</p>
 *
 * <p>Everything this drops was measured on this repository's own catalogue rather than assumed,
 * by rendering it on Windows and on the Linux runner at the same version: of 104 documents, 99
 * came out byte-identical under the reduction below. The five that did not are accounted for by
 * {@link #UNSTABLE_PARTS} and {@link #UNSTABLE_SHAPES} or are decks the repository does not
 * commit. So the comparison stays exact: no tolerance, no sampling, and every exemption names the
 * one thing it covers and the two renders it covers it between — never a rule applied to
 * everything of that kind.</p>
 */
public final class AssetContent {

    private AssetContent() {
    }

    /**
     * The parts a machine is allowed to disagree about, and the renders it may disagree between.
     *
     * <p>One entry, and it earns itself: the showcase deck embeds an image of a text watermark,
     * and the same glyphs in the same places came out with different antialiasing coverage along
     * their edges on the two machines. Averaging it away is not available — 4-pixel blocks still
     * differ by 138 of 255.</p>
     *
     * <p>What is exempted is not the part but the pair of renders. Each value is the pixel digest
     * of one machine's version of that part; those two collapse to one token, and anything else —
     * a different watermark, a swapped logo, an empty image of the same size — keeps its own
     * digest and fails the comparison. Adding a key here without its digests would exempt the
     * part itself, which is the hole this shape exists to close.</p>
     */
    public static final Map<String, Set<String>> UNSTABLE_PARTS = Map.of(
            "master-showcase.pptx!ppt/media/image1.png",
            Set.of("1f629c6a16dd2d5c18ead1594788ce04e0341360f57af68421b428d56cfb03a8",
                    "9b4a3b3d0dcae564393372bccb71430b0367b6c189e36bfff664a4a67f515225"));

    /**
     * The shapes a machine is allowed to disagree about, as {@code document!part!shape}.
     *
     * <p>Three, all in one deck: the box a freeform declares, and the origin its points are
     * measured from, came out differently on the two machines — in the twin-output page's PDF,
     * DOCX and PPT icons, each with its extent and, for one, its origin off by up to 715 EMU,
     * while every point landed on the same place on the slide to the unit. Comparing the committed
     * decks shape by shape against a Linux render found these three and nothing else.</p>
     *
     * <p>Like {@link #UNSTABLE_PARTS}, the value is the digest of each machine's version, so the
     * exemption is for the pair of renders rather than for the shape: change either one and it
     * stops being absorbed. Every other shape in every deck is compared as it was written,
     * including the box — which is not decoration, but the centre a {@code rot} turns a shape
     * around and the axis a {@code flipH} mirrors it in.</p>
     */
    public static final Map<String, Set<String>> UNSTABLE_SHAPES = Map.of(
            "twin-output.pptx!ppt/slides/slide1.xml!Freeform 47",
            Set.of("713cc3b9bbaca7871df2aba70d41690134b43ea41d18d152180a4a2946166ccb",
                    "680df63bb82e2e50a305729f60189098e3d67b0503b5a253aa10fa4ad9bfd130"),
            "twin-output.pptx!ppt/slides/slide1.xml!Freeform 54",
            Set.of("f0912be2a637d6e6a32c02452968a1f77b9910b553477db4612ee3890e31e308",
                    "04ab552b7e4b3a30150614dcdf63d62fde5a3a5b11efd466a975c2a54e55fc4e"),
            "twin-output.pptx!ppt/slides/slide1.xml!Freeform 64",
            Set.of("b8d0b690aa320d9d7f054d341ee7c312aab1db2fb9564ef6c85996dfce3d091c",
                    "6348e2cf4cfc5789ff21621143da881897777905b83aa161fc1d2eab72127b44"));

    /** Extensions this can reduce; anything else is compared as the bytes it is. */
    private static final Set<String> PACKAGES = Set.of(".pptx", ".docx");

    /**
     * The producer the engine names by default: {@code "GraphCompose"} alone, or followed by the
     * version that rendered the document, as the engine writes it.
     *
     * <p>It is the one entry of a PDF's information dictionary this drops, and only with this
     * value. A committed preview is rendered at a release and compared against a render at the
     * next snapshot, so a versioned producer would differ on every preview after every release
     * without anything in the document having moved; before the default was versioned it was
     * written only beside metadata, so most previews carry none at all. Any other producer —
     * {@code "GraphCompose Examples"}, {@code "GraphCompose (PDFBox 3.0)"} — is something an
     * author wrote, and still counts. An example that states the bare {@code "GraphCompose"} for
     * itself cannot be told from the default, and is dropped with it.</p>
     */
    static final Pattern DEFAULT_PRODUCER =
            Pattern.compile("GraphCompose(?: \\d+\\.\\d+\\.\\d+(?:-[0-9A-Za-z.-]+)?)?");

    /**
     * The one element in a package's properties that records when it was written.
     *
     * <p>Named rather than matched by shape: a pattern for "any ISO instant under
     * {@code docProps}" would also drop a date somebody meant, and a document whose custom
     * property is a date has every right to be compared by it.</p>
     */
    private static final Pattern CREATION_STAMP =
            Pattern.compile("(<dcterms:created[^>]*>)[^<]*(</dcterms:created>)");

    /**
     * A stable identity for a rendered document.
     *
     * <p>Two documents with the same digest are the same document; two with different digests
     * differ in something an author wrote. The name matters — it selects the reduction, and for
     * a package it also selects any {@link #UNSTABLE_PARTS} entry — so pass the name the file is
     * committed under, not a temporary one.</p>
     *
     * @param document the file to read
     * @return a hex SHA-256 over the document's content
     * @throws IOException if the file cannot be read
     */
    public static String digestOf(Path document) throws IOException {
        String name = document.getFileName().toString();
        byte[] bytes = Files.readAllBytes(document);
        if (PACKAGES.stream().anyMatch(name::endsWith)) {
            return digest(packageParts(name, bytes));
        }
        if (name.endsWith(".pdf")) {
            return digest(Map.of(name, pdf(bytes)));
        }
        return digest(Map.of(name, bytes));
    }

    /** The zip's parts, each reduced, with the entry order and timestamps dropped. */
    private static Map<String, byte[]> packageParts(String document, byte[] bytes)
            throws IOException {
        Map<String, byte[]> parts = new TreeMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.isDirectory()) {
                    parts.put(entry.getName(),
                            part(document, entry.getName(), zip.readAllBytes()));
                }
            }
        }
        return parts;
    }

    /**
     * Reduces one part of a package to what the document decides.
     *
     * <p>Three differences were measured between a package written on Windows and the same
     * package written on the runner, none of them a change to the document: the platform's line
     * separator after each XML declaration, the creation stamp in {@code docProps}, and two
     * freeform shapes in one deck. The first two are dropped wherever they appear; the third is
     * dropped only for those two shapes — see {@link #UNSTABLE_SHAPES}.</p>
     */
    static byte[] part(String document, String name, byte[] content) throws IOException {
        if (name.startsWith("ppt/media/") || name.startsWith("word/media/")) {
            return raster(document + "!" + name, content);
        }
        if (!name.endsWith(".xml") && !name.endsWith(".rels")) {
            return content;
        }
        String text = new String(content, StandardCharsets.UTF_8).replace("\r\n", "\n");
        if (name.equals("docProps/core.xml")) {
            text = CREATION_STAMP.matcher(text).replaceAll("$1$2");
        }
        return knownShapesCollapsed(document + "!" + name, text)
                .getBytes(StandardCharsets.UTF_8);
    }

    /**
     * A raster part read by its pixels, unless it is one of a pair a machine writes differently.
     *
     * <p>An exempted part is not waved through: its pixels still decide, and only the two renders
     * written down in {@link #UNSTABLE_PARTS} collapse onto one token. Anything else keeps the
     * digest of what it actually is, so an image swapped for another of the same size differs
     * from both the token and the other machine's render.</p>
     */
    private static byte[] raster(String key, byte[] content) throws IOException {
        String pixels = pixelDigest(content);
        if (pixels == null) {
            return content;
        }
        if (UNSTABLE_PARTS.getOrDefault(key, Set.of()).contains(pixels)) {
            return ("a known render of " + key).getBytes(StandardCharsets.UTF_8);
        }
        return pixels.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * A PDF reduced to what the document decides: its objects as PDFBox reads them, without the
     * {@code /ID} the clock seeded or the engine's {@link #DEFAULT_PRODUCER default producer}.
     *
     * <p>The producer cannot be cut out of the bytes the way the {@code /ID} could. PDFBox puts
     * the information dictionary in a compressed object stream, where no pattern reaches it, and
     * a dictionary that is there or not moves the number of every object written after it. So
     * the document is read instead, from the two places a reader starts — the catalogue and the
     * information dictionary — and written out object by object in the order they are reached,
     * each numbered by that order rather than by the file. Everything they reach is read: every
     * page, font and image, each stream by its encoded bytes, each dictionary entry by name and
     * value. So is the PDF version, and whether there is an {@code /ID}, though not which.</p>
     *
     * <p>What this does not see is how the file writes those objects down: their numbers and
     * order, the order of a dictionary's entries, which objects are direct or sit in object
     * streams, how a string or a name is escaped, the cross-reference table, anything after the
     * end-of-file marker, and an object nothing reaches from either place. Files that differ only
     * there hold the same document. The file still has to be sound: it is parsed strictly, so a
     * cross-reference that points nowhere or a missing end-of-file marker is an error here, not
     * something PDFBox repairs unsaid.</p>
     *
     * <p>An encrypted PDF is compared as the bytes it is. Its permissions are in neither place, so
     * reading it would drop them unsaid, and one with a user password cannot be read at all.</p>
     *
     * <p>The producer is dropped only when it is the default, and an information dictionary
     * that leaves empty is dropped with it: a render without metadata had none before the default
     * was written. Every other entry is read as it stands.</p>
     *
     * @param content a PDF's bytes
     * @return the document's objects in reading order, without the clock-seeded identifier or the
     *         default producer; {@code content} itself when it is encrypted
     * @throws IOException if the file is not a sound PDF
     */
    static byte[] pdf(byte[] content) throws IOException {
        try (PDDocument document = new PDFParser(new RandomAccessReadBuffer(content)).parse(false)) {
            if (document.isEncrypted()) {
                return content;
            }
            COSDictionary trailer = document.getDocument().getTrailer();
            PdfObjects objects = new PdfObjects();
            objects.text("%PDF-" + document.getDocument().getVersion() + " /Root ");
            objects.write(trailer.getItem(COSName.ROOT));
            COSDictionary info = withoutDefaultProducer(trailer.getCOSDictionary(COSName.INFO));
            if (info != null) {
                objects.text(" /Info ");
                objects.write(info);
            }
            if (trailer.containsKey(COSName.ID)) {
                objects.text(" /ID");
            }
            return objects.bytes();
        } catch (InvalidPasswordException locked) {
            return content;
        }
    }

    /** The information dictionary less the default producer, or {@code null} if that empties it. */
    private static COSDictionary withoutDefaultProducer(COSDictionary info) {
        if (info == null) {
            return null;
        }
        String producer = info.getString(COSName.PRODUCER);
        if (producer == null || !DEFAULT_PRODUCER.matcher(producer).matches()) {
            return info;
        }
        info.removeItem(COSName.PRODUCER);
        return info.size() == 0 ? null : info;
    }

    /**
     * Writes PDF objects out by what they hold, numbering each container by when it is reached.
     *
     * <p>A dictionary or array reached a second time — a page's {@code /Parent}, a font two pages
     * share — is written as the number it was given the first time, which is also what keeps a
     * cycle from recursing.</p>
     */
    private static final class PdfObjects {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final Map<COSBase, Integer> reached = new IdentityHashMap<>();

        void write(COSBase base) throws IOException {
            COSBase value = base instanceof COSObject reference ? reference.getObject() : base;
            if (value == null || value instanceof COSNull) {
                text("null ");
                return;
            }
            if (value instanceof COSDictionary || value instanceof COSArray) {
                Integer number = reached.get(value);
                if (number != null) {
                    text("@" + number + " ");
                    return;
                }
                reached.put(value, reached.size());
            }
            if (value instanceof COSStream stream) {
                dictionary(stream);
                try (InputStream encoded = stream.createRawInputStream()) {
                    bytes("stream", encoded.readAllBytes());
                }
            } else if (value instanceof COSDictionary dictionary) {
                dictionary(dictionary);
            } else if (value instanceof COSArray array) {
                text("[ ");
                for (int i = 0; i < array.size(); i++) {
                    write(array.get(i));
                }
                text("] ");
            } else if (value instanceof COSString string) {
                bytes("string", string.getBytes());
            } else if (value instanceof COSName name) {
                name(name);
            } else {
                text(value + " ");
            }
        }

        private void dictionary(COSDictionary dictionary) throws IOException {
            List<COSName> keys = new ArrayList<>(dictionary.keySet());
            keys.sort(Comparator.comparing(COSName::getName));
            text("<< ");
            for (COSName key : keys) {
                name(key);
                write(dictionary.getItem(key));
            }
            text(">> ");
        }

        private void name(COSName name) {
            bytes("/", name.getName().getBytes(StandardCharsets.UTF_8));
        }

        /** Raw bytes, length-prefixed so they cannot run into what follows. */
        private void bytes(String kind, byte[] content) {
            text(kind + " " + content.length + ":");
            out.writeBytes(content);
            text(" ");
        }

        void text(String text) {
            out.writeBytes(text.getBytes(StandardCharsets.UTF_8));
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }

    /**
     * A digest of an image's size and pixels in one colour model, or {@code null} if it is vector.
     *
     * <p>{@code getRGB} converts whatever the decoder produced into sRGB, so an image is compared
     * by what it looks like rather than by how it was stored. The pixels are read a row at a time
     * and folded into the digest rather than buffered: an embedded screenshot runs to megapixels,
     * and holding two of those as byte arrays to compare them is a waste of a test's heap.</p>
     *
     * @param content the bytes of the part
     * @return a hex SHA-256 over the image, or {@code null} when nothing decodes it
     * @throws IOException if the bytes cannot be read
     */
    public static String pixelDigest(byte[] content) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(content));
        if (image == null) {
            return null;
        }
        int width = image.getWidth();
        int height = image.getHeight();
        ByteBuffer row = ByteBuffer.allocate(4 * width);
        MessageDigest digest = sha256();
        digest.update("%dx%d".formatted(width, height).getBytes(StandardCharsets.UTF_8));
        int[] pixels = new int[width];
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, pixels, 0, width);
            row.clear();
            for (int argb : pixels) {
                row.putInt(argb);
            }
            digest.update(row.array());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static final Pattern SHAPE = Pattern.compile("<p:sp>.*?</p:sp>", Pattern.DOTALL);
    private static final Pattern SHAPE_NAME = Pattern.compile("<p:cNvPr name=\"([^\"]+)\"");

    /**
     * Replaces the shapes named in {@link #UNSTABLE_SHAPES} with a token, and nothing else.
     *
     * <p>An earlier version of this rewrote every freeform: it read the path in slide
     * coordinates and dropped the box those coordinates were measured against. That absorbed the
     * measured difference and a good deal more — the box a shape declares is also the centre a
     * {@code rot} turns it around and the axis a {@code flipH} mirrors it in, and five of the six
     * committed decks carry one or the other. Two shapes drawn around different centres would
     * have compared equal while PowerPoint drew them differently.</p>
     *
     * <p>What was actually measured is two shapes in one deck, so two shapes in one deck are what
     * is exempted — by the digest of each machine's version of them, the way an unstable image
     * is. Every other shape is compared as it was written.</p>
     */
    static String knownShapesCollapsed(String part, String xml) {
        if (UNSTABLE_SHAPES.keySet().stream().noneMatch(key -> key.startsWith(part + "!"))) {
            return xml;
        }
        Matcher shapes = SHAPE.matcher(xml);
        StringBuilder out = new StringBuilder();
        while (shapes.find()) {
            shapes.appendReplacement(out, Matcher.quoteReplacement(collapse(part, shapes.group())));
        }
        shapes.appendTail(out);
        return out.toString();
    }

    private static String collapse(String part, String shape) {
        Matcher name = SHAPE_NAME.matcher(shape);
        if (!name.find()) {
            return shape;
        }
        String key = part + "!" + name.group(1);
        String digest = HexFormat.of().formatHex(
                sha256().digest(shape.getBytes(StandardCharsets.UTF_8)));
        return UNSTABLE_SHAPES.getOrDefault(key, Set.of()).contains(digest)
                ? "<a known render of " + key + "/>"
                : shape;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required of every JVM", impossible);
        }
    }

    private static String digest(Map<String, byte[]> parts) {
        MessageDigest digest = sha256();
        new TreeMap<>(parts).forEach((name, content) -> {
            digest.update(name.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(content);
            digest.update((byte) 0);
        });
        return HexFormat.of().formatHex(digest.digest());
    }
}

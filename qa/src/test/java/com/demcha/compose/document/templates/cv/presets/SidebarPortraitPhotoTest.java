package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ImageFragmentPayload;
import com.demcha.compose.document.layout.payloads.PathFragmentPayload;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The photograph of the {@link SidebarPortrait} CV: the author's own in the circle, and the drawn face only where
 * the author gave none.
 *
 * <p>The photograph of these tests has four coloured quarters, a black disc half as wide as its short side in the
 * middle, and magenta on what is left over at the ends of its long side. In its own proportions and cut about its
 * centre it shows the black disc round, the quarters around it and no magenta.</p>
 */
class SidebarPortraitPhotoTest {

    private static final double DIAMETER = 98;
    private static final int DPI = 144;
    private static final double PIXELS_PER_POINT = DPI / 72.0;
    private static final String PHOTO_BLOCK = "/CvV2SidebarPortraitPhoto[0]";

    private static final int SHORT_SIDE = 400;
    private static final Color TOP_LEFT = new Color(200, 30, 30);
    private static final Color TOP_RIGHT = new Color(30, 160, 60);
    private static final Color BOTTOM_LEFT = new Color(40, 70, 200);
    private static final Color BOTTOM_RIGHT = new Color(230, 190, 30);
    private static final Color MIDDLE = Color.BLACK;
    private static final Color ENDS = Color.MAGENTA;
    /** The green ground of the drawn face. */
    private static final Color FACE_GROUND = new Color(0x4b, 0xc1, 0x90);

    @ParameterizedTest(name = "{0} x {1}")
    @CsvSource({"600, 400", "400, 600"})
    void thePhotographFillsTheCircleInItsOwnProportions(int width, int height) throws Exception {
        Drawn drawn = draw(withPhoto(width, height));
        double radius = DIAMETER / 2 * PIXELS_PER_POINT;
        double middle = radius / 2;

        List<String> wrong = new ArrayList<>();
        int read = 0;
        for (int y = 0; y < drawn.page().getHeight(); y++) {
            for (int x = 0; x < drawn.page().getWidth(); x++) {
                double right = x + 0.5 - drawn.centreX();
                double down = y + 0.5 - drawn.centreY();
                double away = Math.hypot(right, down);
                // The pixels on an edge are a mix of its two sides.
                boolean onAnEdge = Math.abs(away - middle) < 3
                        || away > middle && Math.min(Math.abs(right), Math.abs(down)) < 3;
                if (away > radius - 1.5 || onAnEdge) {
                    continue;
                }
                Color expected = away < middle ? MIDDLE
                        : down < 0 ? (right < 0 ? TOP_LEFT : TOP_RIGHT)
                        : (right < 0 ? BOTTOM_LEFT : BOTTOM_RIGHT);
                Color found = new Color(drawn.page().getRGB(x, y));
                read++;
                if (!near(found, expected)) {
                    wrong.add("%.0f right and %.0f down of the centre: %s, not %s".formatted(right, down, found, expected));
                }
            }
        }

        assertThat(read).as("pixels read inside the circle").isGreaterThan(20_000);
        assertThat(wrong.stream().limit(5)).as("%d of %d pixels inside the circle do not show the photograph as it is; "
                + "the first of them", wrong.size(), read).isEmpty();
    }

    @ParameterizedTest(name = "{0} x {1}")
    @CsvSource({"600, 400", "400, 600"})
    void nothingOutsideTheCircleChangesWithAPhotograph(int width, int height) throws Exception {
        Drawn without = draw(CvPresetFixtures.canonicalDocument());
        Drawn with = draw(withPhoto(width, height));

        assertThat(with.portrait().placementX()).isCloseTo(without.portrait().placementX(), within(0.01));
        assertThat(with.portrait().placementY()).isCloseTo(without.portrait().placementY(), within(0.01));
        assertThat(with.portrait().placementWidth()).isCloseTo(DIAMETER, within(0.01));
        assertThat(with.portrait().placementHeight()).isCloseTo(DIAMETER, within(0.01));
        assertThat(placesBesideThePhoto(with)).isEqualTo(placesBesideThePhoto(without));

        double radius = DIAMETER / 2 * PIXELS_PER_POINT;
        List<String> changed = new ArrayList<>();
        for (int y = 0; y < with.page().getHeight(); y++) {
            for (int x = 0; x < with.page().getWidth(); x++) {
                double away = Math.hypot(x + 0.5 - with.centreX(), y + 0.5 - with.centreY());
                if (away > radius + 1.5 && with.page().getRGB(x, y) != without.page().getRGB(x, y)) {
                    changed.add("%d, %d: %s".formatted(x, y, new Color(with.page().getRGB(x, y))));
                }
            }
        }
        assertThat(changed.stream().limit(5)).as("%d pixels outside the circle changed; the first of them", changed.size())
                .isEmpty();
    }

    @Test
    void theDrawnFaceIsNotUnderThePhotograph() throws Exception {
        List<Object> payloads = photoBlock(draw(withPhoto(600, 400)));

        assertThat(payloads).as("the photograph").filteredOn(ImageFragmentPayload.class::isInstance).hasSize(1);
        assertThat(payloads).as("paths of the drawn face").noneMatch(PathFragmentPayload.class::isInstance);
    }

    @Test
    void withoutAPhotographTheDrawnFaceStandsThere() throws Exception {
        Drawn drawn = draw(CvPresetFixtures.canonicalDocument());

        assertThat(photoBlock(drawn)).as("paths of the drawn face").anyMatch(PathFragmentPayload.class::isInstance);
        assertThat(drawn.fragments()).as("images on the page")
                .noneMatch(fragment -> fragment.payload() instanceof ImageFragmentPayload);
        int leftOfTheFace = (int) (drawn.centreX() - 41 * PIXELS_PER_POINT);
        assertThat(new Color(drawn.page().getRGB(leftOfTheFace, (int) drawn.centreY()))).as("the ground of the drawn face")
                .matches(found -> near(found, FACE_GROUND));
    }

    /**
     * A drawn page.
     *
     * @param page      its pixels
     * @param fragments what is drawn on it
     * @param portrait  the photograph's disc, or the drawing of the face
     */
    private record Drawn(BufferedImage page, List<PlacedFragment> fragments, PlacedNode portrait) {

        double centreX() {
            return (portrait.placementX() + DIAMETER / 2) * PIXELS_PER_POINT;
        }

        double centreY() {
            return (DocumentPageSize.A4.height() - portrait.placementY() - DIAMETER / 2) * PIXELS_PER_POINT;
        }
    }

    private static Drawn draw(CvDocument cv) throws Exception {
        float margin = (float) SidebarPortrait.RECOMMENDED_MARGIN;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(DocumentPageSize.A4)
                .margin(margin, margin, margin, margin)
                .create()) {
            SidebarPortrait.create().compose(session, cv);
            PlacedNode portrait = session.layoutGraph().nodes().stream()
                    .filter(node -> node.parentPath() != null && node.parentPath().endsWith(PHOTO_BLOCK))
                    .findFirst().orElseThrow();
            return new Drawn(session.toImage(0, DPI), session.layoutGraph().fragments(), portrait);
        }
    }

    private static List<Object> photoBlock(Drawn drawn) {
        return drawn.fragments().stream().filter(fragment -> fragment.path().contains(PHOTO_BLOCK))
                .map(PlacedFragment::payload).toList();
    }

    /** Where everything but the photograph or the face is drawn, in the order it is drawn. */
    private static List<String> placesBesideThePhoto(Drawn drawn) {
        return drawn.fragments().stream().filter(fragment -> !fragment.path().contains(PHOTO_BLOCK))
                .map(fragment -> "%s #%d on page %d at %s, %s: %s x %s".formatted(fragment.path(), fragment.fragmentIndex(),
                        fragment.pageIndex(), fragment.x(), fragment.y(), fragment.width(), fragment.height()))
                .toList();
    }

    private static CvDocument withPhoto(int width, int height) throws IOException {
        CvDocument cv = CvPresetFixtures.canonicalDocument();
        CvIdentity author = cv.identity();
        return new CvDocument(new CvIdentity(author.name(), author.jobTitle(), author.contact(), author.links(),
                Optional.of(photo(width, height))), cv.placements());
    }

    private static DocumentImageData photo(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = image.createGraphics();
        int half = SHORT_SIDE / 2;
        int left = width / 2 - half;
        int top = height / 2 - half;
        pen.setColor(ENDS);
        pen.fillRect(0, 0, width, height);
        pen.setColor(TOP_LEFT);
        pen.fillRect(left, top, half, half);
        pen.setColor(TOP_RIGHT);
        pen.fillRect(left + half, top, half, half);
        pen.setColor(BOTTOM_LEFT);
        pen.fillRect(left, top + half, half, half);
        pen.setColor(BOTTOM_RIGHT);
        pen.fillRect(left + half, top + half, half, half);
        pen.setColor(MIDDLE);
        pen.fillOval(left + half / 2, top + half / 2, half, half);
        pen.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        return DocumentImageData.fromBytes(png.toByteArray());
    }

    private static boolean near(Color one, Color other) {
        return Math.abs(one.getRed() - other.getRed()) <= 8
                && Math.abs(one.getGreen() - other.getGreen()) <= 8
                && Math.abs(one.getBlue() - other.getBlue()) <= 8;
    }
}

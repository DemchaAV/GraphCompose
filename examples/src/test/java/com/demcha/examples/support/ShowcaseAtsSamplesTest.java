package com.demcha.examples.support;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the certification renders free of anything the engine stamps into the Info dictionary.
 *
 * <p>ShowcaseAtsEvidenceTest holds each render to the hash its ATS check recorded, so an Info
 * entry that changes on its own, such as a Producer naming the engine version, would fail every
 * badge on every release while no document changed. Each render carries only the dates its
 * deterministic backend pins.</p>
 */
class ShowcaseAtsSamplesTest {

    /** The entries a deterministic render writes, and nothing else. */
    private static final Set<String> PINNED_DATES = Set.of(
            COSName.CREATION_DATE.getName(), COSName.MOD_DATE.getName());

    @Test
    void everyCertificationRenderCarriesOnlyThePinnedDatesInItsInfoDictionary() throws Exception {
        Set<String> cards = ShowcaseAtsSamples.renderable();
        assertThat(cards).describedAs("no certification render to check").isNotEmpty();

        Map<String, Set<String>> entries = new TreeMap<>();
        for (String id : cards) {
            try (PDDocument pdf = Loader.loadPDF(ShowcaseAtsSamples.render(id))) {
                Set<String> keys = new TreeSet<>();
                pdf.getDocumentInformation().getCOSObject().keySet().forEach(key -> keys.add(key.getName()));
                entries.put(id, keys);
            }
        }

        Map<String, Set<String>> expected = new TreeMap<>();
        cards.forEach(id -> expected.put(id, new TreeSet<>(PINNED_DATES)));
        assertThat(entries)
                .describedAs("a certification render carries an Info entry beyond its pinned dates — "
                        + "a Creator or a Producer moves the certified hash without changing the document")
                .isEqualTo(expected);
    }
}

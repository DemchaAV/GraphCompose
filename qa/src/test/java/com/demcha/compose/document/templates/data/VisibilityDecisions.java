package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FilledDocument.Texts;
import com.demcha.compose.document.templates.data.VisibleText.Fault;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the lists of the texts that a reader does not see right are made of. */
final class VisibilityDecisions {

    /** Why a text is not seen right that has nothing wrong of its own. */
    static final String BESIDE_IT = "the text is where it belongs, and one beside it, listed here too, goes over it";

    /** What a refusal says where a table's column has a fixed width, and its texts are not broken into lines. */
    static final String COLUMN = "is smaller than required natural width";

    /** What a refusal says where a row whose columns take their texts' whole width has more of them than room. */
    static final String ROW = "fixed and auto columns need";

    /**
     * Fields a reader does not see right in one of a preset's two documents.
     *
     * @param preset the preset
     * @param texts  what its fields are filled with
     * @param cause  why
     * @param faults everything that is wrong with one of their letters or more
     * @param fields the fields
     */
    record NotVisible(String preset, Texts texts, String cause, Set<Fault> faults, List<String> fields) {
    }

    /**
     * Fields a preset does not lay out one of its two documents with, together with the texts that are in the document
     * already. In a long one those are long too, so not every one of these would be refused in the sample alone: where the
     * message is of a block higher than a page, its neighbours may take the room. That is why the entry of one field can
     * go or a new one come when another field is mended.
     *
     * @param preset  the preset
     * @param texts   what its fields are filled with
     * @param message what is in the message of every one of these refusals, and says why
     * @param laidOut of an ordinary text, how many of its words are laid out in its place, as {@link FilledDocument.Printed}
     *                says it: what is known of the field is known of that text. Empty for a long text or a number of rows
     * @param fields  the fields, or lists with their number of rows
     */
    record Refused(String preset, Texts texts, String message, String laidOut, List<String> fields) {
    }

    /**
     * Fields a preset takes and does not print, or not every word of, in one of its two documents.
     *
     * @param preset  the preset
     * @param texts   what its fields are filled with
     * @param cause   why
     * @param printed how many of each field's words are printed, as {@link FilledDocument.Printed} says it
     * @param fields  the fields
     */
    record NotPrinted(String preset, Texts texts, String cause, String printed, List<String> fields) {
    }

    /**
     * What is known about the texts of some families of presets.
     *
     * @param named           the class that holds the lists, which a failure names
     * @param fields          what is decided about the fields of the same presets
     * @param notVisible      what a reader does not see right, each with its cause
     * @param refused         what is not laid out, each with its message
     * @param filledInNeither the fields that keep the sample's value in both documents, by the preset
     * @param notPrinted      what is taken and not printed in full, beside the losses in {@code fields}
     * @param onOnePage       the presets whose long document does not get to a second page
     */
    record Lists(String named, FieldDecisions.Lists fields, List<NotVisible> notVisible, List<Refused> refused,
                 Map<String, List<String>> filledInNeither, List<NotPrinted> notPrinted, Set<String> onOnePage) {
    }

    private VisibilityDecisions() {
    }

    static NotVisible found(String preset, Texts texts, String cause, Set<Fault> faults, String... fields) {
        return new NotVisible(preset, texts, cause, faults, List.of(fields));
    }

    static Refused refused(String preset, Texts texts, String message, String... fields) {
        return new Refused(preset, texts, message, "", List.of(fields));
    }

    /** Ordinary texts that are refused, and how many of the words of each are laid out. */
    static Refused shortened(String preset, String message, String laidOut, String... fields) {
        return new Refused(preset, Texts.ORDINARY, message, laidOut, List.of(fields));
    }

    static NotPrinted printed(String preset, Texts texts, String cause, String words, String... fields) {
        return new NotPrinted(preset, texts, cause, words, List.of(fields));
    }
}

package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FilledDocument.Texts;
import com.demcha.compose.document.templates.data.VisibleText.Fault;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the lists of the texts that a reader does not see right are made of. */
final class VisibilityDecisions {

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
     * Fields a preset does not lay out one of its two documents with.
     *
     * @param preset  the preset
     * @param texts   what its fields are filled with
     * @param message what is in the message of every one of these refusals, and says why
     * @param fields  the fields, or lists with their number of rows
     */
    record Refused(String preset, Texts texts, String message, List<String> fields) {
    }

    /**
     * What is known about the texts of some families of presets.
     *
     * @param named           the class that holds the lists, which a failure names
     * @param fields          what is decided about the fields of the same presets
     * @param notVisible      what a reader does not see right, each with its cause
     * @param refused         what is not laid out, each with its message
     * @param filledInNeither the fields that keep the sample's value in both documents, by the preset
     */
    record Lists(String named, FieldDecisions.Lists fields, List<NotVisible> notVisible, List<Refused> refused,
                 Map<String, List<String>> filledInNeither) {
    }

    private VisibilityDecisions() {
    }

    static NotVisible found(String preset, Texts texts, String cause, Set<Fault> faults, String... fields) {
        return new NotVisible(preset, texts, cause, faults, List.of(fields));
    }

    static Refused refused(String preset, Texts texts, String message, String... fields) {
        return new Refused(preset, texts, message, List.of(fields));
    }
}

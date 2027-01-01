package com.demcha.compose.document.templates.invoice.presets;

/**
 * A party's tax or company number as the line an invoice prints it on.
 */
final class RegistrationLine {

    private RegistrationLine() {
    }

    /**
     * The label and the number, or the number alone where it has no label.
     *
     * @param label  what the number is, such as {@code "VAT No."}
     * @param number the number
     * @return the line, empty when there is no number: a label alone says nothing
     */
    static String of(String label, String number) {
        if (number.isBlank()) {
            return "";
        }
        return label.isBlank() ? number : label + " " + number;
    }
}

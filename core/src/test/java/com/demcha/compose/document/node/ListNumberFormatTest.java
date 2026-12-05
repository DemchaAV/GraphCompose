package com.demcha.compose.document.node;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * List numerals are written the way Word writes them, so a list the fixed layout numbers and the
 * same list Word numbers agree — past item 26 too, where Word's letters repeat instead of counting
 * on like spreadsheet columns.
 */
class ListNumberFormatTest {

    @Test
    void decimalWritesTheOrdinal() {
        assertThat(ListNumberFormat.DECIMAL.format(1)).isEqualTo("1");
        assertThat(ListNumberFormat.DECIMAL.format(10)).isEqualTo("10");
        assertThat(ListNumberFormat.DECIMAL.format(0)).isEqualTo("0");
    }

    @Test
    void lettersRepeatPastTheAlphabetAsWordWritesThem() {
        assertThat(ListNumberFormat.LOWER_ALPHA.format(1)).isEqualTo("a");
        assertThat(ListNumberFormat.LOWER_ALPHA.format(26)).isEqualTo("z");
        assertThat(ListNumberFormat.LOWER_ALPHA.format(27)).as("Word, not a spreadsheet column")
                .isEqualTo("aa");
        assertThat(ListNumberFormat.LOWER_ALPHA.format(28)).isEqualTo("bb");
        assertThat(ListNumberFormat.LOWER_ALPHA.format(52)).isEqualTo("zz");
        assertThat(ListNumberFormat.LOWER_ALPHA.format(53)).isEqualTo("aaa");
        assertThat(ListNumberFormat.UPPER_ALPHA.format(3)).isEqualTo("C");
        assertThat(ListNumberFormat.UPPER_ALPHA.format(29)).isEqualTo("CC");
    }

    @Test
    void romanNumeralsCoverOneTo3999() {
        assertThat(ListNumberFormat.LOWER_ROMAN.format(4)).isEqualTo("iv");
        assertThat(ListNumberFormat.LOWER_ROMAN.format(9)).isEqualTo("ix");
        assertThat(ListNumberFormat.UPPER_ROMAN.format(1994)).isEqualTo("MCMXCIV");
        assertThat(ListNumberFormat.UPPER_ROMAN.format(3999)).isEqualTo("MMMCMXCIX");
    }

    @Test
    void anOrdinalAStyleCannotWriteFallsBackToDecimal() {
        assertThat(ListNumberFormat.UPPER_ROMAN.format(4000)).isEqualTo("4000");
        assertThat(ListNumberFormat.LOWER_ROMAN.format(0)).isEqualTo("0");
        assertThat(ListNumberFormat.LOWER_ALPHA.format(0)).isEqualTo("0");
        assertThat(ListNumberFormat.UPPER_ALPHA.format(0)).isEqualTo("0");
    }

    @ParameterizedTest
    @EnumSource(ListNumberFormat.class)
    void aNegativeOrdinalIsRefusedInEveryStyle(ListNumberFormat format) {
        assertThatThrownBy(() -> format.format(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("-1");
    }
}

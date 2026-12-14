package com.mes.ocr;

import com.mes.ocr.CellNumber.Cell;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CellNumberTest {

    /** «_150,8_»: '_' — пустая клетка, '?' — нечитаемая; запятая отделяет дробные клетки. */
    private static CellNumber.Reading read(String cells) {
        String[] parts = cells.split(",", -1);
        List<Cell> list = new ArrayList<>();
        for (char c : (parts[0] + (parts.length > 1 ? parts[1] : "")).toCharArray()) {
            list.add(c == '_' ? Cell.blank() : c == '?' ? Cell.unreadable() : Cell.digit(c, 0.9 + (c - '0') / 100.0));
        }
        return CellNumber.read(list, parts.length > 1 ? parts[1].length() : 0);
    }

    @Test
    void emptyLeadingIntegerCellsAndTrailingFractionCellsAreAllowed() {
        assertEquals(new BigDecimal("150.8"), read("_150,8").value());
        assertEquals(new BigDecimal("761"), read("_761,_").value());
        assertEquals(new BigDecimal("2.4"), read("_2,4_").value());
        assertEquals(new BigDecimal("1004"), read("1004,").value());
    }

    @Test
    void onlyFractionWrittenMeansZeroIntegerPart() {
        assertEquals(new BigDecimal("0.85"), read("__,85").value());
    }

    @Test
    void numberIsAsReliableAsItsWeakestDigit() {
        assertEquals(0.90, read("_150,8").confidence(), 1e-9);  // у «0» уверенность 0.90
    }

    @Test
    void allEmpty_noValueAndNoProblem() {
        CellNumber.Reading r = read("___,_");
        assertNull(r.value());
        assertNull(r.problem());
    }

    @Test
    void digitsNotNextToTheComma_areNotGuessed() {
        CellNumber.Reading r = read("15_,8");
        assertNull(r.value());
        assertEquals(CellNumber.GAP_BEFORE_COMMA, r.problem());
        assertEquals(CellNumber.GAP_BEFORE_COMMA, read("1_5,8").problem());
    }

    @Test
    void skippedCellAfterTheComma_isNotGuessed() {
        assertEquals(CellNumber.GAP_AFTER_COMMA, read("_2,_5").problem());
    }

    @Test
    void unreadableDigit_meansNoValue() {
        CellNumber.Reading r = read("_1?0,8");
        assertNull(r.value());
        assertEquals(CellNumber.UNREADABLE, r.problem());
    }
}

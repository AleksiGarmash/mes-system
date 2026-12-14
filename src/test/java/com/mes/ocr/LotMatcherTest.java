package com.mes.ocr;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LotMatcherTest {

    private final List<String> lots = List.of("RM-2026-0390", "RM-2026-0455", "RM-2026-0301");

    @Test
    void exactNumberIgnoringCaseAndSeparators() {
        var m = LotMatcher.match("rm 2026-0390", lots).orElseThrow();
        assertEquals("RM-2026-0390", m.lotNo());
        assertTrue(m.confidence() > 0.95);
    }

    @Test
    void operatorWroteOnlyTheTail() {
        assertEquals("RM-2026-0455", LotMatcher.match("0455", lots).orElseThrow().lotNo());
        assertEquals("RM-2026-0455", LotMatcher.match("455", lots).orElseThrow().lotNo());
    }

    @Test
    void oneMisreadDigitStillMatchesWhenOthersAreFarther() {
        // OCR прочитал 8 вместо 5 в последней цифре: 0455 отличается на одну цифру, остальные — на три
        assertEquals("RM-2026-0455", LotMatcher.match("RM-2026-0458", lots).orElseThrow().lotNo());
        // а 0398 почти одинаково далеко от 0390 и 0301 — не угадываем
        assertTrue(LotMatcher.match("RM-2026-0398", lots).isEmpty());
    }

    @Test
    void ambiguousReadIsNotGuessed() {
        // 0390 и 0301 одинаково далеки от «RM-2026-03»
        assertTrue(LotMatcher.match("RM-2026-03", lots).isEmpty());
        assertTrue(LotMatcher.match("90", lots).isEmpty(), "двух цифр мало для сопоставления по хвосту");
        assertTrue(LotMatcher.match("ABC", lots).isEmpty());
    }

    @Test
    void sameTailInTwoLotsIsAmbiguous() {
        assertTrue(LotMatcher.match("390", List.of("RM-2025-0390", "RM-2026-0390")).isEmpty());
    }
}

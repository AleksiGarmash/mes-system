package com.mes.ocr;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NumberParserTest {

    @Test
    void commaOrDotDecimal() {
        assertEquals(new BigDecimal("150.8"), NumberParser.parse("150,8").orElseThrow());
        assertEquals(new BigDecimal("150.8"), NumberParser.parse(" 150.8 ").orElseThrow());
        assertEquals(new BigDecimal("1004"), NumberParser.parse("1004").orElseThrow());
    }

    @Test
    void garbageIsNotANumber() {
        assertTrue(NumberParser.parse("15,0,8").isEmpty());
        assertTrue(NumberParser.parse(",8").isEmpty());
        assertTrue(NumberParser.parse("").isEmpty());
        assertTrue(NumberParser.parse(null).isEmpty());
    }
}

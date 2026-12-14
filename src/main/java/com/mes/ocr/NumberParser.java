package com.mes.ocr;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/** Число, написанное на линии: «150,8», «150.8», «1004». Остальное («15,0,8») — не число. */
public final class NumberParser {

    private static final Pattern NUMBER = Pattern.compile("\\d{1,6}([.,]\\d{1,3})?");

    private NumberParser() {
    }

    public static Optional<BigDecimal> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String s = text.replaceAll("\\s+", "");
        if (!NUMBER.matcher(s).matches()) {
            return Optional.empty();
        }
        return Optional.of(new BigDecimal(s.replace(',', '.')));
    }
}

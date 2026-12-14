package com.mes.ocr;

import java.math.BigDecimal;
import java.util.List;

/**
 * Число из клеток (вес, замер). Пустые клетки слева от целой части и справа в дробной допустимы
 * («_150,8_» = 150,8). Пропуск между цифрами или нечитаемая цифра — число не угадывается, оператор видит причину.
 */
public final class CellNumber {

    static final String UNREADABLE = "Не все цифры прочитаны — внесите значение с бланка.";
    static final String GAP_BEFORE_COMMA = "Цифры стоят не вплотную к запятой — проверьте значение по бланку.";
    static final String GAP_AFTER_COMMA = "После запятой пропущена клетка — проверьте значение по бланку.";

    private CellNumber() {
    }

    /** Клетка: пустая, цифра с уверенностью или нечитаемый знак. */
    public record Cell(boolean empty, char digit, double confidence) {

        public static Cell blank() {
            return new Cell(true, ' ', 1.0);
        }

        public static Cell digit(char digit, double confidence) {
            if (digit < '0' || digit > '9') {
                throw new IllegalArgumentException("Не цифра: " + digit);
            }
            return new Cell(false, digit, confidence);
        }

        public static Cell unreadable() {
            return new Cell(false, '?', 0.0);
        }

        boolean readable() {
            return !empty && digit != '?';
        }
    }

    /** Число с уверенностью или причина, почему его нет; всё пусто — поле не заполнено. */
    public record Reading(BigDecimal value, double confidence, String problem) {

        static Reading empty() {
            return new Reading(null, 0.0, null);
        }

        static Reading problem(String problem) {
            return new Reading(null, 0.0, problem);
        }
    }

    public static Reading read(List<Cell> cells, int fractionDigits) {
        if (cells.stream().allMatch(Cell::empty)) {
            return Reading.empty();
        }
        if (cells.stream().anyMatch(c -> !c.empty() && !c.readable())) {
            return Reading.problem(UNREADABLE);
        }
        int integerCells = cells.size() - fractionDigits;

        StringBuilder integer = new StringBuilder();
        boolean started = false;
        for (int i = 0; i < integerCells; i++) {
            Cell c = cells.get(i);
            if (c.empty()) {
                if (started) {
                    return Reading.problem(GAP_BEFORE_COMMA);
                }
                continue;
            }
            started = true;
            integer.append(c.digit());
        }

        StringBuilder fraction = new StringBuilder();
        boolean ended = false;
        for (int i = integerCells; i < cells.size(); i++) {
            Cell c = cells.get(i);
            if (c.empty()) {
                ended = true;
                continue;
            }
            if (ended) {
                return Reading.problem(GAP_AFTER_COMMA);
            }
            fraction.append(c.digit());
        }

        String text = (integer.isEmpty() ? "0" : integer.toString()) + (fraction.isEmpty() ? "" : "." + fraction);
        // Число не надёжнее своей худшей цифры.
        double confidence = cells.stream().filter(Cell::readable).mapToDouble(Cell::confidence).min().orElse(0.0);
        return new Reading(new BigDecimal(text), confidence, null);
    }
}

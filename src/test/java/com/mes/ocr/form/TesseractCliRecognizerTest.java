package com.mes.ocr.form;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TesseractCliRecognizerTest {

    @Test
    void tsvWordsAreJoinedAndConfidenceIsTheWeakestWord() {
        String tsv = """
                level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext
                1\t1\t0\t0\t0\t0\t0\t0\t200\t76\t-1\t
                5\t1\t1\t1\t1\t1\t16\t16\t80\t44\t91.5\t150
                5\t1\t1\t1\t1\t2\t100\t16\t40\t44\t62.0\t,8
                """;
        var r = TesseractCliRecognizer.parseTsv(tsv).orElseThrow();
        assertEquals("150,8", r.text());
        assertEquals(0.62, r.confidence(), 1e-9);
    }

    @Test
    void noWordsMeansNothingRecognized() {
        assertTrue(TesseractCliRecognizer.parseTsv("level\tpage_num\n1\t1\t0\t0\t0\t0\t0\t0\t1\t1\t-1\t\n").isEmpty());
    }

    /** Запускается только там, где установлен Tesseract (в CI ставится пакетом). */
    @Test
    void readsPrintedDigitsWithTheDigitWhitelist() {
        assumeTrue(TesseractCliRecognizer.isAvailable("tesseract"), "Tesseract не установлен");
        BufferedImage image = new BufferedImage(260, 80, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 260, 80);
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 44));
        g.drawString("150,8", 16, 58);
        g.dispose();

        var r = new TesseractCliRecognizer("tesseract").recognize(image, FieldKind.WEIGHT).orElseThrow();
        assertEquals("150,8", r.text());
        assertTrue(r.confidence() > 0.8);
    }

    @Test
    void tsvOfAFileListIsSplitByPage() {
        String tsv = """
                level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext
                5\t1\t1\t1\t1\t1\t16\t16\t80\t32\t96.0\t1508
                5\t2\t1\t1\t1\t1\t16\t16\t30\t32\t88.0\t9
                5\t2\t1\t1\t1\t2\t60\t16\t50\t32\t71.0\t12
                """;
        Map<Integer, List<FieldRecognizer.Recognized>> pages = TesseractCliRecognizer.wordsByPage(tsv);
        assertEquals("1508", pages.get(1).get(0).text());
        assertEquals(2, pages.get(2).size());
        assertEquals(0.71, pages.get(2).get(1).confidence(), 1e-9);
    }

    @Test
    void cellsAreJoinedIntoOneLineOfEqualHeight() {
        BufferedImage line = TesseractCliRecognizer.digitLine(List.of(digit("1"), digit("5"), digit("0")));
        assertEquals(TesseractCliRecognizer.DIGIT_HEIGHT + 2 * TesseractCliRecognizer.LINE_PADDING, line.getHeight());
        assertTrue(line.getWidth() > 3 * 10 + 2 * TesseractCliRecognizer.DIGIT_SPACING);
    }

    /** Цифры по клеткам двух полей — одним вызовом, каждая на своём месте. */
    @Test
    void readsDigitsOfSeveralFieldsInOneCall() {
        assumeTrue(TesseractCliRecognizer.isAvailable("tesseract"), "Tesseract не установлен");
        List<List<Optional<FieldRecognizer.Recognized>>> result = new TesseractCliRecognizer("tesseract").recognizeDigits(List.of(
                List.of(digit("1"), digit("5"), digit("0"), digit("8")),
                List.of(),
                List.of(digit("9"), digit("1"), digit("2"))));
        assertEquals("1508", join(result.get(0)));
        assertTrue(result.get(1).isEmpty());
        assertEquals("912", join(result.get(2)));
    }

    private static String join(List<Optional<FieldRecognizer.Recognized>> digits) {
        StringBuilder sb = new StringBuilder();
        digits.forEach(d -> sb.append(d.map(FieldRecognizer.Recognized::text).orElse("?")));
        return sb.toString();
    }

    /** Цифра так, как её отдаёт вырезка клетки: чёрное на белом с полями. */
    private static BufferedImage digit(String d) {
        BufferedImage image = new BufferedImage(60, 76, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 60, 76);
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 44));
        g.drawString(d, 16, 60);
        g.dispose();
        return image;
    }
}

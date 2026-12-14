package com.mes.ocr.form;

import lombok.extern.slf4j.Slf4j;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Tesseract через командную строку, а не Tess4J: без нативных библиотек в JVM, и его падение
 * не роняет приложение.
 */
@Slf4j
public class TesseractCliRecognizer implements FieldRecognizer {

    static final String DIGITS = "0123456789,.";
    static final String LOT_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-/";

    /** На рукописных цифрах Tesseract точнее всего при высоте около 32 px. */
    static final int DIGIT_HEIGHT = 32;
    static final int DIGIT_SPACING = 8;
    static final int LINE_PADDING = 16;

    private final String command;
    private final String language;
    private final String pageSegmentation;
    private final long timeoutMs;

    public TesseractCliRecognizer(String command, String language, String pageSegmentation, long timeoutMs) {
        this.command = command;
        this.language = language;
        this.pageSegmentation = pageSegmentation;
        this.timeoutMs = timeoutMs;
    }

    public TesseractCliRecognizer(String command) {
        this(command, "eng", "7", 10_000);
    }

    /** Для проверки при старте и пропуска тестов без Tesseract. */
    public static boolean isAvailable(String command) {
        try {
            Process p = new ProcessBuilder(command, "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public Optional<Recognized> recognize(BufferedImage field, FieldKind kind) {
        Path input = null;
        try {
            input = Files.createTempFile("mes-field-", ".png");
            ImageIO.write(field, "PNG", input.toFile());
            return run(List.of(command, input.toString(), "stdout", "--psm", pageSegmentation, "-l", language,
                    "-c", "tessedit_char_whitelist=" + (kind == FieldKind.WEIGHT ? DIGITS : LOT_CHARS), "tsv"))
                    .flatMap(TesseractCliRecognizer::parseTsv);
        } catch (IOException e) {
            log.warn("Не удалось подготовить поле для Tesseract: {}", e.getMessage());
            return Optional.empty();
        } finally {
            deleteQuietly(input);
        }
    }

    /**
     * Отдельную цифру Tesseract читает хуже, чем строку, поэтому клетки поля склеиваются в строку,
     * а цифры раскладываются обратно. Цифр не столько, сколько клеток, — поле не прочитано.
     * Вся страница читается одним вызовом.
     */
    @Override
    public List<List<Optional<Recognized>>> recognizeDigits(List<List<BufferedImage>> fields) {
        List<List<Optional<Recognized>>> result = new ArrayList<>();
        for (List<BufferedImage> cells : fields) {
            result.add(new ArrayList<>(Collections.nCopies(cells.size(), Optional.empty())));
        }
        Path dir = null;
        try {
            dir = Files.createTempDirectory("mes-digits-");
            List<String> images = new ArrayList<>();
            List<Integer> fieldOfImage = new ArrayList<>();
            for (int f = 0; f < fields.size(); f++) {
                if (fields.get(f).isEmpty()) {
                    continue;
                }
                Path png = dir.resolve("field-" + f + ".png");
                ImageIO.write(digitLine(fields.get(f)), "PNG", png.toFile());
                images.add(png.toString());
                fieldOfImage.add(f);
            }
            if (images.isEmpty()) {
                return result;
            }
            Path list = dir.resolve("fields.txt");
            Files.write(list, images, StandardCharsets.UTF_8);
            Optional<String> tsv = run(List.of(command, list.toString(), "stdout", "--psm", "7", "-l", language,
                    "-c", "tessedit_char_whitelist=0123456789", "tsv"));
            if (tsv.isEmpty()) {
                return result;
            }
            Map<Integer, List<Recognized>> words = wordsByPage(tsv.get());
            for (int k = 0; k < fieldOfImage.size(); k++) {
                int f = fieldOfImage.get(k);
                List<Optional<Recognized>> digits = new ArrayList<>();
                for (Recognized word : words.getOrDefault(k + 1, List.of())) {
                    for (char c : word.text().toCharArray()) {
                        digits.add(Optional.of(new Recognized(String.valueOf(c), word.confidence())));
                    }
                }
                if (digits.size() == fields.get(f).size()) {
                    result.set(f, digits);
                }
            }
        } catch (IOException e) {
            log.warn("Не удалось подготовить клетки для Tesseract: {}", e.getMessage());
        } finally {
            if (dir != null) {
                try (Stream<Path> files = Files.walk(dir)) {
                    files.sorted(Comparator.reverseOrder()).forEach(TesseractCliRecognizer::deleteQuietly);
                } catch (IOException ignored) {
                    // временные файлы удалит ОС
                }
            }
        }
        return result;
    }

    /** Цифры одной высоты с ровными просветами. */
    static BufferedImage digitLine(List<BufferedImage> cells) {
        List<BufferedImage> digits = new ArrayList<>();
        int width = 2 * LINE_PADDING;
        for (BufferedImage cell : cells) {
            BufferedImage digit = scaleToHeight(trim(cell), DIGIT_HEIGHT);
            digits.add(digit);
            width += digit.getWidth();
        }
        width += DIGIT_SPACING * (digits.size() - 1);
        BufferedImage line = new BufferedImage(width, DIGIT_HEIGHT + 2 * LINE_PADDING, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = line.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, line.getWidth(), line.getHeight());
        int x = LINE_PADDING;
        for (BufferedImage digit : digits) {
            g.drawImage(digit, x, LINE_PADDING, null);
            x += digit.getWidth() + DIGIT_SPACING;
        }
        g.dispose();
        return line;
    }

    private static BufferedImage trim(BufferedImage image) {
        int minX = image.getWidth(), minY = image.getHeight(), maxX = -1, maxY = -1;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xff) < 128) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        return maxX < 0 ? image : image.getSubimage(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    private static BufferedImage scaleToHeight(BufferedImage image, int height) {
        int width = Math.max(1, (int) Math.round(image.getWidth() * height / (double) image.getHeight()));
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, width, height, null);
        g.dispose();
        return out;
    }

    /** stdout Tesseract или пусто, если он не установлен, упал или не уложился во время. */
    private Optional<String> run(List<String> cmd) {
        try {
            Process process = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] out = process.getInputStream().readAllBytes();
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                log.warn("Tesseract не уложился в {} мс", timeoutMs);
                return Optional.empty();
            }
            if (process.exitValue() != 0) {
                log.warn("Tesseract завершился с кодом {}", process.exitValue());
                return Optional.empty();
            }
            return Optional.of(new String(out, StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.warn("Не удалось вызвать Tesseract ({}): {}", command, e.getMessage());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // временный файл удалит ОС
        }
    }

    /** Слова TSV по номеру файла в списке (с единицы). */
    static Map<Integer, List<Recognized>> wordsByPage(String tsv) {
        Map<Integer, List<Recognized>> pages = new HashMap<>();
        for (String line : tsv.split("\\R")) {
            String[] cols = line.split("\t", -1);
            if (cols.length < 12 || !"5".equals(cols[0]) || cols[11].trim().isEmpty()) {
                continue;
            }
            try {
                double conf = Double.parseDouble(cols[10]);
                if (conf >= 0) {
                    pages.computeIfAbsent(Integer.parseInt(cols[1]), k -> new ArrayList<>())
                            .add(new Recognized(cols[11].trim(), conf / 100.0));
                }
            } catch (NumberFormatException ignored) {
                // строка заголовка
            }
        }
        return pages;
    }

    /** Слова склеиваются без пробелов («150 ,8» → «150,8»); уверенность поля — худшая из слов. */
    static Optional<Recognized> parseTsv(String tsv) {
        StringBuilder text = new StringBuilder();
        double minConfidence = 100;
        boolean any = false;
        for (String line : tsv.split("\\R")) {
            String[] cols = line.split("\t", -1);
            if (cols.length < 12 || !"5".equals(cols[0])) {
                continue;
            }
            String word = cols[11].trim();
            if (word.isEmpty()) {
                continue;
            }
            double conf;
            try {
                conf = Double.parseDouble(cols[10]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (conf < 0) {
                continue;
            }
            text.append(word);
            minConfidence = Math.min(minConfidence, conf);
            any = true;
        }
        return any ? Optional.of(new Recognized(text.toString(), minConfidence / 100.0)) : Optional.empty();
    }
}

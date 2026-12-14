package com.mes.ocr;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Находит прочитанный номер партии среди лотов материала на складе: точное совпадение, по хвосту цифр
 * (оператор часто пишет только «0390») или явно ближайший номер. Неоднозначно — лот выберет оператор.
 */
public final class LotMatcher {

    public record LotMatch(String lotNo, double confidence) {
    }

    private LotMatcher() {
    }

    public static Optional<LotMatch> match(String read, Collection<String> candidates) {
        if (read == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        String text = normalize(read);
        String digits = text.replaceAll("\\D", "");
        if (text.isEmpty()) {
            return Optional.empty();
        }

        List<String> exact = candidates.stream().filter(c -> normalize(c).equals(text)).toList();
        if (exact.size() == 1) {
            return Optional.of(new LotMatch(exact.get(0), 0.98));
        }

        if (digits.length() >= 3) {
            List<String> bySuffix = candidates.stream()
                    .filter(c -> normalize(c).replaceAll("\\D", "").endsWith(digits))
                    .toList();
            if (bySuffix.size() == 1) {
                return Optional.of(new LotMatch(bySuffix.get(0), 0.92));
            }
        }

        record Scored(String lot, int distance) {
        }
        List<Scored> scored = candidates.stream()
                .map(c -> new Scored(c, levenshtein(text, normalize(c))))
                .sorted(Comparator.comparingInt(Scored::distance))
                .toList();
        Scored best = scored.get(0);
        int allowed = Math.max(1, text.length() / 5);
        boolean clearlyBest = scored.size() == 1 || scored.get(1).distance() >= best.distance() + 2;
        if (best.distance() <= allowed && clearlyBest) {
            return Optional.of(new LotMatch(best.lot(), Math.max(0.5, 0.85 - 0.1 * best.distance())));
        }
        return Optional.empty();
    }

    /** «rm-2026 0390» и «RM20260390» — одно и то же. */
    static String normalize(String s) {
        return s.toUpperCase().replaceAll("[^A-Z0-9А-ЯЁ]", "");
    }

    static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}

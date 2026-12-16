package com.shadrin.sales_helper.coach;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Per-call tip throttle: cooldown between generations + drop recently shown tips.
 */
public class TipAntiSpam {

    private static final Set<String> FILLERS = Set.of(
            "да", "нет", "угу", "ага", "хорошо", "ок", "окей", "понял", "понятно",
            "алло", "слушаю", "мм", "эм", "ну", "так", "ладно"
    );

    private static final List<String> IVR_MARKERS = List.of(
            "нажмите", "наберите", "выберите один из пунктов", "внутренний номер", "внутренней номер",
            "оставайтесь на линии", "дождитесь ответа", "после звукового сигнала", "после сигнала",
            "абонент недоступен", "абонент временно", "автоответчик", "оставьте сообщение",
            "для связи с", "ваш звонок очень важен", "все операторы заняты", "соединяем вас"
    );

    private final long cooldownMs;
    private final int recentLimit;
    private final Deque<String> recentKeys = new ArrayDeque<>();
    private long lastTipAtMs;

    public TipAntiSpam(long cooldownMs, int recentLimit) {
        this.cooldownMs = Math.max(0, cooldownMs);
        this.recentLimit = Math.max(1, recentLimit);
    }

    public boolean isFiller(String clientText) {
        if (clientText == null) {
            return true;
        }
        String t = clientText.toLowerCase(Locale.ROOT).replace('ё', 'е').trim();
        if (t.length() < 4) {
            return true;
        }
        // Strip punctuation for filler check.
        String compact = t.replaceAll("[^a-zа-я0-9\\s]+", " ").replaceAll("\\s+", " ").trim();
        if (compact.isBlank()) {
            return true;
        }
        if (FILLERS.contains(compact)) {
            return true;
        }
        String[] words = compact.split(" ");
        return words.length <= 2 && FILLERS.contains(words[0]);
    }

    /**
     * Voicemail / IVR menu / "subscriber unavailable" speech: nobody to coach against, so no tips.
     */
    public boolean isAutoresponder(String clientText) {
        if (clientText == null) {
            return false;
        }
        String t = clientText.toLowerCase(Locale.ROOT).replace('ё', 'е');
        for (String marker : IVR_MARKERS) {
            if (t.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    public boolean cooldownActive(long nowMs) {
        return lastTipAtMs > 0 && nowMs - lastTipAtMs < cooldownMs;
    }

    public List<CoachTip> filter(List<CoachTip> tips) {
        if (tips == null || tips.isEmpty()) {
            return List.of();
        }
        Set<String> recent = new HashSet<>(recentKeys);
        List<CoachTip> out = new ArrayList<>();
        for (CoachTip tip : tips) {
            String key = keyOf(tip);
            if (recent.contains(key)) {
                continue;
            }
            out.add(tip);
        }
        return List.copyOf(out);
    }

    public void remember(List<CoachTip> shown, long nowMs) {
        if (shown == null || shown.isEmpty()) {
            return;
        }
        lastTipAtMs = nowMs;
        for (CoachTip tip : shown) {
            String key = keyOf(tip);
            recentKeys.remove(key);
            recentKeys.addLast(key);
            while (recentKeys.size() > recentLimit) {
                recentKeys.removeFirst();
            }
        }
    }

    static String keyOf(CoachTip tip) {
        if (tip.sourceId() != null && !tip.sourceId().isBlank()) {
            return "id:" + tip.sourceId().trim().toLowerCase(Locale.ROOT);
        }
        String text = tip.text() == null ? "" : tip.text().trim().toLowerCase(Locale.ROOT);
        return "text:" + text;
    }
}

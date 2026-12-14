package com.shadrin.sales_helper.coach;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight in-memory "RAG": character 3-gram TF vectors + cosine similarity.
 * No external embedding API / pgvector yet — same retrieval slot, upgrade path later.
 */
final class PlaybookTextIndex {

    private final Map<String, float[]> vectorsById = new HashMap<>();

    void rebuild(List<SalesKnowledgeBase.Entry> entries) {
        vectorsById.clear();
        for (SalesKnowledgeBase.Entry entry : entries) {
            vectorsById.put(entry.id(), vectorize(documentOf(entry)));
        }
    }

    double similarity(String query, String entryId) {
        float[] q = vectorize(normalize(query));
        float[] doc = vectorsById.get(entryId);
        if (q.length == 0 || doc == null || doc.length == 0) {
            return 0;
        }
        return cosine(q, doc);
    }

    static String documentOf(SalesKnowledgeBase.Entry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append(entry.title()).append(' ')
                .append(entry.tip()).append(' ')
                .append(entry.response()).append(' ');
        for (String kw : entry.keywords()) {
            sb.append(kw).append(' ');
        }
        return normalize(sb.toString());
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replaceAll("[^a-zа-я0-9\\s]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    static float[] vectorize(String text) {
        String n = normalize(text);
        if (n.length() < 3) {
            return new float[0];
        }
        // Fixed small hash space keeps memory tiny for playbook-sized corpora.
        float[] vec = new float[256];
        String padded = " " + n + " ";
        for (int i = 0; i + 3 <= padded.length(); i++) {
            String gram = padded.substring(i, i + 3);
            int h = gram.hashCode();
            int idx = (h == Integer.MIN_VALUE ? 0 : Math.abs(h)) % vec.length;
            vec[idx] += 1f;
        }
        float norm = 0f;
        for (float v : vec) {
            norm += v * v;
        }
        if (norm == 0f) {
            return vec;
        }
        float inv = (float) (1.0 / Math.sqrt(norm));
        for (int i = 0; i < vec.length; i++) {
            vec[i] *= inv;
        }
        return vec;
    }

    private static double cosine(float[] a, float[] b) {
        int n = Math.min(a.length, b.length);
        double dot = 0;
        for (int i = 0; i < n; i++) {
            dot += a[i] * b[i];
        }
        return Math.max(0, dot);
    }
}

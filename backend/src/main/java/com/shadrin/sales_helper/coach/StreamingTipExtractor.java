package com.shadrin.sales_helper.coach;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pulls tips out of a half-received JSON answer so the overlay can show the first words
 * while the model is still generating: {"stage":"...","tips":[{"type":..,"text":"..","reply":".."}]}.
 */
public final class StreamingTipExtractor {

    private static final Set<String> TYPES = Set.of("objection", "question", "next_step", "warning");

    private StreamingTipExtractor() {
    }

    /**
     * @param closedOnly true = keep only fully received strings (salvage after a timeout);
     *                   false = allow the last string to be cut mid-word (live preview)
     */
    public static List<CoachTip> extract(String raw, int maxTips, boolean closedOnly) {
        List<CoachTip> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        int key = raw.indexOf("\"tips\"");
        int i = key < 0 ? -1 : raw.indexOf('[', key);
        if (i < 0) {
            return out;
        }
        i++;
        while (i < raw.length() && out.size() < maxTips) {
            int start = raw.indexOf('{', i);
            if (start < 0) {
                break;
            }
            int end = objectEnd(raw, start);
            boolean complete = end >= 0;
            String obj = complete ? raw.substring(start, end + 1) : raw.substring(start);
            Field text = field(obj, "text");
            if (text == null || text.value.isBlank() || (closedOnly && !text.closed)) {
                break;
            }
            Field type = field(obj, "type");
            Field sourceId = field(obj, "sourceId");
            Field reply = field(obj, "reply");
            String t = type != null && TYPES.contains(type.value) ? type.value : "question";
            String replyText = reply == null || reply.value.isBlank() || (closedOnly && !reply.closed)
                    ? null : reply.value.strip();
            String source = sourceId != null && sourceId.closed && !sourceId.value.isBlank() ? sourceId.value : null;
            out.add(new CoachTip(t, text.value.strip(), source, replyText));
            if (!complete) {
                break;
            }
            i = end + 1;
        }
        return out;
    }

    public static String stage(String raw) {
        Field f = raw == null ? null : field(raw, "stage");
        return f != null && f.closed ? f.value : null;
    }

    private record Field(String value, boolean closed) {
    }

    private static Field field(String obj, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"").matcher(obj);
        if (!m.find()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        int i = m.end();
        while (i < obj.length()) {
            char c = obj.charAt(i);
            if (c == '"') {
                return new Field(sb.toString(), true);
            }
            if (c == '\\') {
                if (i + 1 >= obj.length()) {
                    break; // cut in the middle of an escape
                }
                char n = obj.charAt(i + 1);
                switch (n) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append(' ');
                    case 'u' -> {
                        if (i + 5 >= obj.length()) {
                            return new Field(sb.toString(), false);
                        }
                        try {
                            sb.append((char) Integer.parseInt(obj.substring(i + 2, i + 6), 16));
                        } catch (NumberFormatException ex) {
                            // ignore malformed escape
                        }
                        i += 4;
                    }
                    default -> sb.append(n);
                }
                i += 2;
                continue;
            }
            sb.append(c);
            i++;
        }
        return new Field(sb.toString(), false);
    }

    /** Index of the '}' closing the object that starts at {@code start}, or -1 if not received yet. */
    private static int objectEnd(String s, int start) {
        int depth = 0;
        boolean inString = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }
}

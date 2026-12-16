package com.shadrin.sales_helper.crm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the coach knows about the client from the CRM (Salesap): company card, contacts, deals. */
public record ClientContext(
        String companyId,
        String name,
        String phone,
        String city,
        String website,
        String inn,
        String status,
        String responsible,
        String description,
        List<Contact> contacts,
        List<Deal> deals
) {
    public record Contact(String name, String position, String phone, String email) {
    }

    public record Deal(String name, String amount, String stage) {
    }

    /** Compact text block for the LLM prompt. */
    public String promptText() {
        StringBuilder sb = new StringBuilder();
        sb.append("- Компания: ").append(name);
        line(sb, "Статус в CRM", status);
        line(sb, "Город", city);
        line(sb, "Сайт", website);
        line(sb, "ИНН", inn);
        line(sb, "Ответственный менеджер", responsible);
        line(sb, "Описание/заметка", description);
        if (!contacts.isEmpty()) {
            sb.append("\n- Контакты: ");
            List<String> parts = new ArrayList<>();
            for (Contact c : contacts) {
                String p = c.name();
                if (c.position() != null && !c.position().isBlank()) {
                    p += " (" + c.position() + ")";
                }
                parts.add(p);
            }
            sb.append(String.join("; ", parts));
        }
        if (!deals.isEmpty()) {
            sb.append("\n- Сделки: ");
            List<String> parts = new ArrayList<>();
            for (Deal d : deals) {
                String p = d.name();
                if (d.stage() != null && !d.stage().isBlank()) {
                    p += ", этап «" + d.stage() + "»";
                }
                if (d.amount() != null && !d.amount().isBlank() && !"0.0".equals(d.amount()) && !"0".equals(d.amount())) {
                    p += ", сумма " + d.amount();
                }
                parts.add(p);
            }
            sb.append(String.join("; ", parts));
        }
        return sb.toString();
    }

    /** Payload for the desktop UI card. */
    public Map<String, Object> toView() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", companyId);
        m.put("name", name);
        m.put("phone", phone);
        m.put("city", city);
        m.put("website", website);
        m.put("status", status);
        m.put("responsible", responsible);
        m.put("contacts", contacts);
        m.put("deals", deals);
        return m;
    }

    private static void line(StringBuilder sb, String label, String value) {
        if (value != null && !value.isBlank()) {
            String v = value.strip();
            sb.append("\n- ").append(label).append(": ").append(v.length() > 300 ? v.substring(0, 300) + "…" : v);
        }
    }
}

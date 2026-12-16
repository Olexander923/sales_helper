package com.shadrin.sales_helper.coach;

/**
 * @param type     objection | question | next_step | warning
 * @param text     what the manager sees in the overlay (one short phrase)
 * @param sourceId knowledge entry the tip is based on, null if none
 * @param reply    ready-to-say phrase for the client (full answer), null if the tip has none
 */
public record CoachTip(String type, String text, String sourceId, String reply) {

    public CoachTip(String type, String text, String sourceId) {
        this(type, text, sourceId, null);
    }
}

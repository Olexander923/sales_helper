package com.shadrin.sales_helper.coach;

/**
 * @param type     objection | question | next_step | warning
 * @param text     what the manager sees in the overlay (one short phrase)
 * @param sourceId knowledge entry the tip is based on, null if none
 */
public record CoachTip(String type, String text, String sourceId) {
}

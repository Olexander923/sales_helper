package com.shadrin.sales_helper.coach;

/**
 * One recognized utterance. Speaker comes from the audio channel
 * (microphone = manager, Zoiper loopback = client), so no ML diarization is needed.
 */
public record TranscriptSegment(Speaker speaker, String text, boolean isFinal) {

    public enum Speaker {
        MANAGER,
        CLIENT
    }

    public String label() {
        return speaker == Speaker.MANAGER ? "Менеджер" : "Клиент";
    }
}

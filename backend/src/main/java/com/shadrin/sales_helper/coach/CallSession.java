package com.shadrin.sales_helper.coach;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Rolling transcript of one call. Only final segments are kept; partial ones are for display only.
 */
public class CallSession {

    private final int windowSize;
    private final Deque<TranscriptSegment> segments = new ArrayDeque<>();
    private final AtomicBoolean tipInFlight = new AtomicBoolean(false);
    private final AtomicBoolean tipPending = new AtomicBoolean(false);

    public CallSession(int windowSize) {
        this.windowSize = windowSize;
    }

    public synchronized void add(TranscriptSegment segment) {
        if (!segment.isFinal() || segment.text() == null || segment.text().isBlank()) {
            return;
        }
        segments.addLast(segment);
        while (segments.size() > windowSize) {
            segments.removeFirst();
        }
    }

    public synchronized List<TranscriptSegment> window() {
        return List.copyOf(segments);
    }

    /**
     * @return true if the caller should start a tip request now; otherwise one rerun is queued
     */
    public boolean tryStartTip() {
        if (tipInFlight.compareAndSet(false, true)) {
            return true;
        }
        tipPending.set(true);
        return false;
    }

    /**
     * @return true if another utterance arrived while the previous request was running
     */
    public boolean finishTip() {
        while (true) {
            if (tipPending.getAndSet(false)) {
                return true;
            }
            tipInFlight.set(false);
            if (!tipPending.get() || !tipInFlight.compareAndSet(false, true)) {
                return false;
            }
        }
    }
}

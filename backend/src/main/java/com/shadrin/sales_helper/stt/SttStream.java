package com.shadrin.sales_helper.stt;

/** One live speech-to-text stream for a single call channel (manager mic or client loopback). */
public interface SttStream extends AutoCloseable {

    boolean isOpen();

    void sendPcm(byte[] pcm, int offset, int length);

    /** Flush pending audio, emit the remaining finals and release the stream. */
    @Override
    void close();
}

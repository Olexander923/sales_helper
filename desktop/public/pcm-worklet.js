/**
 * Loaded as an AudioWorkletProcessor in the renderer.
 * Downsamples to 16 kHz Int16 LE mono and posts ~200 ms frames.
 */
class PcmCaptureProcessor extends AudioWorkletProcessor {
  constructor(options) {
    super();
    this.targetRate = (options.processorOptions && options.processorOptions.sampleRate) || 16000;
    this.ratio = sampleRate / this.targetRate;
    this.pending = [];
    this.pendingSamples = 0;
    this.frameSamples = Math.floor(this.targetRate * 0.2);
  }

  process(inputs) {
    const input = inputs[0] && inputs[0][0];
    if (!input) {
      return true;
    }

    for (let i = 0; i < input.length; i += this.ratio) {
      const idx = Math.floor(i);
      const sample = Math.max(-1, Math.min(1, input[idx] || 0));
      this.pending.push(sample < 0 ? sample * 0x8000 : sample * 0x7fff);
      this.pendingSamples += 1;
      if (this.pendingSamples >= this.frameSamples) {
        const frame = new Int16Array(this.frameSamples);
        for (let j = 0; j < this.frameSamples; j += 1) {
          frame[j] = this.pending[j];
        }
        this.pending = this.pending.slice(this.frameSamples);
        this.pendingSamples = this.pending.length;
        this.port.postMessage(frame.buffer, [frame.buffer]);
      }
    }
    return true;
  }
}

registerProcessor('pcm-capture-processor', PcmCaptureProcessor);

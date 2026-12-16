FROM python:3.11-slim

RUN apt-get update && apt-get install -y --no-install-recommends curl bzip2 ca-certificates \
    && rm -rf /var/lib/apt/lists/*

RUN pip install --no-cache-dir sherpa-onnx numpy "websockets>=13"

# GigaAM (Sber) via sherpa-onnx, ONNX int8, CPU only. v3 CTC with punctuation.
ARG GIGAAM_MODEL=sherpa-onnx-nemo-ctc-punct-giga-am-v3-russian-2025-12-16
WORKDIR /models
RUN curl -fSL --retry 5 -o m.tar.bz2 \
      "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/${GIGAAM_MODEL}.tar.bz2" \
    && tar xjf m.tar.bz2 && rm m.tar.bz2 && ln -s "/models/${GIGAAM_MODEL}" /models/gigaam \
    && curl -fSL --retry 5 -o /models/silero_vad.onnx \
      "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"

WORKDIR /app
COPY server.py /app/server.py
ENV GIGAAM_DIR=/models/gigaam VAD_MODEL=/models/silero_vad.onnx PORT=8200
EXPOSE 8200
CMD ["python", "-u", "server.py"]

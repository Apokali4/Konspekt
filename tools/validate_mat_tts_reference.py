#!/usr/bin/env python3
"""Download Mat-TTS v1 and run its published ONNX reference inference.

This is a model/package gate, not a substitute for Android instrumentation tests.
It deliberately exercises the same INT8 artifacts intended for the APK.
"""
from __future__ import annotations

import math
import sys
import time
from pathlib import Path

import numpy as np
from huggingface_hub import snapshot_download


REPO_ID = "matreek/mat-tts-v1"
SAMPLE_TEXT = (
    "Проверка русской речи. Сегодня мы изучаем строение сердца, "
    "кровообращение и основные функции клапанов."
)


def main() -> int:
    root = Path(
        snapshot_download(
            repo_id=REPO_ID,
            allow_patterns=["inference_onnx.py", "onnx/encoder_int8.onnx",
                            "onnx/flow_int8.onnx", "onnx/vocos.onnx",
                            "onnx/voice.json", "onnx/stress.tsv"],
        )
    )
    sys.path.insert(0, str(root))
    from inference_onnx import MatchaRuOnnxTTS  # type: ignore

    engine = MatchaRuOnnxTTS(
        root / "onnx", precision="int8", provider="cpu", threads=4
    )
    started = time.perf_counter()
    audio = engine.synthesize(
        SAMPLE_TEXT, speaker="sveta", style="neutral",
        solver="midpoint", steps=8, cfg_scale=1.5, temperature=0.80,
    )
    elapsed = time.perf_counter() - started
    samples = np.asarray(audio, dtype=np.float32)
    if samples.ndim != 1 or samples.size < engine.sample_rate // 4:
        raise RuntimeError(f"Unexpected audio shape/length: {samples.shape}")
    if not np.isfinite(samples).all():
        raise RuntimeError("Synthesized audio contains NaN or infinity")
    peak = float(np.max(np.abs(samples)))
    if not math.isfinite(peak) or peak <= 1e-5 or peak > 10.0:
        raise RuntimeError(f"Unexpected audio peak: {peak}")
    duration = samples.size / engine.sample_rate
    print(
        f"Mat-TTS reference inference PASS: voice=sveta, "
        f"sample_rate={engine.sample_rate}, duration={duration:.2f}s, "
        f"elapsed={elapsed:.2f}s, peak={peak:.4f}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

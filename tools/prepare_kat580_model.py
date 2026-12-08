#!/usr/bin/env python3
"""Convert the Kat580 Piper model to the Sherpa-ONNX VITS package used by Konspekt."""

from __future__ import annotations

import argparse
import hashlib
import json
import tarfile
from pathlib import Path

import onnx


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def resolve_language(language_info: object) -> str:
    """Return the language label available in Piper's config schema."""
    if not isinstance(language_info, dict):
        raise ValueError("Kat580 language metadata is missing or invalid")
    # Sherpa passes this value to Piper phonemize as the voice/language id.
    # A display label such as "Russian" is not a valid eSpeak voice id.
    language = language_info.get("code") or language_info.get("name_english")
    if not isinstance(language, str) or not language.strip():
        raise ValueError("Kat580 language metadata has neither name_english nor code")
    return language.strip()


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", required=True, type=Path)
    parser.add_argument("--config", required=True, type=Path)
    parser.add_argument("--license", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()

    args.output.parent.mkdir(parents=True, exist_ok=True)
    config = json.loads(args.config.read_text(encoding="utf-8"))
    required = ("phoneme_id_map", "language", "espeak", "num_speakers", "audio")
    missing = [key for key in required if key not in config]
    if missing:
        raise SystemExit(f"Kat580 config is missing fields: {', '.join(missing)}")

    phoneme_map = config["phoneme_id_map"]
    if not isinstance(phoneme_map, dict) or not phoneme_map:
        raise SystemExit("Kat580 phoneme_id_map is empty or invalid")

    tokens_path = args.output.parent / "tokens.txt"
    used_ids: set[int] = set()
    with tokens_path.open("w", encoding="utf-8", newline="\n") as tokens:
        for phoneme, ids in phoneme_map.items():
            if not isinstance(ids, list) or not ids:
                raise SystemExit(f"Unexpected phoneme id mapping for {phoneme!r}: {ids!r}")
            token_id = int(ids[0])
            if token_id in used_ids:
                raise SystemExit(f"Duplicate phoneme token id: {token_id}")
            used_ids.add(token_id)
            tokens.write(f"{phoneme} {token_id}\n")

    sample_rate = int(config["audio"]["sample_rate"])
    speakers = int(config["num_speakers"])
    voice = str(config["espeak"]["voice"])
    try:
        language = resolve_language(config["language"])
    except ValueError as error:
        raise SystemExit(str(error)) from error
    if sample_rate != 22050 or speakers < 1 or not voice:
        raise SystemExit(
            f"Unexpected Kat580 model metadata: sample_rate={sample_rate}, "
            f"speakers={speakers}, voice={voice!r}"
        )

    model = onnx.load(str(args.model))
    onnx.checker.check_model(model)
    del model.metadata_props[:]
    metadata = {
        "model_type": "vits",
        "comment": "piper",
        "language": language,
        "voice": voice,
        "has_espeak": "1",
        "n_speakers": str(speakers),
        "sample_rate": str(sample_rate),
    }
    for key, value in metadata.items():
        item = model.metadata_props.add()
        item.key = key
        item.value = value
    onnx.save(model, str(args.model))

    model_hash = sha256(args.model)
    with tarfile.open(args.output, "w:bz2") as archive:
        archive.add(args.model, arcname="kat580/ru_RU-kat580-medium.onnx")
        archive.add(tokens_path, arcname="kat580/tokens.txt")
        hash_path = args.output.parent / "model.sha256"
        hash_path.write_text(model_hash + "\n", encoding="ascii")
        archive.add(hash_path, arcname="kat580/model.sha256")
        archive.add(args.license, arcname="kat580/LICENSE.txt")

    if args.output.stat().st_size < 40_000_000:
        raise SystemExit("Kat580 archive is unexpectedly small; refusing to publish it")

    print(f"Kat580 ONNX SHA-256: {model_hash}")
    print(f"Kat580 archive: {args.output} ({args.output.stat().st_size} bytes)")
    print(f"Metadata: language={language}, voice={voice}, sample_rate={sample_rate}, speakers={speakers}")


if __name__ == "__main__":
    main()

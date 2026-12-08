#!/usr/bin/env python3
"""Generate offline Russian study audio with Yandex SpeechKit API v1.

Required environment:
  YANDEX_IAM_TOKEN  IAM token with SpeechKit TTS access
  YANDEX_FOLDER_ID  folder ID with ai.speechkit-tts.user role

The script never changes source study JSON. It reads speech_manifest.json and
writes OGG/Opus files plus speech_audio_manifest.json into the Android assets.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request
import urllib.error
from pathlib import Path
from typing import Iterable

API_URL = "https://tts.api.cloud.yandex.net/speech/v1/tts:synthesize"
DEFAULT_VOICE = "jane"
MAX_TEXT_CHARS = 4_300
RETRIES = 5


def split_text(text: str, limit: int = MAX_TEXT_CHARS) -> list[str]:
    if limit < 100:
        raise ValueError("limit must be at least 100 characters")
    normalized = re.sub(r"[ \t]+", " ", text.replace("\r\n", "\n")).strip()
    if not normalized:
        return []
    paragraphs = [p.strip() for p in re.split(r"\n\s*\n", normalized) if p.strip()]
    chunks: list[str] = []
    current = ""

    def push(value: str) -> None:
        if value.strip():
            chunks.append(value.strip())

    for paragraph in paragraphs:
        remaining = paragraph
        while len(remaining) > limit:
            cut = remaining.rfind(" ", 0, limit + 1)
            if cut < limit // 2:
                cut = remaining.rfind(". ", 0, limit + 1)
                if cut >= limit // 2:
                    cut += 1
            if cut < limit // 2:
                cut = limit
            piece, remaining = remaining[:cut].strip(), remaining[cut:].strip()
            if current:
                push(current)
                current = ""
            push(piece)
        if current and len(current) + 2 + len(remaining) > limit:
            push(current)
            current = ""
        current = f"{current}\n\n{remaining}".strip() if current else remaining
    push(current)
    if any(len(part) > limit for part in chunks):
        raise AssertionError("text splitter produced an oversized chunk")
    return chunks


def entry_text(entry: dict) -> str:
    question = str(entry.get("question", "")).strip()
    answer = str(entry.get("answer", "")).strip()
    if not question or not answer:
        raise ValueError(f"{entry.get('id', '<unknown>')}: question or answer is empty")
    return f"Вопрос {entry.get('number', '')}. {question}\n\nОтвет.\n{answer}".strip()


def synthesize(text: str, token: str, folder_id: str, voice: str) -> bytes:
    form = urllib.parse.urlencode({
        "text": text,
        "lang": "ru-RU",
        "voice": voice,
        "format": "oggopus",
        "sampleRateHertz": "48000",
    }).encode("utf-8")
    request = urllib.request.Request(
        API_URL,
        data=form,
        headers={
            "Authorization": f"Bearer {token}",
            "x-folder-id": folder_id,
            "Content-Type": "application/x-www-form-urlencoded",
            "User-Agent": "Konspekt-Offline-Audio/1.0",
        },
        method="POST",
    )
    for attempt in range(RETRIES):
        try:
            with urllib.request.urlopen(request, timeout=90) as response:
                audio = response.read()
            if len(audio) < 128:
                raise RuntimeError("SpeechKit returned an empty or truncated audio response")
            # Ogg pages begin with the ASCII capture pattern OggS.
            if not audio.startswith(b"OggS"):
                raise RuntimeError("SpeechKit response is not an OGG audio stream")
            return audio
        except urllib.error.HTTPError as error:
            detail = error.read(1200).decode("utf-8", "replace").strip()
            if error.code not in (429, 500, 502, 503, 504) or attempt == RETRIES - 1:
                raise RuntimeError(
                    f"SpeechKit HTTP {error.code}: {detail or error.reason}"
                ) from error
            time.sleep(min(2 ** attempt, 20))
        except (urllib.error.URLError, TimeoutError) as error:
            if attempt == RETRIES - 1:
                raise RuntimeError(f"SpeechKit connection failed: {error}") from error
            time.sleep(min(2 ** attempt, 20))
    raise RuntimeError("SpeechKit synthesis failed after retries")


def load_manifest(path: Path) -> dict:
    data = json.loads(path.read_text(encoding="utf-8"))
    entries = data.get("entries")
    if data.get("schemaVersion") != 1 or not isinstance(entries, list):
        raise ValueError("Unsupported or malformed speech_manifest.json")
    if len(entries) != data.get("counts", {}).get("totalAudioEntries"):
        raise ValueError("Manifest entry count does not match declared total")
    ids = [item.get("id") for item in entries]
    if len(ids) != len(set(ids)) or any(not item for item in ids):
        raise ValueError("Manifest contains missing or duplicate entry IDs")
    return data


def generate(manifest_path: Path, output_dir: Path, token: str, folder_id: str,
             voice: str, preview: bool = False) -> dict:
    manifest = load_manifest(manifest_path)
    entries = manifest["entries"][:1] if preview else manifest["entries"]
    audio_dir = output_dir / "speech"
    audio_dir.mkdir(parents=True, exist_ok=True)
    result = {
        "schemaVersion": 1,
        "provider": "Yandex SpeechKit API v1",
        "language": "ru-RU",
        "voice": voice,
        "format": "oggopus",
        "offlinePlayback": True,
        "sourceManifest": "speech_manifest.json",
        "entries": [],
    }
    for index, entry in enumerate(entries, start=1):
        item_id = entry["id"]
        safe_id = re.sub(r"[^a-zA-Z0-9._-]", "_", item_id)
        parts = split_text(entry_text(entry))
        part_files = []
        for part_index, part in enumerate(parts, start=1):
            filename = f"{safe_id}.{part_index:02d}.ogg"
            destination = audio_dir / filename
            if not destination.is_file() or destination.stat().st_size < 128:
                audio = synthesize(part, token, folder_id, voice)
                temp = destination.with_suffix(".ogg.tmp")
                temp.write_bytes(audio)
                temp.replace(destination)
            part_files.append(f"speech/{filename}")
        result["entries"].append({
            "id": item_id,
            "source": entry["source"],
            "kind": entry["kind"],
            "parts": part_files,
        })
        print(f"[{index}/{len(entries)}] {item_id}: {len(parts)} audio part(s)")
    result_path = output_dir / ("speech_preview_manifest.json" if preview else "speech_audio_manifest.json")
    result_path.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate Konspekt offline study audio")
    parser.add_argument("--manifest", type=Path, default=Path("app/src/main/assets/speech_manifest.json"))
    parser.add_argument("--output", type=Path, default=Path("app/src/main/assets"))
    parser.add_argument("--voice", default=DEFAULT_VOICE, choices=("jane", "omazh"))
    parser.add_argument("--preview", action="store_true", help="Generate only the first entry for a voice check")
    args = parser.parse_args()
    token = os.environ.get("YANDEX_IAM_TOKEN", "").strip()
    folder_id = os.environ.get("YANDEX_FOLDER_ID", "").strip()
    if not token or not folder_id:
        print("Set YANDEX_IAM_TOKEN and YANDEX_FOLDER_ID environment variables.", file=sys.stderr)
        return 2
    try:
        result = generate(args.manifest, args.output, token, folder_id, args.voice, args.preview)
    except Exception as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print(f"Done: {len(result['entries'])} entry audio item(s), voice={args.voice}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

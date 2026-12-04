#!/usr/bin/env python3
"""Analyze a captured WAV file: effective bit-depth grid, per-channel levels,
clipping, digital silence and header consistency. Standard library only.

Usage: python scripts/analyze-wav.py <file.wav> [--max-seconds 60]

A detected 16-bit grid is conclusive. "none" is not proof of 24-bit capture:
resampling or gain applied in float removes the grid.
"""
import argparse
import array
import math
import os
import struct
import sys

FORMAT_PCM, FORMAT_FLOAT, FORMAT_EXTENSIBLE = 1, 3, 0xFFFE
UNKNOWN_SIZES = (0, 0xFFFFFFFF)


class WavError(Exception):
    pass


def read_header(f, file_size):
    """Return (fmt dict, data offset, declared data size) by walking RIFF chunks."""
    riff = f.read(12)
    if len(riff) < 12 or riff[:4] not in (b"RIFF", b"RF64") or riff[8:12] != b"WAVE":
        raise WavError("not a RIFF/WAVE file")
    fmt = None
    while True:
        head = f.read(8)
        if len(head) < 8:
            raise WavError("no data chunk found")
        chunk_id, size = head[:4], struct.unpack("<I", head[4:])[0]
        if chunk_id == b"fmt ":
            body = f.read(size + (size & 1))
            if size < 16 or len(body) < 16:
                raise WavError("fmt chunk too short")
            tag, channels, rate, _, _, bits = struct.unpack("<HHIIHH", body[:16])
            if tag == FORMAT_EXTENSIBLE and size >= 26:
                tag = struct.unpack("<H", body[24:26])[0]
            fmt = {"tag": tag, "channels": channels, "rate": rate, "bits": bits}
        elif chunk_id == b"data":
            if fmt is None:
                raise WavError("data chunk before fmt chunk")
            return fmt, f.tell(), size
        else:
            f.seek(size + (size & 1), os.SEEK_CUR)
        if f.tell() >= file_size:
            raise WavError("no data chunk found")


def decode(raw, fmt):
    """Return (samples as floats in [-1, 1], integer samples or None)."""
    tag, bits = fmt["tag"], fmt["bits"]
    if tag == FORMAT_FLOAT and bits == 32:
        samples = array.array("f")
        samples.frombytes(raw)
        if sys.byteorder == "big":
            samples.byteswap()
        return samples, None
    if tag == FORMAT_PCM and bits in (16, 32):
        ints = array.array("h" if bits == 16 else "i")
        ints.frombytes(raw)
        if sys.byteorder == "big":
            ints.byteswap()
    elif tag == FORMAT_PCM and bits == 24:
        ints = [int.from_bytes(raw[i:i + 3], "little", signed=True) for i in range(0, len(raw), 3)]
    else:
        raise WavError(f"unsupported format tag={tag} bits={bits}")
    scale = float(1 << (bits - 1))
    return [v / scale for v in ints], ints


def detect_grid(samples, ints, bits):
    """Smallest of 16/24 whose quantisation grid contains every sample. All-zero audio has no grid."""
    if not any(samples):
        return "n/a (silent)"
    if ints is not None:
        for depth in (16, 24):
            if depth >= bits:
                break
            mask = (1 << (bits - depth)) - 1
            if all((v & mask) == 0 for v in ints):
                return f"{depth}-bit"
        return f"{bits}-bit"
    for depth in (16, 24):
        scale = float(1 << (depth - 1))
        if all((v * scale).is_integer() for v in samples):
            return f"{depth}-bit"
    return "none"


def db(value):
    return f"{20 * math.log10(value):.2f}" if value > 0 else "-inf"


def channel_stats(samples, ints, bits):
    """Integer PCM clips at its own rails (+32767 is full scale for 16-bit); float clips at +-1.0."""
    count = len(samples)
    if count == 0:
        return None
    peak = max(max(samples), -min(samples))
    mean = math.fsum(samples) / count
    rms = math.sqrt(math.fsum(v * v for v in samples) / count)
    if ints is not None:
        top, bottom = (1 << (bits - 1)) - 1, -(1 << (bits - 1))
        clipped = sum(1 for v in ints if v >= top or v <= bottom)
    else:
        clipped = sum(1 for v in samples if v >= 1.0 or v <= -1.0)
    return {"peak": peak, "rms": rms, "dc": mean, "clipped": clipped, "silent": peak == 0.0}


CHUNK_ID_BYTES = frozenset(b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789 ")


def is_chunk_header(head, room):
    """True for 8 bytes that read as a RIFF chunk header (alphanumeric id, size that fits in [room])."""
    if len(head) < 8 or not all(c in CHUNK_ID_BYTES for c in head[:4]):
        return False
    return struct.unpack("<I", head[4:])[0] <= room - 8


def analyze(path, max_seconds):
    file_size = os.path.getsize(path)
    with open(path, "rb") as f:
        fmt, offset, declared = read_header(f, file_size)
        frame_bytes = fmt["channels"] * fmt["bits"] // 8
        if frame_bytes == 0 or fmt["rate"] == 0:
            raise WavError("invalid fmt chunk (zero channels, bits or rate)")
        actual = file_size - offset
        # Bytes past the declared data are either another chunk (LIST, id3: not audio) or audio a
        # killed recorder wrote after its last header update (the header is stale).
        header_ok = declared not in UNKNOWN_SIZES and declared <= actual
        if header_ok and declared < actual:
            start = offset + declared + (declared & 1)
            f.seek(start)
            header_ok = is_chunk_header(f.read(8), file_size - start)
            f.seek(offset)
        usable = declared if header_ok else actual
        usable -= usable % frame_bytes
        want = min(usable, int(max_seconds * fmt["rate"]) * frame_bytes)
        raw = f.read(want)
    raw = raw[:len(raw) - len(raw) % frame_bytes]
    samples, ints = decode(raw, fmt)
    kind = "float" if fmt["tag"] == FORMAT_FLOAT else "pcm"
    print(f"file={os.path.basename(path)}")
    print(f"format={kind}{fmt['bits']} rate={fmt['rate']} channels={fmt['channels']}")
    print(f"duration_s={usable / frame_bytes / fmt['rate']:.3f} analyzed_s={len(raw) / frame_bytes / fmt['rate']:.3f}")
    print(f"header_ok={'yes' if header_ok else 'no'} declared_bytes={declared} actual_bytes={actual}"
          f" trailing_bytes={actual - declared if header_ok else 0}")
    if not samples:
        print("grid=n/a (no audio data)")
        return 1
    print(f"grid={detect_grid(samples, ints, fmt['bits'])}")
    for ch in range(fmt["channels"]):
        channel_ints = ints[ch::fmt["channels"]] if ints is not None else None
        s = channel_stats(samples[ch::fmt["channels"]], channel_ints, fmt["bits"])
        print(f"ch{ch + 1} peak_dbfs={db(s['peak'])} rms_dbfs={db(s['rms'])} dc={s['dc']:.6f} "
              f"clipped={s['clipped']} silent={'yes' if s['silent'] else 'no'}")
    return 0 if header_ok else 2


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("path")
    parser.add_argument("--max-seconds", type=float, default=60.0, help="analyze at most this much audio (default 60)")
    args = parser.parse_args()
    if args.max_seconds <= 0:
        parser.error("--max-seconds must be positive")
    try:
        return analyze(args.path, args.max_seconds)
    except (WavError, OSError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

"""Tests for analyze-wav.py on generated files. Run: python -m unittest discover -s scripts"""
import contextlib
import importlib.util
import io
import math
import os
import struct
import tempfile
import unittest

_SPEC = importlib.util.spec_from_file_location("analyze_wav", os.path.join(os.path.dirname(__file__), "analyze-wav.py"))
analyze_wav = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(analyze_wav)

RATE = 48000


def wav_bytes(data, channels=2, bits=16, tag=1, declared=None, trailing=b""):
    fmt = struct.pack("<HHIIHH", tag, channels, RATE, RATE * channels * bits // 8, channels * bits // 8, bits)
    size = len(data) if declared is None else declared
    body = b"WAVE" + b"fmt " + struct.pack("<I", len(fmt)) + fmt + b"data" + struct.pack("<I", size) + data + trailing
    return b"RIFF" + struct.pack("<I", len(body)) + body


def pcm16(frames):
    return b"".join(struct.pack("<hh", left, right) for left, right in frames)


def pcm24(values):
    return b"".join(v.to_bytes(3, "little", signed=True) for v in values)


class AnalyzeWavTest(unittest.TestCase):
    def run_on(self, content):
        fd, path = tempfile.mkstemp(suffix=".wav")
        with os.fdopen(fd, "wb") as f:
            f.write(content)
        self.addCleanup(os.remove, path)
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = analyze_wav.analyze(path, 60)
        return code, dict(kv.split("=", 1) for line in out.getvalue().splitlines() for kv in line.split(" ") if "=" in kv), out.getvalue()

    def test_positive_full_scale_counts_as_clipped(self):
        frames = [(32767, -20000)] * 100 + [(1000, 1000)] * 100
        _, _, text = self.run_on(wav_bytes(pcm16(frames)))
        self.assertIn("ch1 peak_dbfs=-0.00", text)
        self.assertRegex(text, r"ch1 .*clipped=100 ")
        self.assertRegex(text, r"ch2 .*clipped=0 ")

    def test_negative_full_scale_counts_as_clipped(self):
        _, _, text = self.run_on(wav_bytes(pcm16([(-32768, 0)] * 10)))
        self.assertRegex(text, r"ch1 .*clipped=10 ")

    def test_silent_24_bit_file_has_no_grid(self):
        _, fields, _ = self.run_on(wav_bytes(pcm24([0] * 200), bits=24))
        self.assertEqual("n/a", fields["grid"])

    def test_silent_float_file_has_no_grid(self):
        _, _, text = self.run_on(wav_bytes(struct.pack("<200f", *([0.0] * 200)), bits=32, tag=3))
        self.assertIn("grid=n/a (silent)", text)

    def test_16_bit_values_in_24_bit_file_show_the_16_bit_grid(self):
        _, fields, _ = self.run_on(wav_bytes(pcm24([v << 8 for v in range(-100, 100)]), bits=24))
        self.assertEqual("16-bit", fields["grid"])

    def test_trailing_chunk_is_not_analysed_as_audio(self):
        frames = [(int(16384 * math.sin(i / 10)), 0) for i in range(3600)]
        data = pcm16(frames)
        listing = b"LIST" + struct.pack("<I", 8192) + b"\x7f" * 8192
        code, fields, _ = self.run_on(wav_bytes(data, trailing=listing))
        self.assertEqual(0, code)
        self.assertEqual("yes", fields["header_ok"])
        self.assertEqual(f"{3600 / RATE:.3f}", fields["duration_s"])
        self.assertEqual(str(len(listing)), fields["trailing_bytes"])

    def test_stale_header_uses_the_whole_file(self):
        data = pcm16([(1000, -1000)] * 4800)
        code, fields, _ = self.run_on(wav_bytes(data, declared=400))
        self.assertEqual(2, code)
        self.assertEqual("no", fields["header_ok"])
        self.assertEqual(f"{4800 / RATE:.3f}", fields["duration_s"])

    def test_truncated_fmt_chunk_is_a_clean_error(self):
        content = b"RIFF" + struct.pack("<I", 16) + b"WAVE" + b"fmt " + struct.pack("<I", 16) + b"\x01\x00"
        fd, path = tempfile.mkstemp(suffix=".wav")
        with os.fdopen(fd, "wb") as f:
            f.write(content)
        self.addCleanup(os.remove, path)
        with self.assertRaises(analyze_wav.WavError):
            analyze_wav.analyze(path, 60)


if __name__ == "__main__":
    unittest.main()

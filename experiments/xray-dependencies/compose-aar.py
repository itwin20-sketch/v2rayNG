"""Combine the baseline Android data and Java bindings with the patched ARM64 Xray core."""

from pathlib import Path
import sys
from zipfile import ZipFile

baseline, patched, output = map(Path, sys.argv[1:])
native = "jni/arm64-v8a/libgojni.so"

with ZipFile(baseline) as original, ZipFile(patched) as replacement:
    core = replacement.read(native)
    original.getinfo(native)
    with ZipFile(output, "x") as candidate:
        for entry in original.infolist():
            candidate.writestr(entry, core if entry.filename == native else original.read(entry))

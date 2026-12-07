#!/usr/bin/env python3
"""Check the StrategyArguments regexes with ICU, the engine Android uses."""
import ctypes
import ctypes.util
from pathlib import Path
import re

library = ctypes.CDLL(ctypes.util.find_library("icui18n"))
version = re.search(r"\.so\.(\d+)", library._name)
suffix = f"_{version.group(1)}" if version else ""
compile_regex = getattr(library, f"uregex_open{suffix}")
compile_regex.restype = ctypes.c_void_p
compile_regex.argtypes = [ctypes.c_void_p, ctypes.c_int32, ctypes.c_uint32, ctypes.c_void_p, ctypes.POINTER(ctypes.c_int32)]
close_regex = getattr(library, f"uregex_close{suffix}")
close_regex.argtypes = [ctypes.c_void_p]
root = Path(__file__).resolve().parents[1]
source = (root / "app/src/main/java/io/github/romanvht/byedpi/lab/StrategyArguments.kt").read_text()
patterns = re.findall(r'Regex\("((?:\\.|[^"\\])*)"\)', source)
assert len(patterns) == 2, patterns
for kotlin_pattern in patterns:
    pattern = kotlin_pattern.replace("\\\\", "\\")
    data = pattern.encode("utf-16-le")
    status = ctypes.c_int32(0)
    compiled = compile_regex(data, len(data) // 2, 0, None, ctypes.byref(status))
    assert compiled and status.value <= 0, (pattern, status.value)
    close_regex(compiled)
print("StrategyArguments: both patterns accepted by ICU")

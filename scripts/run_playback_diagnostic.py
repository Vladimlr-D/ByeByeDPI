#!/usr/bin/env python3
"""Offline controlled player: decode real UHD, present with SDL, observe timing."""
import ctypes as C
import ctypes.util
from dataclasses import asdict
import hashlib
import json
import os
from pathlib import Path
import queue
import re
import subprocess
import tempfile
import threading
import time

from playback_diagnostic import Observation, STALL_SECONDS, TARGET_SECONDS, classify

WIDTH, HEIGHT, FPS = 320, 180, 5
SIZE = WIDTH * HEIGHT * 3
META = re.compile(rb"\bn:\s*(\d+).*?\bpts_time:([\d.]+).*?\bs:(\d+)x(\d+)")


class Surface:
    """Headless software presentation, not a physical-display witness."""
    def __init__(self):
        os.environ["SDL_VIDEODRIVER"] = "dummy"
        self.lib = C.CDLL(ctypes.util.find_library("SDL2-2.0") or "libSDL2-2.0.so.0")
        ptr, i, u = C.c_void_p, C.c_int, C.c_uint32

        def api(name, out, *args):
            fn = getattr(self.lib, "SDL_" + name)
            fn.restype, fn.argtypes = out, args
            return fn

        self.init = api("Init", i, u)
        self.quit = api("Quit", None)
        create = api("CreateWindow", ptr, C.c_char_p, i, i, i, i, u)
        self.destroy = api("DestroyWindow", None, ptr)
        get_surface = api("GetWindowSurface", ptr, ptr)
        self.from_pixels = api("CreateRGBSurfaceFrom", ptr, ptr, i, i, i, i, u, u, u, u)
        self.free = api("FreeSurface", None, ptr)
        self.blit = api("UpperBlit", i, ptr, ptr, ptr, ptr)
        self.present = api("UpdateWindowSurface", i, ptr)
        if self.init(0x20):
            raise RuntimeError("SDL dummy video initialization failed")
        self.window = create(b"Offline playback diagnostic", 0, 0, WIDTH, HEIGHT, 0x8)
        self.surface = get_surface(self.window) if self.window else None
        if not self.surface:
            self.close()
            raise RuntimeError("SDL window surface unavailable")

    def draw(self, rgb):
        pixels = C.create_string_buffer(rgb)
        frame = self.from_pixels(pixels, WIDTH, HEIGHT, 24, WIDTH * 3,
                                 0xFF, 0xFF00, 0xFF0000, 0)
        if not frame:
            raise RuntimeError("SDL frame surface unavailable")
        try:
            if self.blit(frame, None, self.surface, None) or self.present(self.window):
                raise RuntimeError("SDL frame presentation failed")
        finally:
            self.free(frame)

    def close(self):
        if self.window:
            self.destroy(self.window)
        self.quit()


def make_clip(path):
    subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-f", "lavfi", "-i",
                    f"testsrc2=s=320x180:r={FPS}", "-t", str(TARGET_SECONDS + 4),
                    "-vf", "scale=3840:2160:flags=neighbor", "-c:v", "libx264",
                    "-threads", "4", "-preset", "ultrafast", "-crf", "30",
                    "-pix_fmt", "yuv420p", str(path)], check=True, timeout=120)


def play(path, screen, *, inject_starvation=False, stop_after=TARGET_SECONDS + 2):
    frames, meta = queue.Queue(1), queue.Queue()
    finish = threading.Event()
    command = ["ffmpeg", "-nostdin", "-v", "info", "-protocol_whitelist", "file,pipe",
               "-threads", "4", "-i", str(path), "-an", "-sn", "-dn", "-filter_threads", "1",
               "-vf", f"showinfo,scale={WIDTH}:{HEIGHT}", "-fps_mode", "passthrough",
               "-threads", "1", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"]
    with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.PIPE) as proc:
        def read_metadata():
            for line in proc.stderr:
                if hit := META.search(line):
                    n, pts, w, h = hit.groups()
                    meta.put((int(n), float(pts), int(w), int(h)))
            meta.put(None)

        def put(item):
            while not finish.is_set():
                try:
                    frames.put(item, timeout=.1)
                    return
                except queue.Full:
                    pass

        def read_frames():
            while not finish.is_set():
                rgb = proc.stdout.read(SIZE)
                if len(rgb) != SIZE:
                    break
                record = meta.get()
                if record is None:
                    break
                if inject_starvation and record[0] == 15 and finish.wait(2.5):
                    return
                put((record, rgb))
            put(None)

        readers = [threading.Thread(target=job, daemon=True) for job in (read_metadata, read_frames)]
        for reader in readers:
            reader.start()
        first = previous = None
        count, stalls, max_gap, lower, valid = 0, 0, 0.0, False, True
        wait_deadline = time.monotonic() + 10
        try:
            while time.monotonic() < wait_deadline:
                remaining = wait_deadline - time.monotonic()
                # Measure queue starvation, not elapsed time in a manual pause or in rendering.
                requested = time.monotonic()
                try:
                    item = frames.get(timeout=max(0, remaining))
                except queue.Empty:
                    break
                waited = time.monotonic() - requested
                if item is None:
                    valid = False
                    break
                (index, pts, w, h), rgb = item
                if index != count or (previous and abs(pts - previous[0] - 1 / FPS) > .005):
                    valid = False
                    break
                if previous:
                    time.sleep(max(0, previous[1] + 1/FPS - time.monotonic()))
                screen.draw(rgb)
                observed = time.monotonic()
                if first is None:
                    first = (pts, observed, w, h)
                    wait_deadline = observed + stop_after
                elif previous:
                    gap = observed - previous[1]
                    max_gap = max(max_gap, gap)
                    if waited >= STALL_SECONDS and gap >= STALL_SECONDS:
                        stalls += 1
                    elif gap >= STALL_SECONDS:
                        valid = False  # A delayed renderer/host is not a buffer witness.
                    lower |= w < 3840 or h < 2160
                count += 1
                previous = (pts, observed)
                if first and (stalls or min(pts - first[0], observed - first[1]) >= TARGET_SECONDS
                              or not valid):
                    break
        finally:
            finish.set()
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()
            for reader in readers:
                reader.join(timeout=3)
    media, wall = (previous[0] - first[0], previous[1] - first[1]) if first else (0., 0.)
    observation = Observation(bool(first and first[2] >= 3840 and first[3] >= 2160),
                              media, wall, stalls, lower, valid and first is not None)
    return dict(observation=asdict(observation), outcomes=classify(observation), presented_frames=count,
                first_decoded_size=list(first[2:]) if first else None, longest_frame_gap_seconds=max_gap)


def main():
    result = {"source": "LOCAL_CONTROLLED_PLAYER", "qualifiedApplicationEvidence": False,
              "strategyBound": False, "eligibleForMemory": False,
              "target_seconds": TARGET_SECONDS, "minimum_buffer_wait_seconds": STALL_SECONDS,
              "source_fps": FPS, "renderer": "SDL dummy surface"}
    with tempfile.TemporaryDirectory() as work:
        clip = Path(work) / "controlled.mp4"
        make_clip(clip)
        with clip.open("rb") as file:
            result["fixture_sha256"] = hashlib.file_digest(file, "sha256").hexdigest()
        screen = Surface()
        try:
            runs = {}
            for name, options in [
                ("interrupted_observation", {"stop_after": 5}),
                ("induced_buffer_starvation", {"inject_starvation": True}),
                ("stable_180_seconds", {}),
            ]:
                runs[name] = play(clip, screen, **options)
                print(json.dumps({name: runs[name]}), flush=True)
            result["runs"] = runs
        finally:
            screen.close()
    print(json.dumps(result), flush=True)
    expected = {"interrupted_observation": ("PASS", "UNKNOWN"),
                "induced_buffer_starvation": ("PASS", "STALLED"),
                "stable_180_seconds": ("PASS", "PASS")}
    return int(any(runs[name]["outcomes"] != outcome for name, outcome in expected.items()))


if __name__ == "__main__":
    raise SystemExit(main())

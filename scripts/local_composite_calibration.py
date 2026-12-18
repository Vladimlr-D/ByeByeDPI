"""Isolated calibration for the local scoring reference, no IP or app integration."""
from fractions import Fraction
import json
from socket import socketpair
from threading import Thread
from time import monotonic_ns, sleep
from uuid import uuid4

from local_composite_score import assess, fixture, SESSIONS

MARGIN = Fraction(2)  # pilot practical margin, fixed before observation
AA_BLOCKS = 8


def timed_exchange(delay):
    token = uuid4().bytes
    a, b = socketpair()
    with a, b:
        a.settimeout(3)
        b.settimeout(3)

        def exact(sock, n):
            data = b""
            while len(data) < n:
                part = sock.recv(n - len(data))
                if not part:
                    raise RuntimeError("local response incomplete")
                data += part
            return data

        def responder():
            request = exact(b, len(token))
            sleep(delay)
            b.sendall(request[::-1])

        thread = Thread(target=responder)
        thread.start()
        try:
            start = monotonic_ns()
            a.sendall(token)
            received = exact(a, len(token))
            elapsed_ms = (monotonic_ns() - start) // 1_000_000
            assert received == token[::-1]
        finally:
            thread.join(4)
            assert not thread.is_alive()
        return elapsed_ms


def actual_profile(open_times):
    from dataclasses import replace
    slots = fixture()
    timings = dict(zip(SESSIONS, open_times, strict=True))
    for slot in slots:
        if slot.observation.operation == "open":
            yield replace(slot, milliseconds=timings[slot.observation.session])
        else:
            timed_exchange(0)  # also verified, outside speed metric
            yield slot


def pair(delays, block):
    arms = [[], []]
    for session in range(len(SESSIONS)):
        order = (0, 1) if (session + block) % 2 == 0 else (1, 0)
        for arm in order:
            arms[arm].append(timed_exchange(delays[arm]))
    scores = [assess(actual_profile(x))["percent"] for x in arms]
    assert all(x is not None for x in scores)
    return scores[0] - scores[1]


def fault_panels():
    cases = {
        "one_partial": [("a", "read")],
        "one_total": [("a", "open"), ("a", "read")],
        "two_partial": [("a", "open"), ("b", "read")],
        "two_total": [("a", "open"), ("a", "read"), ("b", "open"), ("b", "read")],
    }
    out = {}
    for case, failures in cases.items():
        r = assess(fixture(failures))
        per_session = sorted(100 - 50 * sum(s == session for s, _ in failures) for session in SESSIONS)
        bottom_two = Fraction(sum(per_session[:2]), 2)
        alternative = r["percent"] + (bottom_two - r["stability"]) / 4
        out[case] = [r["functions"], r["stability"], bottom_two, r["percent"], alternative]
    assert out["one_total"][3:] == [60, Fraction(145, 2)]
    assert out["two_partial"][3:] == [Fraction(145, 2), Fraction(145, 2)]
    assert out["two_total"][3:] == [45, 45]
    return out


if __name__ == "__main__":
    aa = [pair((.225, .225), i) for i in range(AA_BLOCKS)]
    ab = [pair((.225, .650), i) for i in range(2)]
    assert all(x > MARGIN for x in ab), "positive control not separated"
    print(json.dumps({"aa_blocks": len(aa), "aa_ties_exact": sum(d == 0 for d in aa),
                      "aa_within_pilot_margin": sum(abs(d) <= MARGIN for d in aa),
                      "aa_delta_points": aa, "ab_delta_points": ab,
                      "faults": fault_panels()}, default=float, indent=2))

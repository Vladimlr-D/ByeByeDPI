"""Independent local rating check; Unix socket pairs only, no app or network integration."""
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from fractions import Fraction
import json
from socket import socketpair
from time import monotonic_ns, sleep
from uuid import uuid4

ROUNDS = 4
MAX_SPAN = Fraction(2)
# D = deny opening, R = changed reading content, F = both, X = no complete reply.
PANELS = (
    ("fast", 20, ". . . . ."),
    ("slow", 650, ". . . . ."),
    ("split", 20, ". D . . R"),
    ("full", 20, ". F . . ."),
    ("full_plus_slow", 650, ". F . . ."),
    ("two_full", 20, ". F . F ."),
    ("none_worked", 20, "F F F F F"),
    ("missing_reply", 20, ". X . . ."),
)


@dataclass(frozen=True)
class Observation:
    token: bytes
    opened: bool
    read: bool
    milliseconds: int


def receive(sock, length):
    result = bytearray()
    while len(result) < length:
        chunk = sock.recv(length - len(result))
        if not chunk:
            raise EOFError
        result.extend(chunk)
    return bytes(result)


def exchange(executor, delay, outcome):
    token = uuid4().bytes
    client, server = socketpair()
    with client, server:
        client.settimeout(3)
        server.settimeout(3)

        def reply():
            requested = receive(server, len(token))
            assert requested == token
            sleep(delay / 1000)
            if outcome != "X":
                header = b"NO" if outcome in "DF" else b"OK"
                body = requested if outcome in "RF" else requested[::-1]
                server.sendall(header + requested + body)
            server.shutdown(1)

        future = executor.submit(reply)
        try:
            start = monotonic_ns()
            client.sendall(token)
            header = receive(client, len(token) + 2)
            elapsed_ms = (monotonic_ns() - start + 999999) // 1_000_000
            body = receive(client, len(token))
            assert client.recv(1) == b""
            return Observation(token, header == b"OK" + token, body == token[::-1], elapsed_ms)
        except EOFError:
            if outcome != "X":
                raise
            return None
        finally:
            future.result(timeout=4)


def assess(rows):
    coverage = sum(row is not None for row in rows)
    full = [i + 1 for i, row in enumerate(rows) if row is not None and not (row.opened or row.read)]
    faults = sum((not row.opened) + (not row.read) for row in rows if row is not None)
    if coverage != 5 or len({row.token for row in rows}) != 5:
        return (None, None, coverage, full, faults)
    passed = sorted(row.opened + row.read for row in rows)
    functions = 10 * sum(passed)
    speed = Fraction(sum(1000 - max(200, min(1000, row.milliseconds))
                         for row in rows if row.opened), 40)
    def score(stability):
        return (60 * functions + 25 * stability + 15 * speed) / 100
    return (score(50 * passed[0]), score(25 * sum(passed[:2])), coverage, full, faults)


def run():
    data = {name: [] for name, *_ in PANELS}
    observed = set()
    with ThreadPoolExecutor(max_workers=1) as executor:
        for i in range(ROUNDS):
            panels = PANELS if i % 2 == 0 else PANELS[::-1]
            for name, delay, slots in panels:
                cases = slots.split()
                cases = cases[i:] + cases[:i]
                rows = [exchange(executor, delay, outcome) for outcome in cases]
                fresh = {row.token for row in rows if row}
                assert len(fresh) == sum(row is not None for row in rows) and not (fresh & observed)
                observed |= fresh
                for expected, row in zip(cases, rows, strict=True):
                    if expected == "X":
                        assert row is None
                    else:
                        assert (row.opened, row.read) == (expected not in "DF", expected not in "RF")
                rating = assess(rows)
                assert [cases[idx-1] for idx in rating[3]] == ["F"] * cases.count("F")
                data[name].append(rating)
    for i in range(ROUNDS):
        fast, slow, split, full, mixed, repeated, zero, missing = [
            data[name][i] for name, *_ in PANELS
        ]
        assert all(fast[m] > slow[m] > split[m] >= full[m] > mixed[m] > repeated[m] > zero[m]
                   for m in (0, 1))
        assert split[:2] == (Fraction(145, 2), Fraction(145, 2))
        assert full[:2] == (60, Fraction(145, 2))
        assert repeated[:2] == (45, 45)
        assert zero[:2] == (0, 0) and zero[2] == 5
        assert missing[:2] == (None, None) and missing[2:] == (4, [], 0)
    # The copied nonce is an invalid duplicate even when all other fields look valid.
    replay = Observation(b"same", True, True, 20)
    assert assess([replay] * 5)[:2] == (None, None)
    result = {}
    for name, entries in data.items():
        first, second = ([x[k] for x in entries if x[k] is not None] for k in (0, 1))
        assert all(max(v) - min(v) <= MAX_SPAN for v in (first, second) if v)
        result[name] = {"worst_session_range": [min(first), max(first)] if first else None,
                        "bottom_two_range": [min(second), max(second)] if second else None,
                        "observed_sessions_per_run": entries[0][2], "full_failures_per_run": len(entries[0][3]),
                        "failed_operations_per_run": entries[0][4]}
    return {"rounds": ROUNDS, "profile_runs": len(PANELS) * ROUNDS,
            "sessions_started": len(PANELS) * ROUNDS * 5,
            "sessions_observed": len(observed), "max_span_allowed_pp": MAX_SPAN, "profiles": result}


if __name__ == "__main__":
    print(json.dumps(run(), default=lambda x: round(float(x), 6), ensure_ascii=False, indent=2))

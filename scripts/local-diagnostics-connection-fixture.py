#!/usr/bin/env python3
"""Check connection attribution on an owned loopback listener.

Standalone fixture: no Android, native worker, external host, or application
protocol. The markers are synthetic. Ports and bytes are never reported.

    python3 scripts/local-diagnostics-connection-fixture.py
"""

import socket
import unittest
from contextlib import contextmanager
from dataclasses import dataclass

HOST = "127.0.0.1"
TIMEOUT = 2.0
EXPECTED = b"fixture: expected"
UNEXPECTED = b"fixture: unexpected"
MAX_BYTES = 64


@dataclass(frozen=True)
class Endpoint:
    # Rows are comparable only in the same live fixture. A tuple is not a
    # durable ID across reconnects, and an intermediary can split a TCP flow.
    source: tuple
    destination: tuple


def attribution(sent, received):
    if sent is None or received is None:
        return "UNKNOWN"
    return "SAME_CONNECTION" if sent == received else "DIFFERENT_CONNECTION"


@contextmanager
def listener():
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as server:
        server.settimeout(TIMEOUT)
        server.bind((HOST, 0))
        server.listen(2)
        yield server


@contextmanager
def client(server):
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sender:
        sender.settimeout(TIMEOUT)
        sender.connect(server.getsockname())
        yield sender


def observe_sent(sender):
    return Endpoint(sender.getsockname(), sender.getpeername())


def observe_received(receiver):
    return Endpoint(receiver.getpeername(), receiver.getsockname())


def exchange(sender, receiver, marker):
    sender.sendall(marker)
    sender.shutdown(socket.SHUT_WR)
    data = bytearray()
    while True:
        chunk = receiver.recv(MAX_BYTES + 1 - len(data))
        if not chunk:
            return bytes(data)
        data.extend(chunk)
        if len(data) > MAX_BYTES:
            raise ValueError("fixture input exceeded the byte budget")


class ConnectionFixture(unittest.TestCase):
    def correlate(self, planned, transmitted):
        with listener() as server, client(server) as sender:
            accepted, _ = server.accept()
            with accepted as receiver:
                receiver.settimeout(TIMEOUT)
                sender_sample = observe_sent(sender)
                receiver_sample = observe_received(receiver)
                data = exchange(sender, receiver, transmitted)
                return attribution(sender_sample, receiver_sample), data == planned

    def test_normal_exchange(self):
        self.assertEqual(self.correlate(EXPECTED, EXPECTED), ("SAME_CONNECTION", True))

    def test_unexpected_content_on_same_connection(self):
        # The fixture writer intentionally supplies different bytes than its plan.
        # This is not a reproduction of any Android or native-component defect.
        self.assertEqual(self.correlate(EXPECTED, UNEXPECTED), ("SAME_CONNECTION", False))

    def test_unexpected_content_from_another_client(self):
        with listener() as server, client(server) as own:
            accepted_own, _ = server.accept()
            with accepted_own as own_receiver, client(server) as other:
                accepted_other, _ = server.accept()
                with accepted_other as other_receiver:
                    own_receiver.settimeout(TIMEOUT)
                    other_receiver.settimeout(TIMEOUT)
                    planned_connection = observe_sent(own)
                    self.assertEqual(exchange(other, other_receiver, UNEXPECTED), UNEXPECTED)
                    self.assertEqual(
                        attribution(planned_connection, observe_received(other_receiver)),
                        "DIFFERENT_CONNECTION",
                    )
                    self.assertEqual(exchange(own, own_receiver, EXPECTED), EXPECTED)
                    self.assertEqual(
                        attribution(planned_connection, observe_received(own_receiver)),
                        "SAME_CONNECTION",
                    )

    def test_missing_observation_is_not_attributed(self):
        with listener() as server, client(server) as sender:
            accepted, _ = server.accept()
            with accepted as receiver:
                self.assertEqual(attribution(observe_sent(sender), None), "UNKNOWN")
                self.assertEqual(attribution(None, observe_received(receiver)), "UNKNOWN")

    def test_fixture_refuses_input_over_budget(self):
        with listener() as server, client(server) as sender:
            accepted, _ = server.accept()
            with accepted as receiver:
                receiver.settimeout(TIMEOUT)
                with self.assertRaisesRegex(ValueError, "byte budget"):
                    exchange(sender, receiver, b"x" * (MAX_BYTES + 1))


if __name__ == "__main__":
    unittest.main(verbosity=2)

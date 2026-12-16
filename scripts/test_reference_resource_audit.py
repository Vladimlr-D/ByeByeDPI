import email.message
import importlib.util
import pathlib
import socket
import ssl
import subprocess
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("audit", pathlib.Path(__file__).with_name("reference-resource-audit.py"))
a = importlib.util.module_from_spec(spec)
spec.loader.exec_module(a)


class Response:
    def __init__(self, status, body=b"", headers=()):
        self.status, self.body = status, body
        self.headers = email.message.Message()
        for key, value in headers:
            self.headers[key] = value
        self.reads = []

    def read(self, n):
        self.reads.append(n)
        return self.body[:n]


class Tests(unittest.TestCase):
    def test_exact_catalog(self):
        self.assertEqual(len(a.HOSTS), 29)
        data = ("\n".join(a.HOSTS) + "\n").encode()
        self.assertEqual(len(a.catalog(data)), 64)
        for invalid in [data + b"localhost\n", data.replace(b"youtube.com\n", b"127.0.0.1\n", 1), b""]:
            with self.assertRaises(ValueError):
                a.catalog(invalid)

    def test_http_errors_never_read_body(self):
        for status in (301, 302, 400, 404, 405, 500):
            r = Response(status, b"untrusted", [("Location", "https://elsewhere.test/")])
            self.assertEqual(a.inspect_response(r, 1)["observation"], "HTTP_STATUS_OUTSIDE_CONTRACT")
            self.assertEqual(r.reads, [])

    def test_bounded_sample(self):
        r = Response(200, b"x" * 5000, [("Content-Length", "5000")])
        self.assertEqual(a.inspect_response(r, 1), {"httpStatus": 200, "sampleBytes": 2048, "observation": "HTTP_SAMPLE_OBSERVED"})
        self.assertEqual(r.reads, [2048])

    def test_truncated_and_empty(self):
        for length, body, expected in [(4, b"x", "HTTP_BODY_TRUNCATED"), (0, b"", "HTTP_NO_SAMPLE"), (None, b"", "HTTP_BODY_TRUNCATED")]:
            r = Response(200, body, [] if length is None else [("Content-Length", str(length))])
            self.assertEqual(a.inspect_response(r, 1)["observation"], expected)

    def test_images(self):
        for ordinal in a.IMAGES:
            self.assertEqual(a.inspect_response(Response(200, b"x", [("Content-Type", "text/html")]), ordinal)["observation"], "HTTP_CONTENT_TYPE")
            self.assertEqual(a.inspect_response(Response(200, b"x", [("Content-Type", "image/jpeg")]), ordinal)["observation"], "HTTP_SAMPLE_OBSERVED")

    def test_range(self):
        for value, expected in [("bytes 0-2/3", "HTTP_SAMPLE_OBSERVED"), ("bytes 1-3/4", "HTTP_RANGE_INVALID"), ("bytes 0-2/2", "HTTP_RANGE_INVALID"), ("bytes 0-2048/*", "HTTP_RANGE_INVALID")]:
            r = Response(206, b"abc", [("Content-Range", value)])
            self.assertEqual(a.inspect_response(r, 1)["observation"], expected)
        r = Response(206, b"abc", [("Content-Range", "bytes 0-2/3"), ("Content-Length", "4")])
        self.assertEqual(a.inspect_response(r, 1)["observation"], "HTTP_RANGE_LENGTH")

    def test_bad_framing(self):
        for headers, expected in [([("Content-Length", "2"), ("Content-Length", "2")], "AMBIGUOUS_HEADERS"), ([("Content-Length", "-1")], "HTTP_CONTENT_LENGTH"), ([("Content-Length", "2"), ("Transfer-Encoding", "chunked")], "HTTP_BODY_FRAMING"), ([("Content-Encoding", "gzip")], "HTTP_CONTENT_ENCODING"), ([("Content-Range", "bytes 0-1/2")], "HTTP_RANGE_INVALID")]:
            self.assertEqual(a.inspect_response(Response(200, b"ab", headers), 1)["observation"], expected)

    def test_request_and_transport_classification(self):
        with patch.object(a, "PublicHTTPS") as cls:
            conn = cls.return_value
            conn.getresponse.return_value = Response(302)
            self.assertEqual(a.observe(1, cls)["httpStatus"], 302)
            cls.assert_called_once_with(a.HOSTS[0], 443, timeout=3)
            conn.request.assert_called_once_with("GET", "/", headers=a.HEADERS)
            conn.close.assert_called_once()
            for error, expected in [(socket.gaierror(), "DNS_FAILURE"), (ssl.SSLCertVerificationError(), "CERTIFICATE_FAILURE"), (ssl.SSLError(), "TLS_FAILURE"), (TimeoutError(), "SOCKET_TIMEOUT"), (OSError(), "TRANSPORT_OR_PROTOCOL_FAILURE")]:
                conn.request.side_effect = error
                self.assertEqual(a.observe(1, cls)["observation"], expected)

    def test_no_private_connection(self):
        for address in ("127.0.0.1", "192.168.0.1", "169.254.169.254", "224.0.0.1"):
            with patch.object(a.socket, "getaddrinfo", return_value=[(socket.AF_INET, socket.SOCK_STREAM, 6, "", (address, 443))]), patch.object(a.socket, "socket") as create:
                with self.assertRaises(OSError):
                    a.PublicHTTPS(a.HOSTS[0], 443, timeout=3).connect()
                create.assert_not_called()

    def test_wall_deadline(self):
        with patch.object(a.subprocess, "run", side_effect=subprocess.TimeoutExpired("cmd", 6)):
            self.assertEqual(a.child(22), {"httpStatus": None, "sampleBytes": 0, "observation": "WALL_DEADLINE", "ordinal": 22, "catalogRef": "youtube_universal-22"})


if __name__ == "__main__":
    unittest.main()

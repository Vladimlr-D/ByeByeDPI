#!/usr/bin/env python3
"""Independent public factory-root HTTP observations, never strategy evidence."""
import argparse
import concurrent.futures
import datetime
import hashlib
import http.client
import ipaddress
import json
from pathlib import Path
import re
import socket
import ssl
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
ASSET = ROOT / "app/src/main/assets/proxytest_youtube_universal.sites"
# An exact allowlist prevents a modified asset from becoming an arbitrary URL input.
HOSTS = tuple("""youtube.com www.youtube.com m.youtube.com youtu.be youtubei.googleapis.com
jnn-pa.googleapis.com signaler-pa.youtube.com i.ytimg.com i9.ytimg.com yt3.ggpht.com
yt3.googleusercontent.com manifest.googlevideo.com rr1---sn-4axm-n8vs.googlevideo.com
rr1---sn-gvnuxaxjvh-o8ge.googlevideo.com rr1---sn-ug5onuxaxjvh-p3ul.googlevideo.com
rr4---sn-q4flrnsl.googlevideo.com rr1---sn-8ph2xajvh-5xge.googlevideo.com
rr4---sn-jvhnu5g-c35d.googlevideo.com rr14---sn-n8v7kn7r.googlevideo.com
rr16---sn-axq7sn76.googlevideo.com rr2---sn-hgn7ynek.googlevideo.com
rr1---sn-xguxaxjvh-gufl.googlevideo.com yt4.ggpht.com oauth2.googleapis.com
returnyoutubedislikeapi.com sponsor.ajay.app dearrow-thumb.ajay.app
raw.githubusercontent.com api.aisloplist.com""".split())
IMAGES = {8, 9, 10, 11, 23}
HEADERS = {"Connection": "close", "Accept-Encoding": "identity",
           "Cache-Control": "no-cache, no-store", "Range": "bytes=0-2047"}
SAMPLE = 2048


def catalog(data):
    if tuple(data.decode("ascii").splitlines()) != HOSTS:
        raise ValueError("Factory catalog differs from pinned public root targets")
    return hashlib.sha256(data).hexdigest()


class PublicHTTPS(http.client.HTTPSConnection):
    def connect(self):
        # Never connect to private/local addresses or inherit proxy settings.
        last = OSError("NO_PUBLIC_ADDRESS")
        for family, kind, proto, _, addr in socket.getaddrinfo(self.host, 443, type=socket.SOCK_STREAM):
            ip = ipaddress.ip_address(addr[0])
            if not ip.is_global or ip.is_multicast or ip.is_reserved:
                continue
            raw = socket.socket(family, kind, proto)
            try:
                raw.settimeout(self.timeout)
                raw.connect(addr)
                self.sock = ssl.create_default_context().wrap_socket(raw, server_hostname=self.host)
                return
            except ssl.SSLError:
                raw.close()
                raise
            except OSError as exc:
                raw.close()
                last = exc
        raise last


def inspect_response(response, ordinal):
    row = {"httpStatus": response.status, "sampleBytes": 0}
    def done(reason):
        return dict(row, observation=reason)
    if response.status not in (200, 206):
        return done("HTTP_STATUS_OUTSIDE_CONTRACT")
    def values(name):
        return response.headers.get_all(name) or []
    ct, cl, cr, te, ce = [values(n) for n in ("Content-Type", "Content-Length", "Content-Range",
                                              "Transfer-Encoding", "Content-Encoding")]
    if any(len(v) > 1 for v in (ct, cl, cr, te, ce)):
        return done("AMBIGUOUS_HEADERS")
    if ce and ce[0].lower() != "identity":
        return done("HTTP_CONTENT_ENCODING")
    if ordinal in IMAGES and (not ct or not ct[0].lower().startswith("image/")):
        return done("HTTP_CONTENT_TYPE")
    if cl and not re.fullmatch(r"[0-9]{1,19}", cl[0]):
        return done("HTTP_CONTENT_LENGTH")
    length = int(cl[0]) if cl else None
    if te and (cl or te[0].lower() != "chunked"):
        return done("HTTP_BODY_FRAMING")
    if response.status == 206:
        match = re.fullmatch(r"bytes 0-([0-9]{1,4})/([0-9]{1,19}|\*)", cr[0]) if cr else None
        if not match or int(match[1]) >= SAMPLE or (match[2] != "*" and int(match[2]) <= int(match[1])):
            return done("HTTP_RANGE_INVALID")
        size = int(match[1]) + 1
        if length is not None and length != size:
            return done("HTTP_RANGE_LENGTH")
        length = size
    elif cr:
        return done("HTTP_RANGE_INVALID")
    count = min(SAMPLE, length) if length is not None else SAMPLE
    if count == 0:
        return done("HTTP_NO_SAMPLE")
    try:
        row["sampleBytes"] = len(response.read(count))
    except http.client.IncompleteRead as exc:
        row["sampleBytes"] = len(exc.partial)
        return done("HTTP_BODY_TRUNCATED")
    except (OSError, http.client.HTTPException):
        return done("HTTP_BODY_READ_FAILED")
    if not row["sampleBytes"] or (length is not None and row["sampleBytes"] != count):
        return done("HTTP_BODY_TRUNCATED")
    return done("HTTP_SAMPLE_OBSERVED")


def observe(ordinal, connection=PublicHTTPS):
    conn = connection(HOSTS[ordinal - 1], 443, timeout=3)
    try:
        conn.request("GET", "/", headers=HEADERS)
        return inspect_response(conn.getresponse(), ordinal)
    except socket.gaierror:
        reason = "DNS_FAILURE"
    except ssl.SSLCertVerificationError:
        reason = "CERTIFICATE_FAILURE"
    except ssl.SSLError:
        reason = "TLS_FAILURE"
    except TimeoutError:
        reason = "SOCKET_TIMEOUT"
    except (OSError, http.client.HTTPException):
        reason = "TRANSPORT_OR_PROTOCOL_FAILURE"
    finally:
        conn.close()
    return {"httpStatus": None, "sampleBytes": 0, "observation": reason}


def child(ordinal):
    try:
        proc = subprocess.run([sys.executable, __file__, "--one", str(ordinal)],
                              capture_output=True, text=True, timeout=6, check=True)
        row = json.loads(proc.stdout)
    except subprocess.TimeoutExpired:
        row = {"httpStatus": None, "sampleBytes": 0, "observation": "WALL_DEADLINE"}
    except (subprocess.CalledProcessError, ValueError):
        row = {"httpStatus": None, "sampleBytes": 0, "observation": "AUDITOR_FAILURE"}
    return dict(row, ordinal=ordinal, catalogRef=f"youtube_universal-{ordinal}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--collect", action="store_true", help="Explicitly authorize 29 public HTTPS requests")
    mode.add_argument("--one", type=int, choices=range(1, len(HOSTS) + 1), help=argparse.SUPPRESS)
    args = parser.parse_args()
    fingerprint = catalog(ASSET.read_bytes())
    if args.one is not None:
        print(json.dumps(observe(args.one)))
        return
    started = datetime.datetime.now(datetime.timezone.utc).isoformat()
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as executor:
        rows = list(executor.map(child, range(1, len(HOSTS) + 1)))
    print(json.dumps({"schemaVersion": 1, "catalogSha256": fingerprint,
                      "startedAtUtc": started, "scope": "INDEPENDENT_HOST_DIRECT_NOT_HUAWEI",
                      "request": "HTTPS GET /; Range bytes=0-2047; no redirect",
                      "referenceRouteVerified": False, "usableAsStrategyEvidence": False,
                      "resources": rows}, indent=2))


if __name__ == "__main__":
    main()

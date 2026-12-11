#!/usr/bin/env python3
"""Loopback-only real HTTP fixtures; never logs request headers or bodies."""
import argparse
import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit


parser = argparse.ArgumentParser()
parser.add_argument("--state-file", required=True)
options = parser.parse_args()
lock = threading.Lock()
state = {"slowStarted": 0, "slowDisconnected": 0, "targetArrivals": 0}
secondary_base = ""


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def reply(self, body="ok", status=200, extra=()):
        data = body.encode()
        self.send_response(status)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        for key, value in extra:
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(data)
        self.close_connection = True

    def do_GET(self):
        request = urlsplit(self.path)
        path = request.path
        if path == "/set":
            self.reply(extra=(("Set-Cookie", "scope=" + request.query + "; Path=/account"),))
        elif path.startswith("/account"):
            self.reply(self.headers.get("Cookie", "none"))
        elif path in ("/redirect", "/redirect-cross"):
            target = "/account" if path == "/redirect" else secondary_base + "/target"
            self.reply("redirect", 302, (("Location", target),))
        elif path == "/target":
            with lock:
                state["targetArrivals"] += 1
            self.reply()
        elif path in ("/disconnect-count", "/slow-start-count", "/target-count"):
            key = {"/disconnect-count": "slowDisconnected", "/slow-start-count": "slowStarted",
                   "/target-count": "targetArrivals"}[path]
            with lock:
                value = state[key]
            self.reply(str(value))
        elif path == "/declared":
            self.send_response(200)
            self.send_header("Content-Length", "4096")
            self.send_header("Connection", "close")
            self.end_headers()
            self.close_connection = True
        elif path in ("/chunks", "/slow"):
            slow = path == "/slow"
            self.send_response(200)
            self.send_header("Transfer-Encoding", "chunked")
            self.send_header("Connection", "close")
            self.end_headers()
            if slow:
                with lock:
                    state["slowStarted"] += 1
            disconnected = False
            try:
                for _ in range(700 if slow else 6):
                    data = b"x" * (256 if slow else 16)
                    self.wfile.write(("%x\r\n" % len(data)).encode() + data + b"\r\n")
                    self.wfile.flush()
                    time.sleep(0.01)
                self.wfile.write(b"0\r\n\r\n")
                self.wfile.flush()
            except (BrokenPipeError, ConnectionResetError, OSError):
                disconnected = True
            finally:
                if slow and disconnected:
                    with lock:
                        state["slowDisconnected"] += 1
                self.close_connection = True
        elif path == "/status":
            self.reply("denied", 403)
        elif path in ("/news-challenge", "/news-ordinary-503", "/news-unrelated-marker"):
            extra = [("Content-Type", "text/html; charset=utf-8")]
            if path == "/news-challenge":
                extra += [("cF-mItIgAtEd", "challenge"), ("Set-Cookie", "newsFixture=unexpected; Path=/")]
            elif path == "/news-unrelated-marker":
                extra.append(("cF-mItIgAtEd", "other"))
            self.reply("<html><title>Service unavailable</title></html>", 503, extra)
        else:
            self.reply("none")

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        if length < 0 or length > 8 * 1024 * 1024:
            self.reply("too large", 413)
            return
        self.rfile.read(length)
        self.do_GET()


primary = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
secondary = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
primary.daemon_threads = secondary.daemon_threads = True
secondary_base = "http://127.0.0.1:" + str(secondary.server_port)
report = {"base": "http://127.0.0.1:" + str(primary.server_port), "secondary": secondary_base}
Path(options.state_file).write_text(json.dumps(report, indent=2) + "\n")
print(json.dumps(report), flush=True)
threading.Thread(target=secondary.serve_forever, daemon=True).start()
try:
    primary.serve_forever()
except KeyboardInterrupt:
    pass
finally:
    secondary.shutdown()
    primary.server_close()
    secondary.server_close()
    with lock:
        report.update(state)
    Path(options.state_file).write_text(json.dumps(report, indent=2) + "\n")

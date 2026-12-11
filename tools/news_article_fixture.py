#!/usr/bin/env python3
"""Loopback-only synthetic original article; records controlled paths, never headers or bodies."""

import argparse
import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qsl, urlsplit


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--state-file", required=True)
    parser.add_argument("--port", type=int, default=0)
    options = parser.parse_args()
    state_file = Path(options.state_file)
    state_file.parent.mkdir(parents=True, exist_ok=True)
    lock = threading.Lock()
    state = {"articleRequests": []}

    def persist():
        temporary = state_file.with_suffix(state_file.suffix + ".tmp")
        temporary.write_text(json.dumps(state, ensure_ascii=False, indent=2) + "\n")
        temporary.replace(state_file)

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def do_GET(self):
            target = urlsplit(self.path)
            if target.path not in ("/Case/%2FA", "/Case/%2fA"):
                self.send_response(404)
                self.send_header("Content-Length", "0")
                self.send_header("Connection", "close")
                self.end_headers()
                return
            pairs = parse_qsl(target.query, keep_blank_values=True)
            if pairs != [("sig", "a+b="), ("x", "1"), ("x", "2")]:
                self.send_response(400)
                self.send_header("Content-Length", "0")
                self.send_header("Connection", "close")
                self.end_headers()
                return
            with lock:
                state["articleRequests"].append({
                    "method": "GET", "rawPathAndQuery": self.path, "queryPairs": pairs,
                })
                persist()
            # The fragment is handled by Safari, not sent in HTTP. Its visible heading proves arrival.
            body = """<!doctype html><html lang="zh"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>测试夹具原文</title><style>
body { font: 20px -apple-system,sans-serif; padding: 24px; background: white; color: black; }
.spacer { height: 2400px; } #fixture-target { scroll-margin-top: 20px; }
</style><h1>测试夹具原文：顶部</h1><p>这是本机原文跳转验收，不是真实资讯。</p>
<div class="spacer"></div><h1 id="fixture-target">测试夹具原文：片段已到达</h1>
<p>签名参数和两个同名参数由本机服务器独立核对。</p><div style="height: 300px"></div></html>""".encode()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Connection", "close")
            self.end_headers()
            try:
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError):
                pass

    server = ThreadingHTTPServer(("127.0.0.1", options.port), Handler)
    port = server.server_address[1]
    state["baseURL"] = f"http://127.0.0.1:{port}"
    state["originalURL"] = state["baseURL"] + "/Case/%2FA?sig=a%2Bb%3D&x=1&x=2#fixture-target"
    with lock:
        persist()
    print(json.dumps({"baseURL": state["baseURL"], "originalURL": state["originalURL"]}), flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()

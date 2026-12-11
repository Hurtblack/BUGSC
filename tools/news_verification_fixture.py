#!/usr/bin/env python3
"""Loopback WebKit acceptance pages; records route and synthetic-cookie presence only."""

import argparse
import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--state-file", required=True)
    parser.add_argument("--port", type=int, default=0)
    options = parser.parse_args()
    destination = Path(options.state_file)
    destination.parent.mkdir(parents=True, exist_ok=True)
    lock = threading.Lock()
    prefix = "/__codex_news_verification/"
    state = {"requests": [], "slowDisconnected": 0}
    secondary_base = ""

    def persist():
        temporary = destination.with_suffix(destination.suffix + ".tmp")
        temporary.write_text(json.dumps(state, ensure_ascii=False, indent=2) + "\n")
        temporary.replace(destination)

    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, *args):
            pass

        def reply(self, body, status=200, extra=()):
            data = body.encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Connection", "close")
            for name, value in extra:
                self.send_header(name, value)
            self.end_headers()
            try:
                self.wfile.write(data)
            except (BrokenPipeError, ConnectionResetError, OSError):
                pass
            self.close_connection = True

        def do_GET(self):
            path = urlsplit(self.path).path
            route = path.removeprefix(prefix) if path.startswith(prefix) else "unknown"
            allowed = {"start", "next", "frame", "external", "redirect", "blank", "download", "attachment", "slow"}
            if route not in allowed:
                self.reply("", 404)
                return
            # Only this fixture cookie is inspected; neither headers nor cookie strings are stored.
            has_cookie = any(part.strip() == "wkFixture=only-memory"
                             for part in self.headers.get("Cookie", "").split(";"))
            with lock:
                state["requests"].append({"route": route, "timestamp": time.time(), "secondary": self.server.server_port != primary.server_port,
                                          "fixtureCookiePresent": has_cookie})
                persist()
            if route == "redirect":
                self.reply("", 302, (("Location", secondary_base + prefix + "external"),))
                return
            if route in ("download", "attachment"):
                self.reply("测试夹具下载，不应保存。", extra=(("Content-Disposition", 'attachment; filename="fixture.txt"'),))
                return
            if route == "slow":
                data = "<html><meta charset=utf-8><h1>测试夹具·延迟页</h1></html>".encode()
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Connection", "close")
                self.end_headers()
                time.sleep(3)
                try:
                    self.wfile.write(data)
                    self.wfile.flush()
                except (BrokenPipeError, ConnectionResetError, OSError):
                    with lock:
                        state["slowDisconnected"] += 1
                        persist()
                self.close_connection = True
                return
            if route == "frame":
                self.reply("<html><meta charset=utf-8><p>测试夹具·跨来源内嵌页</p></html>")
                return
            if route == "start":
                content = f'''<h1>测试夹具·资讯验证页</h1>
<p>页面加载不代表资讯验证完成。这不是生产挑战页。</p>
<label>测试夹具输入 <input aria-label="测试夹具输入" id="progress"
onkeydown="if(event.key==='Enter'){{event.preventDefault();this.blur();}}"></label>
<button type="button" onclick="document.getElementById('progress').blur()">保留输入并收起键盘</button>
<p><a href="#fragment-target">页内跳转</a></p>
<p><a href="{prefix}next">同源下一页</a></p>
<p><a href="{secondary_base}{prefix}external">跨来源链接</a></p>
<p><a href="{prefix}redirect">跨来源重定向</a></p>
<p><a href="{prefix}blank" target="_blank">新窗口链接</a></p>
<p><a href="{prefix}download" download="fixture.txt">下载属性链接</a></p>
<p><a href="{prefix}attachment">附件响应链接</a></p>
<p><a href="{prefix}slow">慢速页面</a></p>
<p id="fragment-target">测试夹具·页内目标</p>
<iframe title="测试夹具子框架" src="{secondary_base}{prefix}frame"></iframe>'''
                extra = (("Set-Cookie", "wkFixture=only-memory; Path=/; HttpOnly; SameSite=Lax"),)
            elif route == "next":
                content = "<h1>测试夹具·第二页</h1><p>同次尝试已完成一次同源导航。</p>"
                extra = ()
            else:
                content = "<h1>测试夹具·不应成为顶层的页面</h1>"
                extra = ()
            self.reply('''<!doctype html><html lang="zh"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>资讯验证测试夹具</title>
<style>body{font:18px -apple-system,sans-serif;background:white;color:black;padding:12px}
input,button{font:inherit;max-width:95%;margin:6px 0}a{display:block;padding:5px}iframe{width:90%;height:80px}</style>'''
                       + content + "</html>", extra=extra)

    primary = ThreadingHTTPServer(("127.0.0.1", options.port), Handler)
    secondary = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    primary.daemon_threads = secondary.daemon_threads = True
    secondary_base = f"http://127.0.0.1:{secondary.server_port}"
    state["port"] = primary.server_port
    state["secondaryPort"] = secondary.server_port
    with lock:
        persist()
    print(json.dumps({"port": primary.server_port, "secondaryPort": secondary.server_port}), flush=True)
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
            persist()


if __name__ == "__main__":
    main()

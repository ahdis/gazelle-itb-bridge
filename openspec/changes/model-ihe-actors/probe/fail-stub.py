#!/usr/bin/env python3
"""Probe stub simulator: answers a setup with switch-to-execution and posts a recorded FAILED report to the callback."""
import json, sys, threading, time, urllib.parse, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]); REPORT = open(sys.argv[2], 'rb').read()

def post_later(url):
    time.sleep(1.5)
    req = urllib.request.Request(url, data=REPORT, method='POST', headers={'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(req, timeout=10) as r: print('callback ->', r.status, flush=True)
    except Exception as e: print('callback failed', e, flush=True)

class H(BaseHTTPRequestHandler):
    def _send(self, code, body):
        b = body.encode(); self.send_response(code); self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        self._send(200, '[]')
    def do_POST(self):
        n = int(self.headers.get('Content-Length') or 0); self.rfile.read(n)
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query)
        if u.path == '/simulation/v1/simulations' and 'callback' in q:
            threading.Thread(target=post_later, args=(q['callback'][0],), daemon=True).start()
            self._send(201, json.dumps({'outcome': 'switch-to-execution'}))
        else:
            self._send(404, '{}')

ThreadingHTTPServer(('127.0.0.1', PORT), H).serve_forever()

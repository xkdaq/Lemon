"""
本机接收器：只监听 127.0.0.1:18765，把浏览器里从老后台（迅课）拉到的 JSON 存到 <工作目录>/raw/<name>
运行：python3 -I receiver.py <工作目录>/raw
"""
import http.server, os, re, sys
OUT = sys.argv[1]
class H(http.server.BaseHTTPRequestHandler):
    def cors(self):
        self.send_header('Access-Control-Allow-Origin', '*')
        self.send_header('Access-Control-Allow-Private-Network', 'true')
    def do_OPTIONS(self):
        self.send_response(204); self.cors(); self.send_header('Access-Control-Allow-Headers', '*'); self.end_headers()
    def do_POST(self):
        name = os.path.basename(self.path)
        if not re.fullmatch(r'[\w.-]+', name):
            self.send_response(400); self.end_headers(); return
        data = self.rfile.read(int(self.headers['Content-Length']))
        open(os.path.join(OUT, name), 'wb').write(data)
        self.send_response(200); self.cors(); self.end_headers(); self.wfile.write(b'ok')
    def log_message(self, *a): pass
http.server.HTTPServer(('127.0.0.1', 18765), H).serve_forever()

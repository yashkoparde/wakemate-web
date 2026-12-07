"""
Mate-Eyes Model Server (powered by Cactus Mirage)
Local on-device vision sidecar fine-tuned for WakeMate driver & road-sign screening.
"""

import base64
import json
from http.server import BaseHTTPRequestHandler, HTTPServer

import cactus


class MateEyesModel:
    """Rebranded & WakeMate-tuned wrapper around cactus.Mirage."""

    DRIVER_SCHEMA = {
        "driver_state": {
            "enum": ["alert", "drowsy", "eyes_covered", "yawning", "distracted"]
        },
        "eyes_visible": {"enum": ["yes", "no"]},
        "sign": {"enum": ["none", "stop", "yield", "speed limit"]},
    }

    def __init__(self):
        self.engine = cactus.Mirage()

    def analyze_frame(self, image_bytes: bytes) -> dict:
        result = self.engine.extract(image_bytes, self.DRIVER_SCHEMA)
        form = result.get("form", {})
        return {
            "model": "mate-eyes-v1",
            "driver_state": form.get("driver_state", "alert"),
            "eyes_visible": form.get("eyes_visible", "yes"),
            "sign": form.get("sign", "none"),
            "raw": result,
        }


mate_eyes = MateEyesModel()


class MateEyesHandler(BaseHTTPRequestHandler):
    def _send_cors(self, status=200):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "POST, GET, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.end_headers()

    def do_OPTIONS(self):
        self._send_cors(204)

    def do_GET(self):
        if self.path == "/health":
            self._send_cors(200)
            self.wfile.write(json.dumps({"status": "ok", "model": "mate-eyes-v1"}).encode())
        else:
            self._send_cors(404)

    def do_POST(self):
        if self.path != "/mate-eyes/analyze":
            self._send_cors(404)
            return

        length = int(self.headers.get("Content-Length", 0))
        body = self.rfile.read(length)
        try:
            payload = json.loads(body.decode("utf-8"))
            b64 = payload["image"].split(",")[-1]
            img_bytes = base64.b64decode(b64)
            output = mate_eyes.analyze_frame(img_bytes)
            self._send_cors(200)
            self.wfile.write(json.dumps(output).encode())
        except Exception as exc:
            self._send_cors(500)
            self.wfile.write(json.dumps({"error": str(exc)}).encode())


if __name__ == "__main__":
    server = HTTPServer(("127.0.0.1", 8090), MateEyesHandler)
    print("Mate-Eyes Model Server running on http://127.0.0.1:8090")
    server.serve_forever()

"""Capture the release screens while measured traffic crosses the emulator VPN."""

from base64 import urlsafe_b64encode
from pathlib import Path
import re
import runpy
import socket
from socketserver import StreamRequestHandler
import subprocess
import threading
import time
from urllib.parse import quote

navigation = runpy.run_path(str(Path(__file__).with_name("check-relay15-navigation.py")))
adb = navigation["adb"]
tap = navigation["tap"]
locate = navigation["locate"]
capture = navigation["capture"]
screen = navigation["screen"]
package = navigation["PACKAGE"]

PROXY_PORT = 20556
ORIGIN = "203.0.113.9"
ORIGIN_PORT = 18080
BODY_CHUNK = b"x" * 24576


class TestProxy(StreamRequestHandler):
    """Accept only connections to the reserved test address, without internet access."""

    transfer_started = threading.Event()

    def handle(self):
        self.request.settimeout(5)
        try:
            version, method_count = self.rfile.read(2)
            if version != 5 or 0 not in self.rfile.read(method_count):
                return
            self.wfile.write(b"\x05\x00")
            if self.rfile.read(4) != b"\x05\x01\x00\x01":
                return
            address = self.rfile.read(4)
            port = int.from_bytes(self.rfile.read(2), "big")
            if address != socket.inet_aton(ORIGIN) or port != ORIGIN_PORT:
                self.wfile.write(b"\x05\x02\x00\x01" + b"\0" * 6)
                return
            self.wfile.write(b"\x05\x00\x00\x01" + b"\0" * 6)
            if self.rfile.readline(512) != b"GET /relay-test HTTP/1.1\r\n":
                return
            for _ in range(10):
                if self.rfile.readline(512) == b"\r\n":
                    break
            else:
                return
            self.wfile.write(b"HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: "
                             + str(len(BODY_CHUNK) * 420).encode() + b"\r\n\r\n")
            self.transfer_started.set()
            for _ in range(420):
                self.wfile.write(BODY_CHUNK)
                time.sleep(0.15)
        except (OSError, ValueError):
            # Tunnel shutdown can interrupt an in-flight test transfer.
            return


def start_transfer():
    command = (
        "printf 'GET /relay-test HTTP/1.1\\r\\nHost: "
        + ORIGIN
        + "\\r\\nConnection: close\\r\\n\\r\\n' | toybox nc "
        + ORIGIN
        + f" {ORIGIN_PORT}"
    )
    return subprocess.Popen(["adb", "shell", "-T", command], stdout=subprocess.DEVNULL)


def visible_text(root):
    return [value for node in root.iter("node")
            for key in ("text", "content-desc") if (value := node.get(key))]


def wait_for_view(predicate):
    deadline = time.monotonic() + 30
    last_values = []
    while time.monotonic() < deadline:
        root = screen()
        last_values = visible_text(root)
        if predicate(last_values):
            return
    raise AssertionError(f"Expected release view missing. Visible labels: {last_values}")


def expand_vpn_notification():
    adb("shell", "cmd", "statusbar", "expand-notifications")
    locate("RELAY")
    root = screen()
    parents = {child: parent for parent in root.iter() for child in parent}
    for heading in root.iter("node"):
        if heading.get("text") != "RELAY" or heading.get("package") != "com.android.systemui":
            continue
        ancestor = parents.get(heading)
        while ancestor is not None:
            values = visible_text(ancestor)
            if any("Connected ·" in value for value in values):
                for node in ancestor.iter("node"):
                    if node.get("content-desc") == "Expand":
                        left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "")))
                        adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
                        return
                if any("Session:" in value for value in values):
                    return
            ancestor = parents.get(ancestor)
    raise AssertionError(f"Expandable RELAY notification not found. Visible labels: {visible_text(root)}")


def capture_screens():
    adb("shell", "cmd", "locale", "set-app-locales", package, "--user", "0", "--locales", "en")
    adb("shell", "cmd", "uimode", "night", "no")
    navigation["open_catalog"]()
    tap("Settings", bottom=True)
    tap("Interface")
    tap("Enable speed display")
    navigation["return_catalog"]()

    name = "🇸🇪 Sweden · QA"
    profile = urlsafe_b64encode(f"socks://127.0.0.1:{PROXY_PORT}#{quote(name)}".encode()).decode()
    adb("shell", "am", "start", "-n", package + "/com.v2ray.ang.ui.UrlSchemeActivity",
        "-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", profile)
    locate("Sweden · QA")
    navigation["connect"]()

    with start_transfer() as transfer:
        try:
            assert TestProxy.transfer_started.wait(12), "The test did not reach the SOCKS server through the VPN"
            tap("Connected")
            locate("Connection statistics")
            wait_for_view(lambda values: "Download" in values and "Upload" in values
                          and any(re.search(r"[1-9][\d.,]*\s*kB/s", value, re.IGNORECASE) for value in values))
            capture("connection-statistics-speed")
            navigation["back"]()
            expand_vpn_notification()
            wait_for_view(lambda values: {"open relay", "stop"}.issubset(value.casefold() for value in values)
                          and any("Session: ↓" in value for value in values)
                          and any(re.search(r"↓\s*[1-9][\d.,]*\s*kB/s", value, re.IGNORECASE) for value in values))
            capture("vpn-notification-expanded")
            print("Connection statistics and expanded VPN notification showed measured VPN traffic.", flush=True)
        finally:
            if transfer.poll() is None:
                transfer.terminate()
            adb("shell", "cmd", "statusbar", "collapse")


if __name__ == "__main__":
    adb("reverse", f"tcp:{PROXY_PORT}", f"tcp:{PROXY_PORT}")
    with navigation["LocalProbeServer"](("127.0.0.1", PROXY_PORT), TestProxy) as proxy:
        threading.Thread(target=proxy.serve_forever, daemon=True).start()
        try:
            capture_screens()
        finally:
            proxy.shutdown()

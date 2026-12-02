"""Exercise the fixed native listener on Android with disposable CUSTOM profiles."""

from base64 import urlsafe_b64encode
import json
from pathlib import Path
from socketserver import BaseRequestHandler
import runpy
import subprocess
import threading
import time

qa = runpy.run_path(str(Path(__file__).with_name("check-relay15-navigation.py")))
adb = qa["adb"]
locate = qa["locate"]
tap = qa["tap"]
package = qa["PACKAGE"]
PORT = 10808
NO_AUTH = b"\x05\x00"
PASSWORD = b"\x05\x02"


class SlowProbe(BaseRequestHandler):
    def handle(self):
        time.sleep(12)


def custom_profile(name):
    settings = {"auth": "noauth"}
    if name == "Lifecycle B":
        settings = {"auth": "password", "accounts": [{"user": "fixture", "pass": "fixture"}]}
    return {
        "remarks": name,
        "inbounds": [{"tag": "socks", "protocol": "socks", "listen": "127.0.0.1", "port": PORT,
                      "settings": settings}],
        "outbounds": [{"tag": "proxy", "protocol": "socks",
                       "settings": {"servers": [{"address": "127.0.0.1", "port": 20555}]}}],
    }


def listener_response():
    result = subprocess.run(
        ["adb", "shell", "-T",
         "printf '\\005\\002\\000\\002' | timeout 2 toybox nc -w 1 127.0.0.1 10808"],
        capture_output=True, timeout=10,
    )
    return result.stdout[:2]


def expect_port(expected):
    actual = listener_response()
    assert actual == expected, f"SOCKS handshake expected={expected!r}, actual={actual!r}"


def import_profiles():
    profiles = [custom_profile(f"Lifecycle {letter}") for letter in "ABCDEFGH"]
    payload = urlsafe_b64encode(json.dumps(profiles).encode()).decode()
    adb("shell", "am", "start", "-n", package + "/com.v2ray.ang.ui.UrlSchemeActivity",
        "-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", payload)
    locate("Lifecycle A")
    locate("Lifecycle B")


def connect(expected=NO_AUTH):
    qa["connect"]()
    expect_port(expected)


def stop():
    tap("Disconnect", bottom=True)
    locate("Connect", bottom=True)
    expect_port(b"")


def switch_server():
    tap("Lifecycle B", bottom=True)
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        if listener_response() == PASSWORD:
            locate("Disconnect", bottom=True)
            return
    raise AssertionError("The second CUSTOM profile did not take over TCP port 10808")


def check_vpn():
    expect_port(b"")
    tap("Lifecycle A", bottom=True)
    connect()
    stop()
    connect()
    first_daemon = adb("shell", "pidof", package + ":daemon")
    duplicate = subprocess.run(
        ["adb", "shell", "run-as", package, "am", "start-foreground-service",
         "-n", package + "/com.v2ray.ang.service.CoreVpnService"],
        text=True, capture_output=True, timeout=10,
    )
    if duplicate.returncode == 0 and "Error" not in duplicate.stdout:
        locate("Disconnect", bottom=True)
        assert adb("shell", "pidof", package + ":daemon") == first_daemon
        expect_port(NO_AUTH)
        print("Duplicate service delivery verified.", flush=True)
    else:
        print("Not run: duplicate service delivery, Android denied shell dispatch.", flush=True)

    tap("Test real delays")
    locate("Stop ping test")
    expect_port(NO_AUTH)
    switch_server()
    stop()
    connect(PASSWORD)
    stop()
    print("Verified cold start, CUSTOM switch during ping, disconnect and reconnect on port 10808.", flush=True)


if __name__ == "__main__":
    adb("shell", "cmd", "locale", "set-app-locales", package, "--user", "0", "--locales", "en")
    adb("reverse", "tcp:20555", "tcp:20555")
    with qa["LocalProbeServer"](("127.0.0.1", 20555), SlowProbe) as fixture:
        threading.Thread(target=fixture.serve_forever, daemon=True).start()
        try:
            qa["open_catalog"]()
            import_profiles()
            check_vpn()
        finally:
            fixture.shutdown()

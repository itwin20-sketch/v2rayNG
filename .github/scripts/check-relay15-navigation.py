"""Capture the actual RELAY 1.5 interface and exercise the primary routes on Android."""

from base64 import urlsafe_b64encode
from pathlib import Path
import re
from socketserver import BaseRequestHandler, ThreadingTCPServer
import threading
import runpy
import subprocess
import sys
import time

support = runpy.run_path(str(Path(__file__).with_name("check-relay-navigation.py")))
adb = support["adb"]
tap = support["tap"]
locate = support["locate"]
back = support["back"]
capture = support["capture"]
screen = support["screen"]
labels = support["labels"]
open_catalog = support["open_catalog"]
PACKAGE = support["PACKAGE"]


def return_catalog():
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.v2ray.ang.ui.mobile.main.MainActivity")
    locate("Servers", bottom=True, selected=True)


def connect():
    # The shell grants the test fixture VPN consent on the disposable emulator.
    adb("shell", "appops", "set", PACKAGE, "ACTIVATE_VPN", "allow")
    tap("Connect", bottom=True)
    locate("Disconnect", bottom=True)
    locate("Connected")


def route(category, heading, name, theme):
    return_catalog()
    tap("Settings", bottom=True)
    tap(category)
    locate(heading)
    capture(f"{name}-{theme}")


def capture_theme(theme):
    adb("shell", "cmd", "uimode", "night", "yes" if theme == "dark" else "no")
    return_catalog()
    time.sleep(1)
    capture(f"servers-{theme}")
    tap("Subscriptions")
    locate("All subscriptions")
    capture(f"subscription-picker-{theme}")
    back()
    tap("Connected")
    locate("Connection statistics")
    capture(f"statistics-{theme}")
    back()
    tap("Subscriptions", bottom=True)
    locate("RELAY-demo")
    capture(f"subscriptions-{theme}")
    tap("QR")
    locate("Import from QR code")
    time.sleep(2)
    capture(f"qr-{theme}")

    return_catalog()
    tap("Settings", bottom=True)
    locate("Xray core")
    capture(f"settings-{theme}")
    for category, heading, name in [
        ("Interface", "Language", "interface"),
        ("VPN", "VPN", "vpn"),
        ("Routing", "Routing mode", "routing"),
        ("Choose apps", "VPN app mode", "apps"),
        ("Smart Connect", "Smart Connect", "smart-connect"),
        ("Xray core", "Xray core", "xray"),
    ]:
        route(category, heading, name, theme)

    return_catalog()
    locate("Disconnect", bottom=True)
    adb("shell", "cmd", "statusbar", "expand-notifications")
    locate("RELAY")
    capture(f"notification-{theme}")
    adb("shell", "cmd", "statusbar", "expand-settings")
    locate("RELAY")
    capture(f"quick-settings-{theme}")
    adb("shell", "cmd", "statusbar", "collapse")


class LocalProbe(BaseRequestHandler):
    def handle(self):
        # Give closed VLESS handshakes a reproducible duration, without asserting a successful ping.
        time.sleep(1.1)


class LocalProbeServer(ThreadingTCPServer):
    request_queue_size = 64
    allow_reuse_address = True
    daemon_threads = True


def enter_filter(prefix):
    # Importing hundreds of profiles can cause pending Compose input updates on a small runner.
    # Confirm the editor received the whole query before starting a measured batch.
    for attempt in range(4):
        visible = {value for node in screen().iter("node") for value in labels(node)}
        if "Clear" in visible:
            tap("Clear")
        if attempt == 0:
            adb("shell", "input", "text", prefix)
        else:
            for char in prefix:
                adb("shell", "input", "text", char)
                time.sleep(0.15)
        visible = {value for node in screen().iter("node") for value in labels(node)}
        if prefix in visible and any(re.fullmatch(rf"{prefix}-\d{{3}}", value) for value in visible):
            return
    raise AssertionError(f"Could not enter and verify the {prefix} filter")


def verify_ping_batches():
    adb("reverse", "tcp:20555", "tcp:20555")
    with LocalProbeServer(("127.0.0.1", 20555), LocalProbe) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            for count in (20, 100, 250):
                prefix = f"Batch{count}"
                profiles = "\n".join(
                    f"vless://00000000-0000-4000-8000-{count * 1000 + i:012d}@127.0.0.1:20555"
                    f"?type=tcp&security=none&encryption=none#{prefix}-{i:03}"
                    for i in range(count)
                )
                payload = urlsafe_b64encode(profiles.encode()).decode()
                adb("shell", "am", "start", "-n", PACKAGE + "/com.v2ray.ang.ui.UrlSchemeActivity",
                    "-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", payload)
                tap("More options")
                tap("Search servers")
                enter_filter(prefix)
                back()  # Collapse the keyboard while retaining the verified filter.
                start = time.monotonic()
                tap("Test real delays")
                deadline = start + 150
                measured_progress = False
                while time.monotonic() < deadline:
                    values = {text for node in screen().iter("node") for text in labels(node)}
                    measured_progress |= any(re.fullmatch(rf"\d+/{count}", text) for text in values)
                    if "Stop ping test" not in values and measured_progress:
                        break
                else:
                    raise AssertionError(f"Did not see a complete {count}-profile batch")
                locate("Disconnect", bottom=True)
                print(f"{count} loopback profiles completed in {time.monotonic() - start:.1f}s including UI polling", flush=True)
                back()
        finally:
            server.shutdown()


def verify_tile():
    # Toggle via the visible System UI control while it is bound and listening.
    for expected in ("Connect", "Disconnect"):
        adb("shell", "cmd", "statusbar", "expand-settings")
        locate("RELAY")
        time.sleep(1)
        # Match the tile itself. Android can also include its name in a group description.
        tiles = []
        for node in screen().iter("node"):
            if not ((node.get("text") or "") == "RELAY" or
                    (node.get("content-desc") or "").startswith(("RELAY,", "RELAY."))):
                continue
            bounds = list(map(int, re.findall(r"\d+", node.get("bounds", ""))))
            if len(bounds) != 4:
                continue
            left, top, right, bottom = bounds
            if 0 < right - left <= 540 and 0 < bottom - top <= 280 and 380 <= top < 900:
                tiles.append((left, (left + right) // 2, (top + bottom) // 2))
        assert tiles, "The RELAY tile was not visible in the first row"
        _, x, y = min(tiles)
        if "--tile-only" in sys.argv:
            capture("tile-before-" + expected.lower())
            print(f"Clicking the RELAY tile at ({x}, {y}); expected app action {expected}", flush=True)
        adb("shell", "input", "tap", str(x), str(y))
        adb("shell", "cmd", "statusbar", "collapse")
        return_catalog()
        locate(expected, bottom=True)
    print("Quick Settings tile stopped and started the daemon", flush=True)


def main():
    adb("shell", "cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", "en")
    adb("shell", "cmd", "uimode", "night", "no")
    open_catalog()
    support["import_catalog"]()
    tile_only = "--tile-only" in sys.argv
    if not tile_only:
        support["check_catalog"]()
        support["update_subscription"]()
    tile = PACKAGE + "/com.v2ray.ang.service.QSTileService"
    adb("shell", "cmd", "statusbar", "add-tile", tile)
    adb("shell", "settings", "put", "secure", "sysui_qs_tiles",
        f"'custom({tile}),internet,bt,flashlight'")
    connect()
    verify_tile()
    if tile_only:
        tap("Disconnect", bottom=True)
        locate("Connect", bottom=True)
        return
    failures = []
    for theme in ("light", "dark"):
        try:
            capture_theme(theme)
        except (AssertionError, subprocess.SubprocessError) as error:
            failures.append(f"{theme}: {error}")
            adb("shell", "cmd", "statusbar", "collapse")
    return_catalog()
    if not failures:
        verify_ping_batches()
    tap("Disconnect", bottom=True)
    locate("Connect", bottom=True)
    assert not failures, "\n".join(failures)


if __name__ == "__main__":
    main()

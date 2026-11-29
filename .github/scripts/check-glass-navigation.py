"""Exercise bottom navigation and subscription editing on an isolated Android emulator."""

from base64 import urlsafe_b64encode
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re
import subprocess
import threading
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.v2ray.ang.glass"
REMOTE_LAYOUT = "/sdcard/glass-navigation.xml"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=25).strip()


def screen():
    adb("shell", "uiautomator", "dump", REMOTE_LAYOUT)
    return ET.fromstring(adb("exec-out", "cat", REMOTE_LAYOUT))


def labels(node):
    return tuple(part.strip() for key in ("text", "content-desc")
                 for line in (node.get(key) or "").splitlines() for part in (line, *line.split(", ")))


def locate(label, *, bottom=False, selected=False):
    deadline = time.monotonic() + 35
    while time.monotonic() < deadline:
        try:
            root = screen()
        except (subprocess.SubprocessError, ET.ParseError):
            continue
        matches = []
        parents = {child: parent for parent in root.iter() for child in parent}
        for node in root.iter("node"):
            if label not in labels(node):
                continue
            if selected:
                ancestor = node
                while ancestor is not None and ancestor.get("selected") != "true":
                    ancestor = parents.get(ancestor)
                if ancestor is None:
                    continue
            left, top, right, bottom_y = map(int, re.findall(r"\d+", node.get("bounds", "")))
            if right > left and bottom_y > top:
                matches.append(((left + right) // 2, (top + bottom_y) // 2))
        if matches:
            return (max if bottom else min)(matches, key=lambda point: point[1])
    visible = sorted({
        value for node in root.iter("node")
        for value in (node.get("text"), node.get("content-desc")) if value
    }) if "root" in locals() else []
    raise AssertionError(f"Android view not found: {label}. Visible labels: {visible}")


def tap(label, *, bottom=False):
    x, y = locate(label, bottom=bottom)
    adb("shell", "input", "tap", str(x), str(y))


def open_home():
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.v2ray.ang.ui.mobile.main.MainActivity")
    locate("Servers", bottom=True, selected=True)
    locate("Favorites")
    locate("Connect", bottom=True)


def capture(name):
    directory = Path("android-screenshots")
    directory.mkdir(exist_ok=True)
    data = subprocess.check_output(["adb", "exec-out", "screencap", "-p"], timeout=25)
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise AssertionError("Android capture must be a PNG")
    (directory / (name + ".png")).write_bytes(data)


def fixture_profile(name, port=18443):
    return (
        f"vless://00000000-0000-4000-8000-000000000001@127.0.0.1:{port}"
        f"?type=tcp&security=none&encryption=none#{name}"
    )


def import_catalog():
    profiles = "\n".join(fixture_profile(f"Fixture-{i:02}", port=18443 + i) for i in range(20))
    payload = urlsafe_b64encode(profiles.encode()).decode()
    adb("shell", "am", "start", "-n", PACKAGE + "/com.v2ray.ang.ui.UrlSchemeActivity",
        "-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", payload)
    locate("Fixture-00")


def current_fixture():
    root = screen()
    top = next(node for node in root.iter("node") if "Favorites" in labels(node))
    _, _, _, controls_bottom = map(int, re.findall(r"\d+", top.attrib["bounds"]))
    visible_fixtures = []
    for node in root.iter("node"):
        fixture = next((label for label in labels(node) if re.fullmatch(r"Fixture-\d{2}", label)), None)
        if fixture is not None:
            _, item_top, _, item_bottom = map(int, re.findall(r"\d+", node.attrib["bounds"]))
            if item_bottom > controls_bottom:
                visible_fixtures.append((item_top, fixture))
    assert visible_fixtures, "No catalog fixture row is visible"
    return min(visible_fixtures)[1]

def check_catalog():
    vpn_x, vpn_y = locate("Connect", bottom=True)
    search_x, search_y = locate("Search", bottom=True)
    assert vpn_x < search_x and abs(vpn_y - search_y) <= 16, "VPN and search must share one horizontal row"
    tap("Not connected")
    locate("Connection statistics")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap("Sorting and filters")
    tap("Show services")
    locate("Services")
    tap("Done")
    tap("LTE")
    locate("LTE", selected=True)
    locate("No matching servers")
    tap("Auto")
    locate("Fixture-00")
    capture("servers-light")
    starting = current_fixture()
    x, y = locate("Fixture-04")
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y - 380), "500")
    scrolled = current_fixture()
    assert scrolled != starting, scrolled
    locate("Favorites")
    tap("Home", bottom=True)
    tap("Servers", bottom=True)
    locate(scrolled)
    assert current_fixture() == scrolled
    locate("Auto", selected=True)
    tap("Search", bottom=True)
    adb("shell", "input", "text", "Fixture-01")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    locate("Fixture-01")
    tap("Subscriptions", bottom=True)
    tap("Servers", bottom=True)
    locate("Fixture-01")
    locate("Auto", selected=True)
    tap("Cancel", bottom=True)


class SubscriptionFixture(BaseHTTPRequestHandler):
    updated = threading.Event()

    def do_GET(self):
        if self.path != "/sub":
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.end_headers()
        self.wfile.write(fixture_profile("Subscription-Fixture").encode())
        self.updated.set()

    def log_message(self, *_args):
        pass


def check_subscriptions():
    tap("Subscriptions", bottom=True)
    locate("QR")
    locate("Import from clipboard")
    tap("Subscription")
    tap("Remarks")
    adb("shell", "input", "text", "CI-glass-sub")
    tap("Optional URL")
    adb("shell", "input", "text", "http://127.0.0.1:18443/sub")
    tap("Save")
    locate("CI-glass-sub")
    tap("CI-glass-sub")
    locate("Remarks")
    locate("Save")
    locate("Delete")
    tap("Back")
    locate("CI-glass-sub")
    capture("subscriptions-light")
    adb("reverse", "tcp:18443", "tcp:18443")
    with ThreadingHTTPServer(("127.0.0.1", 18443), SubscriptionFixture) as server:
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            tap("Update all")
            assert SubscriptionFixture.updated.wait(38), "The subscription refresh did not fetch the local fixture"
            tap("Servers", bottom=True)
            tap("Search", bottom=True)
            adb("shell", "input", "text", "Subscription-Fixture")
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            locate("Subscription-Fixture")
            tap("Cancel", bottom=True)
        finally:
            server.shutdown()
    print("Subscription form saved and reopened, and Update all fetched a local subscription")

def check_tabs(theme):
    tap("Settings", bottom=True)
    locate("UI settings")
    tap("UI settings")
    tap("UI settings")
    tap("VPN Doctor", bottom=True)
    locate("VPN Doctor", bottom=True, selected=True)
    capture("vpn-doctor-" + theme)
    tap("History")
    locate("History")
    tap("Servers", bottom=True)
    locate("Favorites")
    tap("Home", bottom=True)
    locate("Home", bottom=True, selected=True)


def main():
    adb("shell", "cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", "en")
    adb("shell", "cmd", "uimode", "night", "no")
    open_home()
    import_catalog()
    check_catalog()
    check_subscriptions()
    check_tabs("light")
    adb("shell", "cmd", "uimode", "night", "yes")
    open_home()
    locate("Fixture-00")
    capture("servers-dark")
    tap("Subscriptions", bottom=True)
    locate("CI-glass-sub")
    capture("subscriptions-dark")
    check_tabs("dark")
    print("All five destinations work in both themes")


if __name__ == "__main__":
    main()

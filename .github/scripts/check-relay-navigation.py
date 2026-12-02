"""Verify and capture the RELAY interface on an isolated Android emulator."""

from base64 import urlsafe_b64encode
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re
import subprocess
import threading
import time
from urllib.parse import quote
import xml.etree.ElementTree as ET

PACKAGE = "com.v2ray.ang.glass"
REMOTE_LAYOUT = "/sdcard/relay-navigation.xml"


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


def open_catalog():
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
        f"?type=tcp&security=none&encryption=none#{quote(name)}"
    )


def import_catalog():
    profiles = "\n".join(
        fixture_profile(("🇸🇪 Sweden " if i % 2 == 0 else "🇩🇪 Germany ")
                        + f"Fixture-{i:02}" + (" LTE" if i % 4 == 2 else ""), port=18443 + i)
        for i in range(20)
    )
    payload = urlsafe_b64encode(profiles.encode()).decode()
    adb("shell", "am", "start", "-n", PACKAGE + "/com.v2ray.ang.ui.UrlSchemeActivity",
        "-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", payload)
    locate("Sweden Fixture-00")


class SubscriptionFixture(BaseHTTPRequestHandler):
    updated = threading.Event()

    def do_GET(self):
        if self.path != "/sub":
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Subscription-Userinfo", "upload=1024; download=3072; total=1048576; expire=1980000000")
        self.end_headers()
        self.wfile.write(fixture_profile("Subscription-Fixture").encode())
        self.updated.set()

    def log_message(self, *_args):
        pass



def back():
    adb("shell", "input", "keyevent", "KEYCODE_BACK")


def check_catalog():
    locate("RELAY")
    locate("Subscription")
    locate("Ping")
    picker = locate("Subscriptions")
    vpn = locate("Connect", bottom=True)
    ping = locate("Test real delays")
    assert picker[0] < vpn[0] < ping[0] and abs(picker[1] - ping[1]) <= 8
    tap("LTE")
    locate("LTE", selected=True)
    locate("Sweden Fixture-02 LTE")
    assert all("Fixture-00" not in " ".join(labels(node)) for node in screen().iter("node"))
    tap("Wi-Fi")
    locate("Wi-Fi", selected=True)
    locate("Sweden Fixture-00")
    assert all("Fixture-02 LTE" not in " ".join(labels(node)) for node in screen().iter("node"))
    tap("Auto")
    locate("Auto", selected=True)
    locate("Sweden Fixture-00")
    tap("Add configuration")
    locate("Import from Clipboard")
    back()
    tap("More options")
    locate("Search servers")
    locate("Clean up profiles")
    back()


def update_subscription():
    tap("Subscriptions", bottom=True)
    locate("QR")
    locate("Import from clipboard")
    tap("Subscription")
    tap("Remarks")
    adb("shell", "input", "text", "RELAY-demo")
    tap("Optional URL")
    adb("shell", "input", "text", "http://127.0.0.1:18443/sub")
    tap("Save")
    locate("RELAY-demo")
    adb("reverse", "tcp:18443", "tcp:18443")
    with ThreadingHTTPServer(("127.0.0.1", 18443), SubscriptionFixture) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            tap("Update all")
            assert SubscriptionFixture.updated.wait(38), "Subscription update did not fetch the fixture"
            tap("RELAY-demo")
            locate("Subscription-Fixture")
            locate("RELAY-demo")
            tap("Subscriptions")
            locate("All subscriptions")
            tap("All subscriptions")
            locate("Sweden Fixture-00")
        finally:
            server.shutdown()


def capture_russian():
    adb("shell", "cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", "ru")
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.v2ray.ang.ui.mobile.main.MainActivity")
    locate("Серверы", bottom=True, selected=True)
    locate("Sweden Fixture-00")
    capture("01-servers-light")
    tap("Подписки")
    locate("Все подписки")
    locate("RELAY-demo")
    capture("03-subscription-picker")
    back()
    tap("Добавить профиль")
    locate("Импорт из файла")
    capture("06-add-menu")
    back()
    tap("Дополнительные параметры")
    locate("Поиск сервера")
    capture("07-more-menu")
    back()
    tap("Подписки", bottom=True)
    locate("RELAY-demo")
    locate("Обновить все")
    capture("04-subscriptions")
    tap("Настройки", bottom=True)
    locate("Ядро Xray")
    capture("05-settings")
    adb("shell", "settings", "put", "system", "font_scale", "1.6")
    time.sleep(2)
    assert locate("Интерфейс")[1] + 40 < locate("VPN")[1], "Settings must switch to one column at large font scale"
    adb("shell", "settings", "put", "system", "font_scale", "1.0")
    tap("О приложении")
    locate("Simply Connected")
    locate("На основе v2rayNG · GPL-3.0")
    about = {label for node in screen().iter("node") for label in labels(node)}
    assert "Обратная связь" not in about and "Telegram-канал" not in about
    capture("08-about")
    back()
    tap("Серверы", bottom=True)
    adb("shell", "cmd", "uimode", "night", "yes")
    locate("Sweden Fixture-00")
    capture("02-servers-dark")


def main():
    adb("shell", "cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", "en")
    adb("shell", "cmd", "uimode", "night", "no")
    open_catalog()
    import_catalog()
    check_catalog()
    update_subscription()
    capture_russian()
    print("RELAY catalog, filters, subscription update, routes and screenshot capture passed")


if __name__ == "__main__":
    main()

"""Exercise bottom navigation and subscription editing on an isolated Android emulator."""

import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.v2ray.ang.glass"
REMOTE_LAYOUT = "/sdcard/glass-navigation.xml"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=25).strip()


def screen():
    adb("shell", "uiautomator", "dump", REMOTE_LAYOUT)
    return ET.fromstring(adb("exec-out", "cat", REMOTE_LAYOUT))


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
            values = (node.get("text"), node.get("content-desc"))
            if label not in values:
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


def check_subscriptions():
    tap("Subscriptions", bottom=True)
    tap("Import")
    locate("Import from Clipboard")
    locate("Import from QR code")
    tap("Add subscription")
    tap("Remarks")
    adb("shell", "input", "text", "CI-glass-sub")
    tap("Save")
    locate("CI-glass-sub")
    tap("More options")
    tap("Edit")
    locate("Remarks")
    locate("Save")
    locate("Delete")
    tap("Back")
    locate("CI-glass-sub")
    print("Subscription form saved and reopened")


def check_tabs():
    tap("Settings", bottom=True)
    locate("UI settings")
    tap("UI settings")
    tap("UI settings")
    tap("VPN Doctor", bottom=True)
    locate("VPN Doctor", bottom=True, selected=True)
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
    tap("Wi-Fi")
    locate("Connect", bottom=True)
    tap("LTE")
    locate("Connect", bottom=True)
    tap("Auto")
    check_subscriptions()
    check_tabs()
    adb("shell", "cmd", "uimode", "night", "yes")
    open_home()
    tap("Subscriptions", bottom=True)
    locate("CI-glass-sub")
    check_tabs()
    print("All five destinations work in both themes")


if __name__ == "__main__":
    main()

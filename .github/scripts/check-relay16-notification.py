"""Exercise Smart Notification with a real VPN and a local SOCKS traffic fixture."""

from base64 import urlsafe_b64encode
from pathlib import Path
import re
import runpy
import threading
import time
from urllib.parse import quote

support = runpy.run_path(str(Path(__file__).with_name("check-relay15-notification.py")))
adb = support["adb"]
tap = support["tap"]
locate = support["locate"]
screen = support["screen"]
capture = support["capture"]
wait_for_view = support["wait_for_view"]
package = support["package"]
navigation = support["navigation"]
port = support["PROXY_PORT"]


def notification_row(root, title):
    parents = {child: parent for parent in root.iter() for child in parent}
    for node in root.iter("node"):
        if node.get("package") != "com.android.systemui" or node.get("text") != title:
            continue
        ancestor = node
        while ancestor is not None:
            controls = [child for child in ancestor.iter("node")
                        if child.get("content-desc") in ("Expand", "Collapse")]
            if controls:
                return controls[0]
            ancestor = parents.get(ancestor)
    return None


def show_notification(title, expanded):
    adb("shell", "cmd", "statusbar", "expand-notifications")
    locate(title)
    control = notification_row(screen(), title)
    action = "Expand" if expanded else "Collapse"
    if control is not None and control.get("content-desc") == action:
        left, top, right, bottom = map(int, re.findall(r"\d+", control.get("bounds", "")))
        adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
        time.sleep(0.4)


def pause(duration):
    show_notification("Connected", expanded=True)
    tap("Pause")
    tap(duration)
    tap("Pause", bottom=True)
    show_notification("VPN paused", expanded=True)
    locate("Resume")


def tile_action():
    component = package + "/com.v2ray.ang.service.QSTileService"
    adb("shell", "cmd", "statusbar", "add-tile", component)
    adb("shell", "settings", "put", "secure", "sysui_qs_tiles",
        f"'custom({component}),internet,bt,flashlight'")
    adb("shell", "cmd", "statusbar", "collapse")
    adb("shell", "cmd", "statusbar", "expand-settings")
    locate("VPN paused")
    capture("relay-qs-tile-paused")
    tap("VPN paused")
    adb("shell", "cmd", "statusbar", "collapse")
    locate("Disconnect", bottom=True)


def run():
    adb("shell", "cmd", "locale", "set-app-locales", package, "--user", "0", "--locales", "en")
    navigation["open_catalog"]()
    tap("Settings", bottom=True)
    tap("Interface")
    tap("Enable speed display")
    navigation["return_catalog"]()

    name = "🇸🇪 Sweden · QA"
    profile = urlsafe_b64encode(f"socks://127.0.0.1:{port}#{quote(name)}".encode()).decode()
    adb("shell", "am", "start", "-n", package + "/com.v2ray.ang.ui.UrlSchemeActivity",
        "-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", profile)
    tap("Import")
    locate("Sweden · QA")
    navigation["connect"]()

    with support["start_transfer"]() as transfer:
        try:
            assert support["TestProxy"].transfer_started.wait(12), "No traffic reached the VPN fixture"
            show_notification("Connected", expanded=False)
            capture("relay-vpn-notification-compact")
            show_notification("Connected", expanded=True)
            wait_for_view(lambda texts: all(label in texts for label in ("Stop", "Pause", "Ping"))
                          and any("Session:" in value for value in texts))
            capture("relay-vpn-notification-expanded")
            tap("Ping")
            wait_for_view(lambda texts: any("Measuring latency" in value or "Ping failed" in value
                                           or re.search(r"\d+\s*ms", value) for value in texts))
        finally:
            if transfer.poll() is None:
                transfer.terminate()

    pause("Until resumed manually")
    capture("relay-vpn-notification-paused")
    tile_action()
    pause("1 minute")
    adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
    time.sleep(75)
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    adb("shell", "cmd", "statusbar", "expand-notifications")
    labels = support["visible_text"](screen())
    if "VPN paused" in labels:
        print("Android deferred or blocked automatic resume. Trying the manual action.", flush=True)
        show_notification("VPN paused", expanded=True)
        tap("Resume")
    adb("shell", "cmd", "statusbar", "collapse")
    locate("Disconnect", bottom=True)
    pause("1 minute")
    tap("Stop")
    adb("shell", "cmd", "statusbar", "collapse")
    locate("Connect", bottom=True)
    print("Notification actions, VPN traffic, manual resume and stop verified.", flush=True)


if __name__ == "__main__":
    adb("reverse", f"tcp:{port}", f"tcp:{port}")
    with navigation["LocalProbeServer"](("127.0.0.1", port), support["TestProxy"]) as proxy:
        threading.Thread(target=proxy.serve_forever, daemon=True).start()
        try:
            run()
        finally:
            proxy.shutdown()

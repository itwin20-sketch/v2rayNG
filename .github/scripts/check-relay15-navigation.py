"""Capture the actual RELAY 1.5 interface and exercise the primary routes on Android."""

from pathlib import Path
import runpy
import subprocess
import time

support = runpy.run_path(str(Path(__file__).with_name("check-relay-navigation.py")))
adb = support["adb"]
tap = support["tap"]
locate = support["locate"]
back = support["back"]
capture = support["capture"]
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
    locate("Open RELAY")
    capture(f"notification-{theme}")
    adb("shell", "cmd", "statusbar", "expand-settings")
    locate("RELAY")
    capture(f"quick-settings-{theme}")
    adb("shell", "cmd", "statusbar", "collapse")


def main():
    adb("shell", "cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", "en")
    adb("shell", "cmd", "uimode", "night", "no")
    open_catalog()
    support["import_catalog"]()
    support["check_catalog"]()
    support["update_subscription"]()
    adb("shell", "cmd", "statusbar", "add-tile", PACKAGE + "/com.v2ray.ang.service.QSTileService")
    connect()
    failures = []
    for theme in ("light", "dark"):
        try:
            capture_theme(theme)
        except (AssertionError, subprocess.SubprocessError) as error:
            failures.append(f"{theme}: {error}")
            adb("shell", "cmd", "statusbar", "collapse")
    return_catalog()
    tap("Disconnect", bottom=True)
    locate("Connect", bottom=True)
    assert not failures, "\n".join(failures)


if __name__ == "__main__":
    main()

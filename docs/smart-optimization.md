# Smart Optimization and Update Banner

Development base: `relay-v1.9.0` (`3dfac55c`). The 1.9.1 branch stays unpublished.

| Area | Before | After |
| --- | --- | --- |
| App startup | The OTA screen decoded the cached snapshot when creating its ViewModel. | Snapshot decode runs on IO. The home banner uses the existing delayed, rate-limited check. |
| Background updates | Home resuming synchronized the WorkManager schedule each time before checking. | The banner synchronizes the existing unique work within its composition lifetime. Foreground checks still share the persisted daily limit and lock with the worker. |
| VPN traffic | Idle samples could repeat broadcasts. Direct-only traffic could refresh a proxy-only display. | The notifier publishes distinct proxy samples and clears its state on stop even if the service reference has gone away. The home catalog collects the traffic flow only while the details dialog is open. The native sampling interval is unchanged. |
| Widgets | State changes sent refreshes to all three providers. | A refresh is sent only to providers with installed widget instances. |
| Catalog and subscriptions | A batch inserted every new GUID at index zero. | One reversed batch is prepended, preserving order and retained identifiers without repeatedly shifting the list. |
| Smart Ping | TCP connect could remain blocked until its timeout after a batch was cancelled. | Cancellation closes the probe socket. Android DNS and the uninterruptible Xray call still use their existing deadlines. |
| Storage | Blanket deletion in the dedicated download directory and periodic retention for histories. | OTA deletion is limited to stale generated temporary APK names. Ping history remains bounded to 16 observations per server/network, Smart Connect journal to 60 entries, and VPN Doctor history to 4,000. |
| Update presentation | Modal update prompt with temporary deferral. | Inline catalog banner with persistent dismissal per version. Explicit user action starts the existing verified OTA flow. Settings still supports a manual check and installation. |

No heap leak was established by source inspection. Application startup, PSS, energy, UI frame times and end-to-end subscription IO require Android measurements. Synthetic cases exercise VLESS parsing, matching and index construction for 100, 250, 500, 1000 and 2000 entries using the reserved `.invalid` domain and no requests. They do not measure transport or Android MMKV.

## Samsung ADB measurement

Use identical Android build, hardware, application data, network conditions and display settings for both builds. Use a test device/profile for debug APKs because the debug key differs from the production key. Keep all personal configuration and APKs out of public logs.

```sh
pkg=com.v2ray.ang.glass
activity="$pkg/com.v2ray.ang.ui.mobile.main.MainActivity"
adb devices
adb shell am start -W -S "$activity"
adb shell dumpsys meminfo "$pkg"
adb shell dumpsys gfxinfo "$pkg" reset
# Scroll, filter, search and sort the same synthetic catalogue.
adb shell dumpsys gfxinfo "$pkg" framestats
adb shell dumpsys jobscheduler
adb shell dumpsys batterystats "$pkg"
adb exec-out screencap -p > relay-update-banner.png
```

- Repeat cold launches at least ten times per build. Compare medians of `TotalTime` and sample PSS immediately after launch, after catalog use, and after repeated VPN start/stop.
- Run paired, equal-length screen-off sessions on Wi-Fi and cellular with the same traffic. Compare batterystats and job activity. Measure Smart Connect transition time separately.
- Exercise banner display on a clean test build that identifies itself as older than the current published version. Check progress, download failure, retry, cancellation, system installation and dismissal over process restart. Verify manual update check stays available after dismissal. Avoid publishing a synthetic update.
- Capture the banner in both themes and each of the four RELAY font sizes, on narrow and wide layouts. Repeat with the screen locked or rotation during download. Verify selected tab and connection controls still work.
- Exercise import and reimport for all five sizes from local fixtures. To test refresh transport without an external provider, serve the same fixtures from a controlled local endpoint on a test network.

# Smart Ping 2.0 audit

Baseline: `bb4a47be` (`checkpoint-relay-v1.9.0-base`).

| Area | Finding |
|---|---|
| TCP | DNS and socket use the selected physical Android Network. The reported duration starts after DNS and measures only the endpoint TCP connect. Shared ingress can legitimately produce similar numbers across exit countries. |
| VLESS, Reality, XHTTP | TCP cannot confirm proxy authentication, Reality handshake, XHTTP transport, or the exit path. Explicit HTTP/3 XHTTP already excludes TCP. |
| Hysteria2 | Uses UDP. A TCP failure on the configured port cannot establish server unavailability. |
| CUSTOM | The speed-test builder accepts known first proxy outbounds and removes inbounds and routing. It measures the default outbound, not the complete routing behaviour of the custom profile. Unsupported or ambiguous configurations must remain unverified. |
| Proxy probe | JNI opens an isolated outbound-only Xray instance with two HTTP attempts, up to 12 seconds per request. It lacks per-socket Android Network binding. The worker currently refuses the probe when a VPN is the process default. |
| Results | Worker events carry a numeric result without actual method or failure category. Native errors collapse to -1 and can log exception details. The first failed recheck can lose a previously stale successful value. |
| Load and network changes | The batch launches one coroutine per target and accepts callback state as the sole post-probe network check. A coroutine deadline does not interrupt an in-flight JNI call. |
| VPN Doctor | The existing estimate uses availability, median latency and spread. Its formula has no freshness window or network-aware history and cannot infer actual tunnel drops from a single failed check. |

Device verification remains necessary for physical network transitions, OEM VPN behaviour and protocol interoperability.

## Implemented measurement policy

- Automatic mode chooses an isolated proxy probe when Android reports the tracked physical network as the process default. Otherwise TCP-capable profiles use an explicitly labelled endpoint check on the Android Network's DNS and socket factory. UDP and ambiguous configurations without a verified route leave the result unmeasured.
- The worker compares the physical network before and after the probe and rejects obsolete results. Each batch uses at most four workers. TCP uses the previous successful delay to size its initial connection timeout and the user's ceiling on retry. DNS uses the Android resolver. The JNI client uses its own deadlines and two attempts. An in-flight JNI probe cannot be stopped early without native changes and occupies its worker until it returns.
- Wi-Fi and cellular use separate keys for TCP and proxy results. A failed recheck preserves the previous result as stale until confirmation. Unexpected or unclassified results do not mark a server unavailable. Endpoint presets are Google, Cloudflare and Microsoft. Custom addresses must use HTTPS. The separate active-connection test address retains its existing setting.
- CUSTOM checks cover the verified default proxy outbound only. Routing rules from the original profile are not reproduced. A tracker defaulting to the VPN suppresses the isolated proxy probe to prevent it from being attributed to the wrong path.

## Connection Score

The catalog uses up to 16 proxy observations from the last seven days for the current network. At least three distinct observations are required. VPN Doctor uses its session sample window and can also deduct for observed same-network interruptions. Catalog probes do not establish that a real VPN session dropped.

Score = 100 minus these integer deductions:

- Availability: floor(60 × failures / observations).
- Latency: ceil(max(0, median successful latency − 100 ms) / 20 ms), capped at 25.
- Variability: ceil(max(0, spread of successful latencies − 25 ms) / 15 ms), capped at 15.
- Observed interruptions: two points each, capped at 10 and by the points remaining.

Without successful observations, latency and variation deduct their respective maxima. No observation from TCP fallback, cancellation or an unverified route enters the catalog history. The information stays outside Smart Connect selection rules.

## Device checks

Exercise a mixed subscription with VLESS Reality, VLESS XHTTP over TCP and HTTP/3, Hysteria2, and CUSTOM. Compare confirmed isolated proxy tests with TCP fallback while VPN is active. Move between Wi-Fi and cellular during a large batch and cancel a batch during a native check. Restart and refresh subscriptions, transfer a Smart Backup, and inspect both themes across all four font scales. Test in active VPN and Lockdown modes.

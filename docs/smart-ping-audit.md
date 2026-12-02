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

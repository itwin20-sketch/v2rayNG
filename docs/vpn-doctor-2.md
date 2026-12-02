# VPN Doctor 2.0

Base: `relay-v1.9.1`. The update reuses the existing quick, deep and service checks, Wi-Fi/LTE history and Connection Score thresholds.

| Evidence | Interpretation |
| --- | --- |
| Android has not validated the physical network | Warning. Check captive portal or connectivity. Validation alone does not determine the reason. |
| Core or TUN unavailable | VPN component unavailable. |
| Typed DNS, TCP, TLS or HTTP errors | The corresponding stage failed or produced an unexpected response. A timeout alone does not identify a failed server. |
| Xray outbound samples | Tests the active outbound. This does not exercise every app route. |
| Loopback proxy samples | Tests the verified local proxy route. Public IP observations and Google DoH answers apply to this path only. |
| Proxy address family with no observed default route on the TUN | Scope mismatch worth reviewing. This does not establish a leak. |
| Unavailable or unverified route | No direct fallback probing. The result remains unknown. |

The copied report contains only typed statuses, network class, route names and aggregate counts/latency. It excludes IP addresses, resolver addresses, SSIDs, server or service identifiers, credentials and URLs.

On Android, check Wi-Fi captive portal, LTE, disconnected and active VPN, DNS/TCP/TLS/HTTPS failures, IPv4-only and dual-stack networks, CUSTOM profiles with and without a verified route, and a handover mid-check. Compare observed proxy IP/DNS with Android routing outside Doctor in a controlled environment. Check report redaction and expanded recommendations in both languages.

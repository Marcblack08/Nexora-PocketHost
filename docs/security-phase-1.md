# Security phase 1 — private hosting baseline

This is a review branch, not a public-hosting release.

## Changes
- Bind the static HTTP server to IPv4 loopback only (127.0.0.1). No wildcard IPv4/IPv6 listener.
- Suspend UPnP, NAT-PMP and SSDP in both the UI and the public mapper API. Do not contact routers or attempt to remove unidentified historical rules.
- Close accepted sockets and pending work on stop. Avoid removing a newer server instance when an older instance exits.
- Do not restart hosting automatically after the Android service is killed. Remove multicast permission while discovery is disabled. Disable application cleartext traffic policy; local preview continues through the external browser and the raw loopback server.
- No public share links or LAN links advertised. The private loopback endpoint is not an authentication boundary against other local apps; never use it to serve secrets.

## Upgrade warning
A previous APK may have created router rules that remain until expiry. Inspect the router's admin panel and remove only confirmed PocketHost-owned rules. This branch intentionally does not delete rules with unknown ownership. Do not enable DMZ or expose UDP 1900/5351 to WAN.

## Next gates
1. Trusted Wi-Fi LAN mode, explicit per-session authorization, selected interface and subnet restrictions; check old forwarded ports before enabling.
2. Persistent mapping inventory with protocol, gateway identity, owner, actual external port and lease, verified ownership for UPnP deletion, NAT-PMP response validation, and safe cleanup/expiry. No permanent leases or blind protocol fallback.
3. Bounded SSDP/SOAP parsing, network-bound sockets, external reachability verification and TLS before public publication.
4. Test physical routers, CGNAT, IPv6, stop/delete/process-death, network switching and failed renewal; then review before enabling any external mode.

## Verification
Run `./gradlew :app:testDebugUnitTest :app:assembleDebug`. On Android, import a static ZIP, start it and open the private preview. Confirm another LAN device cannot connect to that port and that no UPnP/NAT-PMP/SSDP requests are sent. Stop the project and confirm the local connection closes. Tests do not replace physical router validation.

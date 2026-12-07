# Security phase 2 — temporary LAN preview

Default remains private loopback. LAN is explicit per project, per current default Wi-Fi network, and expires after 30 minutes. It is not a trusted network enrollment across sessions.

- Only a single RFC1918 IPv4 address, prefix /16–/30, and private on-link IPv4 gateway are accepted; no VPN or cellular.
- User confirms the network and checks that legacy forwarding/DMZ is absent. Service revalidates the exact network handle, interface, address, prefix and gateway before starting.
- LAN uses an ephemeral OS-assigned TCP port, not the project's fixed private-preview port. The real endpoint appears in the UI. Reject off-subnet, public, IPv6, network/broadcast and gateway source addresses.
- Revalidate network and expiry when accepting and serving requests; a service monitor closes expired or changed-network sessions. No automatic restart or renewal.
- UPnP, NAT-PMP and SSDP remain disabled. No public URL or router rules.
- HTTP LAN remains unencrypted and unauthenticated. Same-subnet clients can access all served content. Source-address checks and ephemeral ports are not authentication and cannot prove absence of forwarding, unusual NAT or a hostile local device. Use public test files only on trusted Wi-Fi.

## Tests
Run `gradle :app:testDebugUnitTest :app:assembleDebug` (JDK 17, Gradle 8.9).
On a physical Android phone: verify default private mode, confirm LAN consent, open the actual URL on a same-subnet device, reject off-subnet connections, stop and verify socket closure, change Wi-Fi and confirm session ends, test expiry, VPN and mobile-data denial, and check the router for zero new mappings. Test with two Android versions. Physical tests are required before merge.

## Remaining
Persistent mapping ownership/lifecycle, protocol parser limits and validation, TLS and external reachability checks are later phases. No public publication in this draft.

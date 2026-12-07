# Security phase 3 — router mapping foundation (not enabled)

## Implemented
- NatPmpCodec: exact packet length, version, TCP opcode, result, internal port, actual external port, finite lease and epoch. Strict deletion response and external-address response. Policy caps requested leases at 900 seconds, forbids public UDP and ports below 1024.
- IgdCodec: SSDP reply source must be the selected gateway; reject ambiguous/duplicate headers, unexpected ST, oversized datagrams and external URLs. Control endpoint must be literal gateway IPv4 HTTP, without user info or fragments. Bound XML to 256 KiB, prohibit DTD and external entities; require matching SOAP envelope/action/service for ownership lookup.
- MappingJournal: persistent private per-project intent and confirmed grant records, unique UPnP description token, pending/active/uncertain states. Persist before sending in the future; unresolved records block new intent. Reconciliation after restart marks unresolved grants uncertain instead of assuming expiration.
- SecurePortMappingManager: pure cleanup eligibility policy; UPnP requires exact token, owner network, client, port and finite lease. NAT-PMP cannot prove ownership with a token; same-process grant, matching network and consistent epoch are necessary but not sufficient against other local clients.
- Removed legacy mapper's live opening and deletion code. Public API rejects every request. No multicast permission or live router traffic.

## Still required
- Wire journal into a single-instance service, implement verified closed-state transition and persistent reconciliation UI; test Android persistence and process death. No journal records are created by production UI yet.
- Implement network-bound UDP/HTTP transport with no redirects/proxies, deadline and bounded retries; implement actual SSDP discovery and IGD SOAP requests; validate sender port for NAT-PMP and response status/action for all operations.
- Implement safe opening (preflight conflict check, write-ahead intent, verify actual grant), renewal and close/expiry lifecycle. UPnP lookup/delete is not atomic; NAT-PMP does not provide a per-rule owner token. Never delete unidentified historical mappings or blindly fall back after ambiguous requests.
- Public TLS endpoint and external reachability verification must precede any activation. Router-side HTTP cleartext exception requires tightly scoped transport, not global application cleartext.
- Test real routers including invalid, conflicting, permanent and oversized replies; network change, gateway reboot, power loss and cleanup failure. No public release before these gates.

Reference: RFC 6886 (https://www.rfc-editor.org/rfc/rfc6886.html) and RFC 6970 (https://www.rfc-editor.org/rfc/rfc6970.html).

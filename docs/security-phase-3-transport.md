# Phase 3 — read-only router transport

The Red screen now provides an explicitly authorized local router diagnostic. It uses the selected Wi-Fi Network and local IPv4, rejects VPN/cellular and network identity changes, and never opens, renews or deletes a mapping.

- NAT-PMP: send only the two-byte public-address query to the selected gateway UDP/5351; require the gateway and source port, validate version, opcode, result, length and returned address. The returned WAN address is not evidence of public reachability.
- SSDP: one multicast discovery request with TTL 1, bounded time and response count, accept only a validated gateway response. Multicast lock is held only during discovery.
- UPnP: bounded direct HTTP GET of the selected gateway description, no DNS, redirects, proxy, cookies or credentials. Reject ambiguous HTTP headers, compression, chunked or oversized replies. The raw socket is an intentional narrow local cleartext exception; global application cleartext policy remains disabled. Router descriptions that do not satisfy this strict subset are reported as unconfirmed, not as unsupported.
- MappingJournal is a process singleton; startup reconciliation marks previously pending/active records uncertain, and the Red screen reports unresolved records. No production UI creates mapping records yet. No legacy rule is modified.
- Public mapping API remains fail-closed. Actual SOAP mutation transport, conflict/ownership checks around every operation, verified deletion, lease renewal, integration with hosting lifecycle, Android persistence tests and HTTPS are outstanding.

## Device acceptance
On a trusted Wi-Fi with router owner's authorization, tap the diagnostic button and confirm. Verify packet capture contains only NAT-PMP public-address query, SSDP M-SEARCH and gateway description GET. Check that mapping table is unchanged. Test invalid router responses, chunked reply, Wi-Fi switch, timeout, VPN, and absence of router support. Never infer WAN reachability from a reported address. Run unit tests and assembleDebug; CI alone is not a physical router test.

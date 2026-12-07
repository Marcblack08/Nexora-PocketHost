# Public reachability audit — 0.7.0-beta.2

Scope: source review of beta.1 at 19e274423af551411bd705ea3a8d92b187b36bdb; beta.1 CI passed. No physical phone, router, ISP WAN or public DNS endpoint was available for testing.

## Confirmed application blockers and limitations
- P0: NetworkPortMapper.mapTcpPort/removeTcpPort always reject; PUBLIC_MAPPING_ENABLED=false. Automatic UPnP/NAT-PMP mutations do not exist yet. Discovery alone never opens a port.
- P0: manual HTTPS requires a trusted PKCS12 identity for exact DNS SAN, user authorization and router forwarding. The app does not obtain/renew a certificate or change DNS. IPv4-only, private default Wi-Fi with one suitable interface and no VPN; CGNAT/ISP firewall/double NAT remain external blockers.
- P1: publication stops on expiry (30 min), network change, process stop or certificate expiry. This is a test session, not an unattended 24/7 production service. Manual router forwarding must be removed by the operator after the session.
- P1: a server listening is not proof of public reachability. DNS can be wrong or stale, TLS may be rejected, external TCP 443 may not be routed to the displayed internal port. Only an independent client on another network can confirm.
- P1: prior diagnostics only reported WAN through NAT-PMP. UI title suggested all publication was suspended, even when manual HTTPS was available. SQLite description was also stale.
- P2: strict SSDP/HTTP/SOAP parsers may reject otherwise functional routers; no response is inconclusive. Actual router firmware behavior, TLS chain validation on device, firewall, IPv6 and sustained hosting have not been tested.

## Beta.2 changes
- Read-only WAN query through UPnP GetExternalIPAddress as well as NAT-PMP; no automatic mapping/deletion. Detect disagreement rather than trusting either.
- WAN numeric classification (shared 100.64/10, RFC1918, special, public candidate); no claim of actual Internet access.
- HTTPS-only per-session random public challenge at /_pockethost/check; compare expected value on a separate external client. No private data, no credentials, no automatic verification; cannot prove global availability for all users.
- Corrected settings labels and SQLite description; tests for WAN and SOAP response validation.

## Acceptance procedure
1. On trusted Wi-Fi, open Red and explicitly run Diagnosticar router. Note local IPv4, gateway and WAN class. If unknown, inspect the router admin page yourself. Compare the WAN IPv4 with an independent Internet public-IP check; a mismatch suggests upstream NAT or another egress path. Private/shared WAN needs operator/upstream-router action. A public candidate still does not prove inbound access.
2. Import an innocuous test ZIP, verify private HTTP, then authorized LAN HTTP from another device. Stop the server.
3. Configure a DNS name you control pointing to the actual public IPv4 (DNS-only, no stale AAAA). Obtain a trusted certificate (e.g. ACME DNS-01); import P12/PFX with matching key and chain. Never upload its password or private key to support.
4. Choose HTTPS manual in Proyectos and authorize. Reserve the phone's IPv4 in DHCP and forward only external TCP 443 to the exact internal HTTPS port shown by PocketHost. Do not use DMZ. If the router already serves something on port 443, do not overwrite that rule.
5. From a separate phone using mobile data (or another external network), open https://your-domain/_pockethost/check and compare session code. A valid HTTPS response with matching code proves that specific external client reached the running session. Test the root page and SQLite public endpoint, not private records. Record exact browser error if it fails.
6. DNS error: review DNS. Timeout/refused: check ISP CGNAT, WAN firewall and forwarding, phone listener. Certificate warning: review SAN, validity, trust chain and DNS target. HTTP 400: review Host/domain. Different code: wrong endpoint/cache/old session.
7. Stop session, remove manual rule, confirm the external endpoint no longer serves the session.

## Remaining release gates
Implement and test ownership-aware automatic mapping lifecycle and safe cleanup, certificate provisioning/renewal, stable supervised long-lived service with power/thermal monitoring, IPv6 strategy and external reachability verification. Do not claim worldwide availability until actual external testing. Public route behind CGNAT may require an external relay or public IP service; either is outside the current direct-only design.

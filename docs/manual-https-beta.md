# 0.7.0-beta.1 — manual HTTPS and SQLite

This is a test build, not a certified public hosting release.

## Local setup
1. Install the debug APK and import a ZIP containing index.html.
2. Use private mode or the trusted Wi-Fi LAN mode. The SQLite editor is available on each project card.
3. Export JSON before uninstalling or replacing an incompatible APK signature. Restore only to an empty database; restored records are private until explicitly published.

## Manual direct HTTPS (experimental, no automatic mapping)
- Prerequisites: trusted IPv4 Wi-Fi, permission to configure the router, reachable public IPv4, a DNS name and a PKCS12/PFX containing one matching server key and full trusted certificate chain. Exact DNS SAN required; no wildcard or self-signed bypass. This mode does not obtain a domain, public IP or certificate.
- Choose HTTPS MANUAL on the stopped project, select the certificate, enter its password and domain, and authorize public access. The key is held in process memory; do not share the original certificate or its password.
- Router configuration must be manual and narrowly scoped: TCP external 443 to the exact phone IPv4 and displayed internal port (9081–9180). No UDP, DMZ or broad firewall exceptions. Configure DNS to the WAN IP. Remove the rule at session end. The app never creates or deletes router rules in this beta.
- Verify from a separate network, not the same Wi-Fi; the link remains marked unverified. If your ISP uses CGNAT or blocks inbound TCP, direct access may not work. IPv6 public mode not implemented.
- Session ends after 30 minutes, network change, invalid certificate, or stop. No automatic publication after restart. TLS 1.2/1.3 with modern AEAD suites, exact Host allowlist, bounded HTTP headers, connection caps and a 60-second connection deadline. Long transfers may time out.
- Visitors read only the static site and explicitly published SQLite rows. No anonymous database writes, general backend runtime, user authentication or management web endpoint. Never import secrets into the static ZIP. Do not rely on this beta for sensitive data.

## Release gates
- GitHub CI unit tests and debug APK build.
- Physical Android 8+ test: install, private/LAN preview, SQLite CRUD, export/restore, persistence, project isolation, stop and network change.
- Test real trusted certificate on Android TLS stack and HTTPS from another network; verify rejected wrong certificates and Host values, session timeout and router state. Check temperature, power and Android battery restrictions on the old phone.
- Automatic UPnP/NAT-PMP opening/renewal/cleanup still disabled; transport currently read-only. Real router lifecycle tests and public-mode verification are outstanding. No release merge until explicitly reviewed.

# PocketHost Data — SQLite prototype

Each project can manage a separate SQLite database in Android's private database directory, outside sites/<id>. No separate database server, cloud service, paid API, raw SQL endpoint or database port. Native UI can add/update/remove records and export JSON through Android's document picker. Existing static ZIP hosting still works.

## Scope
- Key/value records, up to 100 per project, 64-character keys, 4 KiB UTF-8 values. Values can contain JSON text. This is not a general-purpose PostgreSQL/MySQL replacement.
- Records are private by default. Only explicitly published records are returned by GET /_pockethost/data on the project's own HTTP endpoint. No anonymous writes, CORS or direct SQLite access. Private mode is not a security boundary against other apps on the same phone; LAN mode is unencrypted. Published records are readable by all authorized network peers, so use non-sensitive public content.
- SQL uses parameter bindings and ContentValues. Database filenames require project UUIDs. Database-related extensions are blocked from static serving as defense in depth; never put credentials or private files into a ZIP.
- Export includes private records in plaintext JSON; use trusted storage. It is a logical data export, not a full SQLite backup; automated restore and encryption at rest are not implemented. Project deletion refuses if records remain. Android uninstall/storage clear can delete the database.
- Website code must integrate the documented API; arbitrary PHP, Node.js, server-side scripts and external databases are not emulated. No user login or authenticated client writes yet.

## Example
Import a ZIP with index.html from examples/database-site. In the project card choose BASE DE DATOS LOCAL, enter key title, value Mi tienda, mark publish and save. Start private preview and open the page; it reads the public data via same-origin fetch. Create a private record and verify it does not appear. Edit/delete and reload.

## Device acceptance
Test actual SQLite persistence across app process restart, separate projects with the same key, UTF-8 quota, private/public toggling, JSON export, project deletion guard, app uninstall warning, and simultaneous LAN requests. Current JVM tests cover key/value validation and HTTP boundary using a fake data provider, not Android SQLite itself.

## Internet availability
The direct hosting route still requires inbound IPv4 or reachable IPv6, firewall authorization and trusted TLS. CGNAT may make direct inbound hosting impossible without ISP changes or a relay. Public mapping remains disabled in this branch; live opening/renewal/deletion and HTTPS remain future gates. Old phones require security updates, reliable power, temperature checks and backup. No guarantee of zero total operating cost.

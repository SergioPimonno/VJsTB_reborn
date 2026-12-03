# COEX read-only Engine bridge — DE-07

Explicitly configured Java 21 adapter using the existing Engine SPI, COEX decoder
and bounded SNMP GET client. It is not a ServiceLoader provider or an installable
managed package yet. The preview UI continues to accept only its simulation
fixture; this library does not enable hardware connectivity through that UI.
No discovery, SET, GETNEXT/BULK, traps, default community or background thread.

Build the standalone engine, decoder and transport first, then `mvn verify
-DargLine=-Djava.awt.headless=true` here. Their JAR paths are configurable through
`ave.engine.jar`, `ave.coex.jar`, `ave.snmp.jar`. SNMP4J remains version 3.13.2
and a separate runtime JAR; no shading into the host. Coordinate 0.0.0 is local.

`Configuration` pins an explicit logical device ID, model, exact firmware text,
OID-version text and serial. `snmp(endpoint, supplier, timeout)` requires a
resolved unicast endpoint, a supplier of fresh community byte arrays and a
50..200 ms request timeout. The disposable supplied array is cleared after the
client copies it. No credential appears in metadata, error text or default logs.
Construction does not connect; connect creates a lazy client; only poll sends GET.

Each cycle verifies identity before output telemetry. The implemented documented
scope is single-card MX40 Pro/MX30/MX20/KU20/CX40 Pro, firmware text 1.5.0 or V1.5.0
(the configured spelling must match the wire exactly), slot count 1 and connected
slot 1. Card-based MX6000/MX2000, H/MCTRL and other firmware are not generalized.
Actual OID-version text is not specified in the document: callers must pin a
qualified value rather than assume it equals the firmware/document version.
All tests use clearly synthetic OID-version/serial values, not captured hardware.

Identity or topology uncertainty produces `qualification.telemetryAllowed=false`
and unknown port count/speed, without issuing subsequent port queries. The gate
runs again on every poll; a mismatch does not retain prior port values. Successful
gating only authorizes interpretation, not a healthy-device verdict. Malformed
counts/types/missing fields remain unknown. SNMPv2c device identity is provisional;
synthetic runs explicitly use sourceKind=simulation / identityQuality=fixture.

At most 64 ports, 32 OIDs per GET and 265 exact allowlisted OIDs. A cycle has a
1-second cooperative deadline checked before/after each request; the transport
may finish/cancel its bounded in-flight request after that point. Engine's
watchdog remains responsible for noncooperative providers. Requests never retry
inside the adapter; Engine owns backoff, stale values and the cache. Readings are
collected over a cycle, not claimed as an atomic device snapshot. Device time is
unknown. Closing cancels the transport and releases the UDP socket.

The current Engine SPI receives observed Sample.Identity model/firmware, never
configured values substituted for missing replies. Profile pins the configured
model/firmware and declares fixture/documented evidence, never hardware evidence.
Engine now supplies source.firmware from that sample and stops on identity/profile
change; previously cached values stay stale rather than moving to another device.
Per-field OID mapping remains in the decoder and this adapter.

Cached Adapter.ports() exposes validated single-slot LED descriptors and explicit
semantic-to-field references. Port count comes only from the qualified decoded
sample; blocked identity/topology removes descriptors. receiverCount maps to
receivingCards, never cabinetCount. Backup raw index and operating state remain
separate diagnostic fields: backupRole/backupFor/backupActive are unknown, because
their meaning is not established by those raw values. Metadata/Manager projection
do not issue extra GETs. Requires the Engine SPI with Adapter.ports/Profile/Identity;
the standalone library is still not an installed provider.

Protocol basis: [NovaStar COEX SNMP V1.5.0](https://oss.novastar.tech/uploads/2025/09/SNMP-Protocol-Instructions-V1.5.0.pdf),
printed pp. 1, 10, 12–14. Identity OIDs and slot status are read-only entries;
the decoder's README covers port-bit and backup interpretation. No backup-ready
value is inferred from a normal backup state or an undocumented link enum.

Tests: synthetic gates/count/type/deadline/cancel/concurrency, Engine cache/stop,
and real UDP loopback through SNMP4J -> decoder -> Engine, including pending-GET
stop and port rebind. No user equipment is contacted. Hardware qualification,
wire spelling/instance confirmation, richer provenance, credential/configuration
storage, production package loading and UI remain separate work.

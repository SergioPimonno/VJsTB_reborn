# Live System Monitor

Optional Device Engine consumer (Java 21). Work and acceptance are tracked under
AVE-DE-15-20261202; canonical research is in the user's `device engine` vault.

`MonitorSnapshot` reads schema 1 of the Engine's existing telemetry cache. It
keeps source identity, age/TTL, observed/stale/unknown/unsupported and physical
port descriptors. Backup role, readiness and activity are separate fields;
missing receiver counts stay missing. Port names and arbitrary field IDs are
never used to guess those semantics. Field coverage is not device health.

Additional age uses monotonic elapsed time. Values remain visible after TTL
expiry, with stale quality. A failed telemetry source does not prove a failed
process or video output. In particular, Resolume does not require its webserver:
system/process data may come independently from the future AVE Server Agent.
See canonical ADR-003; no API probes, enablement, capture or render hooks here.

This first artifact is a projection library, without an installed provider,
menu, polling thread, socket or native SDK. The next consumer layer will use
the existing AddonServices telemetry/monitoring leases, not a second poller.

## Verification

Run `mvn verify` here with Java 21 and the isolated Device Engine host SDK at
`../../testbuild/device-engine/led-scheme-test.jar` (or `-Dave.host.jar=...`).
JUnit covers absent values, false/zero, exact physical-port semantics, TTL,
malformed snapshots and independence from the Resolume API.

`tools/addons/MonitorLoadProbe.java` uses compiled Engine, Manager and Monitor
JARs to simulate 30 and 50 devices with two consumers each. It asserts shared
collectors and final resource cleanup and records local JVM timing/CPU/heap.
This is a short fixture workload, not hardware acceptance or a production
capacity limit. No NDI, real endpoint or screen is used.

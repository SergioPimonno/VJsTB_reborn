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

MonitorSession uses existing AddonServices telemetry/monitoring leases.
Opening or refreshing only reads the cache; start explicitly acquires one
target, and repeated start is idempotent. Each consumer owns its own lease.
Start revalidates the target and Engine generation. Refresh requests coalesce;
commands have a bounded serial queue. Closing rejects queued work immediately,
then releases resources off EDT. termination() reports cleanup failures.
The host revokes late acquisitions; a release failure requires Engine restart.
Cache failure preserves old values as stale without inventing process failure.

The artifact still has no installed provider, menu, socket or native SDK.
Constructing a session creates no thread; its first explicit read starts one
bounded I/O worker. Closing ends it. No hardware poller is created here.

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

tools/addons/MonitorSessionProbe.java combines the compiled host service
directory, Engine and Monitor. It checks two consumers/one collector,
publisher revocation, stale data and a real late acquisition after timeout,
then verifies all owned service/Engine/Monitor threads have ended.

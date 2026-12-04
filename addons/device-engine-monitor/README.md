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

DeviceMonitorAddon is a separately installed UI provider. Installation creates
no window, session or worker. Opening creates one MonitorPanel, with device
overview, parameters and physical ports, in Russian or English and the current
Swing theme. Its local timer reads cached state once a second; it never probes
hardware. Closing, Esc or module disable releases its consumer. There are no
project writes or numeric input fields. See GUIDE.md for controls.

The package requires Device Engine 0.0.0, addon API1, Java21 and host capabilities
packages.v1/addon-read-services.v1/addon-resource-leases.v1. It contains no Engine,
host classes, third-party SDK, socket transport or native binary. Build with
tools/addons/build_device_monitor.py into a fresh output directory. Coordinates
0.0.0 and application label3.0 are local development compatibility, not a release.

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

MonitorUiProbe installs the actual packages in temporary data and loads them
through private addon classloaders. It renders Swing into files without creating
windows, checks module absence/disable and sharing with Device Manager.

Project overlays (015): `project-diagrams.v1` returns detached rasters and exact
reference anchors from the existing signal/network painters. MonitorProject
reuses an image until context/revision/key changes and discards results after
invalidation. One explicit `device-manager/bindings` service lease reads its
private BindingStore through Manager, never through another package's files.
It does not retain physical monitoring. Missing Manager leaves the overview usable.

Screen scope follows saved edges in either orientation, stopping at other screen
nodes. A shared upstream device can belong to several screens; these are drawing
relationships, not inferred live signal flow. Sheet scope uses saved sheet IDs;
network placements participate via explicit linkedSchemaNodeId. Device/adapter
bindings are exact, duplicates/dangling references and stale binding feeds are rejected.
Status filters use field TTL and explicit port descriptors; ready never implies active.

`MonitorOverlaysProbe` installs real packages, creates a fixture project, binds
the Engine simulator through ManagerSession, operates Swing filter controls and
renders existing host diagrams. It verifies stable selection after sheet rename,
scene-switch invalidation, unchanged project JSON and zero workers/windows after
close. No real device, physical output or desktop interaction is involved.

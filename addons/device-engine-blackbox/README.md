# Show Black Box — optional local recorder

Task 016. Java 21 / host addon API 1. No Engine/Monitor private classes cross
the package boundary. Opening is passive; explicit Start samples the existing
Engine telemetry service and never acquires monitoring or performs device IO.
Close/disable flushes Stop and closes SQLite, scoped services, project view and
workers. The ordinary startup log is not reused as a telemetry database.

JournalProjection strips endpoint/credential/profile/raw-error/model/project-name
payloads. It records bounded scalar measurements and explicit port states,
timestamps and exact scope/device/port IDs. Arbitrary string values are omitted;
missing values remain unknown/unsupported, false and zero remain values.
Numeric measurements use periodic snapshots; discrete values/quality/connection
changes become sampled events. A cap produces a gap event, not silent success.
Time synchronization remains unknown without source evidence. No causal inference.
Manual incident text is intentionally retained as entered; HTML escapes it.

JournalStore uses SQLite segments, schema/application IDs, transactions,
journal_mode=DELETE, synchronous=EXTRA, max_page_count and reserved rollback-journal
space. Default: 8 MiB segment, 128 MiB data budget, 14 retained segments plus
two segments of journal/headroom, 20,000 rows/segment. Event payload <=64 KiB,
batch <=256 and half a segment. A single worker owns connections; construction
and reading absent history create no DB. History uses parameterized bounded
queries; it never rotates data. One explicit writer takes a file lock. Rotation
only deletes owned numbered segment files and refuses unresolved rollback journals.
Disk/full/schema errors are surfaced; corrupt files are not overwritten.

Sequence persists across segments/restarts; elapsedNanos is local to runId.
Wall-clock shifts are events. A killed test JVM leaves an uncommitted transaction
which is rolled back on reopening, preserving the committed record. SQLITE_FULL
can auto-rollback, so its original error survives JDBC cleanup and triggers one
bounded segment rotation. Actual physical power loss is a separate acceptance test.

One bounded session worker and a recording-only timer coalesce cache reads.
No per-event callback blocks Engine or EDT. Delayed sampling is recorded as a gap.
Source failure/recovery is explicit; recovery forces a snapshot. History page is
immutable, <=500 rows, with exact filters/cursor. Report exports that page, not
an implied whole-history export; it is a separate HTML file with escaped data.
Stop/close cancels queued operations and releases resources after in-flight IO.
Reports use the same worker; slow export/storage may delay a cache sample and
is accounted for by the delayed-sampling gap. No physical timing precision claim.

Dependency: Xerial SQLite JDBC 3.54.1.0, official without-natives and natives-windows
classifiers. Private runtime JARs belong only to this addon. The first package
targets Windows x64; other platforms need their matching runtime and acceptance.
The host JAR contains no org.sqlite classes. JDBC's registered global driver is
deregistered for this package loader; database/native handles close normally.
Pinned Xerial 3.54.1.0 leaves its VersionHolder metadata stream open. Before
connecting, the journal closes that exact private cached JarFile after version
initialization, using public APIs without changing global URL cache settings.
Installed-package acceptance renames all three JARs after disable on Windows.
The JVM may retain a loaded native library until class unloading/process exit;
this is not an active collector or recording process. Absent modules load none.

Build: Maven verify in this directory (default host is
../../testbuild/device-engine/led-scheme-test.jar). Native classifier can be set
with -Dsqlite.native.classifier for a separate platform build. Package:
python tools/addons/build_device_blackbox.py --output <new directory>.
Packaging selects exact runtime filenames, including licenses; stale build
outputs such as the all-platform SQLite JAR are never included.

Sources verified 04.12.2026:
- https://github.com/xerial/sqlite-jdbc/releases/tag/3.54.1.0
- https://github.com/xerial/sqlite-jdbc/blob/3.54.1.0/pom.xml
- https://github.com/xerial/sqlite-jdbc/blob/3.54.1.0/src/main/java/org/sqlite/JDBC.java
- https://www.sqlite.org/pragma.html#pragma_synchronous
- https://www.sqlite.org/pragma.html#pragma_max_page_count

Graphify find/impact/tests_for StartupLog (index adf13cf) confirmed its separate
startup-log purpose. Current Engine service and host lifecycles were read because
the graph predates Device Engine. Core StartupLog/App are intentionally unchanged.
# Снимки серверов

Полный набор до1024полей разбивается на связанные записи с partIndex/partCount,
общими run/elapsed/device. Лимит64KiB каждой записи сохраняется; значения и
привязки портов не отбрасываются. Общий предел sample/queue остаётся прежним.

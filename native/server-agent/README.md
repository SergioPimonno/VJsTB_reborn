# AVE Server Agent — Windows collector

Separate C++20 Windows x64 executable; Windows10+ SDK, static C++ runtime, only
OS DLL imports. No Java, NVIDIA SDK, video capture, injection, network listener,
service installation, scheduled task or autostart in this collector slice.
The host and base installer do not contain this executable. Launch is explicit.

Build with `./native/server-agent/build.ps1`. The script discovers installed MSVC
x64/Windows SDK, builds with /W4 /WX, and runs native metric checks. It changes
environment variables only in the calling build process. Output is build/.

Example, from the extracted directory:

```
ave_tb_server_agent.exe --id stage-server-01 --samples 3 --pid self --drive C --interfaces --displays --gpu --events
```

`--stream` explicitly keeps sampling until Ctrl+C, output disconnect or an error.
`--interval-ms` is 1000..60000 (default1000). Without optional switches only
system CPU/RAM are read. `--pid` selects exact process IDs (max16); `self` is
useful for diagnostics. No process enumeration, name guessing, command line or
executable path collection. Drives are explicit fixed-drive letters, no UNC or
mapped network-drive queries. Standard error contains fixed operation codes.

Protocol1: bounded UTF-8 JSON lines, max512KiB; agentVersion0.0.0, configured
agentId (logical identity, not serial number), per-process runId, monotonic
sequence/elapsedMs, UTC wallTime, collectionMs, fields, ports and event metadata.
Each field has scalar value/unit/quality/reasonCode/sampledElapsedMs. CPU uses
deltas, first sample is unknown; process CPU is normalized across logical CPUs.
PID creation time prevents treating a reused PID as continuous observation.
GetSystemTimes on multiple processor groups is explicitly unsupported rather
than labelled whole-machine CPU. Slow domains refresh at most every5seconds;
their original sample age is retained in every frame. Unknown is not zero.

GetIfTable2 reports logical and physical OS interfaces; it does not prove a
physical cabinet/LED path. IDs are interface LUIDs, not MAC addresses/names.
QueryDisplayConfig reads ONLY_ACTIVE_PATHS with bounded resize retries; its
target identifiers and configured refresh are not physical signal measurements,
render FPS or genlock. Console/session access errors remain real missing data.
DXGI reports adapter memory capacity and driver version; capacity is not current
VRAM usage. Vendor utilization/VRAM usage/sync await qualified NVAPI/NVML modules.
No vendor DLL is loaded by guessing an ABI. Resolume Web API is not contacted.

Events are the newest at most16 System warning/error/critical entries within
60seconds, refreshed every5seconds, with recordId/eventId/level/fileTime only.
No message, username, computer name or event payload. Repeated samples may contain
the same record; consumers deduplicate by agent/run/channel/record ID. A bounded
sample is not a complete event-log export: truncated/decodeFailures are explicit.

Close/broken output releases all local handles. No installation changes occur;
deleting the extracted package after closing its owned process removes this
slice. Do not terminate processes by a generic name. GUI/desktop are untouched.

Native tests cover deltas/reset/overflow/JSON bounds; Python acceptance exercises
the actual EXE for20samples, invalid CLI, own PID, opt-in domains, and broken or
blocked stdout. This is a local OS test, not a loaded media-server acceptance.
Authenticated remote transport, management-network restriction, Engine adapter,
explicit provisioning and remote cleanup are subsequent017 slices; this CLI is
not exposed as an unauthenticated service. Build/version/package measurements
belong to the tracked receipt; work status stays in the efficiency tracker.

Primary contracts read04.12.2026:
- https://learn.microsoft.com/en-us/windows/win32/api/processthreadsapi/nf-processthreadsapi-getsystemtimes
- https://learn.microsoft.com/en-us/windows/win32/api/processthreadsapi/nf-processthreadsapi-getprocesstimes
- https://learn.microsoft.com/en-us/windows/win32/api/sysinfoapi/nf-sysinfoapi-globalmemorystatusex
- https://learn.microsoft.com/en-us/windows/win32/api/netioapi/nf-netioapi-getiftable2
- https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-querydisplayconfig
- https://learn.microsoft.com/en-us/windows/win32/api/dxgi/nf-dxgi-idxgiadapter-checkinterfacesupport
- https://learn.microsoft.com/en-us/windows/win32/api/winevt/nf-winevt-evtrender

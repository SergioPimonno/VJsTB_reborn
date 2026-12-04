# AVE Server Agent — Windows collector

Separate C++20 Windows x64 executable; Windows10+ SDK, static C++ runtime, only
OS DLL imports. No Java, NVIDIA SDK, video capture, injection,
service installation, scheduled task or autostart. The TLS listener requires explicit --serve.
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
Each field has scalar value/unit/quality/reasonCode/sampledElapsedMs/ttlMs. Frames
include sampleIntervalMs; cached TLS replies advance elapsedMs without changing
the original sample timestamps or sequence. CPU uses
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

Close/broken output releases local handles. CLI sampling makes no installation
changes. TLS provisioning explicitly owns a private key/certificate; remove it
as described below before deleting the extracted package. Do not terminate
processes by a generic name. GUI/desktop are untouched.

Native tests cover deltas/reset/overflow/JSON bounds; Python acceptance exercises
the actual EXE for20samples, invalid CLI, own PID, opt-in domains, and broken or
blocked stdout. This is a local OS test, not a loaded media-server acceptance.
The TLS tests use an owned loopback server and explicit fixture credentials.
Build/version/package measurements
belong to the tracked receipt; work status stays in the efficiency tracker.

## Explicit TLS setup and removal

Provisioning/removal scripts require PowerShell7.2+; running the EXE does not.
Run as the intended ordinary agent user, in that user's Windows session:

```powershell
./provision.ps1 -Directory C:\AVE-private\stage-01
./ave_tb_server_agent.exe --serve --id stage-01 --listen 192.0.2.10 --port 50555 --allow 192.0.2.20 --identity C:\AVE-private\stage-01 --pid 1234 --interfaces --displays --gpu --events
```

Replace the example addresses/PID with explicit management-network settings.
Nothing enables a firewall rule, service, application API or startup entry.
Provisioning protects the new directory ACL before writing a random token and
public certificate/pin. The private key persists in the current user's CNG key
storage with its certificate in the dedicated **CurrentUser/AVE_ServerAgent**
store. This is not a trusted-root store; global trust is untouched. No PFX or
password file is written. Identity files are never included in the package.

Copy only the token to the AVE user's protected directory through a trusted
channel and verify the public SHA256 pin separately. Configure the optional
`ave-server-agent` adapter per its README. Never export the private key.
Changing identity requires pairing again; no automatic certificate acceptance.

The listener binds only the selected unicast IPv4, checks an explicit peer IP
allowlist (max8), then requires TLS1.2/1.3 and the token. Only SNAPSHOT is accepted;
no remote process/control/enable commands. One Engine connection shares all
consumers. Collection starts only after authentication, is cached at the selected
interval, and serves at most4replies/second. Handshake/read/write have5second
absolute deadlines and bounded buffers. Stop is checked while waiting.

```powershell
./ave_tb_server_agent.exe --stop --id stage-01
./remove-identity.ps1 -Directory C:\AVE-private\stage-01
```

Stop addresses only that named agent in the same Windows session. Removal checks
the public certificate against its pin, removes only that certificate and its
CNG private key, and preserves files for explicit cleanup. Remove the corresponding
Engine target and copied token, then restart Engine. No generic process termination
or removal of unrelated certificates. The executable directory can then be removed.

Additional primary TLS contracts:
- https://learn.microsoft.com/en-us/windows/win32/secauthn/acceptsecuritycontext--schannel
- https://learn.microsoft.com/en-us/windows/win32/api/schannel/ns-schannel-sch_credentials
- https://learn.microsoft.com/en-us/windows/win32/api/wincrypt/nf-wincrypt-pfximportcertstore

Primary contracts read04.12.2026:
- https://learn.microsoft.com/en-us/windows/win32/api/processthreadsapi/nf-processthreadsapi-getsystemtimes
- https://learn.microsoft.com/en-us/windows/win32/api/processthreadsapi/nf-processthreadsapi-getprocesstimes
- https://learn.microsoft.com/en-us/windows/win32/api/sysinfoapi/nf-sysinfoapi-globalmemorystatusex
- https://learn.microsoft.com/en-us/windows/win32/api/netioapi/nf-netioapi-getiftable2
- https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-querydisplayconfig
- https://learn.microsoft.com/en-us/windows/win32/api/dxgi/nf-dxgi-idxgiadapter-checkinterfacesupport
- https://learn.microsoft.com/en-us/windows/win32/api/winevt/nf-winevt-evtrender

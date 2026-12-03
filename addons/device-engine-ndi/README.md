# Shared media contract for NDI® integration

SDK-free Java21 core for the optional Inspector and ATPG sender. This module has
no host, ATPG, JNA, native binary or production transport dependency. Constructing
its objects creates no threads, UI, discovery or DLL load. Version0.0.0 is a local
development coordinate. It is not yet an installable working NDI backend.

NdiFormat validates positive progressive RGBX/BGRX geometry, even width, exact
reduced rational FPS, stride and byte budget. Decimal59.94 stays2997/50, distinct
from60000/1001. Odd ATPG dimensions remain valid for local/PNG/AVI paths; this
transport rejects them without silently changing image geometry.

NdiVideoFrame is an exclusive lease over an existing buffer range. The caller
must stop mutating or using its storage after transfer. Consumers see independent
read-only views, valid only during the lease. A lease is closed at most once;
the release callback runs once even if it throws. Invalid construction does not
transfer ownership: the driver still owns and must release its native frame.
This is not a native ABI structure, SDK timecode or a promise of zero-copy IPC.

LatestVideoFrame owns at most one pending frame. Replacement releases the previous
lease and increments applicationSkipped. Taking transfers ownership to the
consumer; shutdown releases the pending frame and rejects/releases late arrivals.
Callbacks run outside the mailbox lock. Application skips are not network loss.

NdiSenderSession owns one injected Transport. Starting with the same options is
idempotent; another name/format requires explicit Stop. Content can change on each
send without creating another source. send takes frame ownership on every path.
Transport must stop using frame storage before return OR throw; an asynchronous
native bridge must synchronize internally. Failed cleanup remains owned for
Stop/close retry. Factory failures must clean their own partial acquisition.
Calls are serialized and belong on a worker; a future process transport must
bound/interrupt its IPC calls and terminate only its own helper if native work
hangs. This core does not implement process isolation or cancellation of a
third-party unbounded transport.

NdiReceiveMetrics separates exact source name/address and receiver generation,
nominal video format, monotonic arrival age/TTL, received/receiverDropped counters,
queue depth, delta interval and applicationSkipped. Selection starts WAITING.
Performance updates cannot make stale video fresh; stop clears all fields.
Counter decreases mark reset and discard the delta. No network-loss estimate,
measured display FPS, sync or latency is synthesized.

Build: Java21/Maven verify. Simulation tests exercise ownership, cleanup failure,
format changes, missing runtime, source generations, monotonic wrap and counters.
NdiContractProbe combines the real ATPG core JAR with this JAR and independently
checks generated pixel motion through an injected sink. It does not send NDI.

Native integration follows ADR-004 in the canonical device engine documentation:
one separately distributed backend/runtime, an explicit helper process with its
own NDI_CONFIG_DIR, no global Access Manager edits, no auto-connect to all sources.
Actual SDK headers/ABI, license and per-platform packages must be recorded before
implementing the native bridge. Existing AddonServices only carries cached
JSON-compatible snapshots and leases; frame transport is not yet provided.

Primary references:
- [NDI documentation](https://docs.ndi.video/all/developing-with-ndi/sdk)
- [Frame types](https://docs.ndi.video/all/developing-with-ndi/sdk/frame-types)
- [Receiver](https://docs.ndi.video/all/developing-with-ndi/sdk/ndi-recv)
- [Sender](https://docs.ndi.video/all/developing-with-ndi/sdk/ndi-send)
- [Distribution](https://docs.ndi.video/all/developing-with-ndi/sdk/software-distribution)
- [NDI](https://ndi.video/)

NDI® is a registered trademark of Vizrt NDI AB. No SDK code, binaries or Tools
are included in this module.

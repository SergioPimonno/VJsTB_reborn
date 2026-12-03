# ATPG — optional local interface

One lazy `AveAddon` entry (`atpg`), two small JARs (`atpg-ui.jar`,
`atpg-patterns.jar`). No Engine dependency, NDI SDK, device connection,
idle playback, project mutation or automatic display output.

Choose one of 16 patterns, enter dimensions and its enabled parameters, click
Preview or Export PNG. Previous/next frame changes the exact unsigned64 index;
it wraps at the boundaries and does not start a clock. Undo/Ctrl+Z restores
input edits and pattern selection. An edit clears the previous preview.

The form uses the host MathExpr for numeric quantities, rejects fractional
pixels and accepts point/comma decimals. Frame ID is an exact decimal identifier,
not a floating-point quantity: expressions are deliberately unavailable there
to preserve all 64 bits. Required fit/resource checks precede worker allocation.
Only relevant fields are used; a disabled bar/gamma/frame value cannot block
another pattern. The Guide contains interpretation, budgets and operation help.

Preview samples at most 960×540 pixels in source coordinates, includes axis
endpoints and fits the available area without smoothing. No source framebuffer
or project renderer is copied. Export calls the existing PatternFrame streaming
writer at the full requested dimensions; preview scaling never changes output.
Use the exported PNG at 100% for individual-pixel inspection.

Each explicit preview/export starts at most one short-lived daemon; there is no
persistent executor/timer. Controls are disabled while busy, cancellation is
cooperative and interrupts the worker. Close discards late completions. A save
chooser cannot start an export after close or a changed form. Cancellation after
publication reports the saved file, not a fictional cancelled export. Existing
files are never replaced. Paths/errors are plain text; no automatic URI fetch.

The native addon window is lazy; installation or initialization creates no UI,
thread or project read. Closing releases preview/history. Ru/En bundles avoid
OS locale fallback and JAR URL caches to release Windows handles. Runtime module
disable follows the existing AddonManager lifecycle. No base menu entry exists
without the package.

Build `addons/device-engine-atpg` then this module with Java21/Maven `verify`.
The host provides MathExpr, StreamingPngWriter and addon API; no host classes are
shaded. `python tools/addons/build_atpg.py --output <fresh-directory>` creates the
ZIP/inventory/measurements using existing package helpers. Local version0.0.0,
label3.0, addon API1, Java21, products ave/custom, capabilities packages.v1,
project-context.v1, project-images.v1 and project-wiring-images.v1. Old hosts reject this package before loading.

Tests cover controls, full-size PNG, exact frame IDs/wrap/undo, invalid fields,
fit/resource guards, cancellation/published-file race, modal close and worker
cleanup. The host-only package probe exercises installation, idle/absent state,
preview/export, disable/rollback/JAR release and offscreen Ru/En/light/dark UI.
It does not constitute live native chooser/focus or physical-output acceptance.

The Project masks tab opens one scoped ProjectReadView on explicit activation.
Refresh lists screen/projection masks, canvas masks, gaps and overlays through
the existing host renderer. Preview is bounded to960×540; PNG retains source
resolution/alpha. Export requires a current preview and explicit crop choice
when placements exceed canvas bounds. Cancelling crop never opens the save
chooser. A scene/revision change clears the catalog/preview and releases the
view; the user refreshes explicitly. Modal changes/close cannot start stale
export. One short worker per explicit action waits for host work and decodes
PNG off EDT; no polling. Cancel is cooperative; a published export remains saved.
View/subscription/worker close with the window or package owner. Ru/En guide
contains operating details; the work panel shows actions, images and real errors.

The separate wiring catalog adds Screen signal wiring and Canvas signal wiring.
The host reuses SchemeRenderer.paintWiringDiagram, scene-wide controller/port
resolution, chain ordering/direction and configured backup labels. Original mask
clients still receive only their four kinds. Wiring is project intent, not live
telemetry; no controller state is inferred. Canvas placement/clipping and mesh
height use the same native geometry. Small-cell labels follow existing renderer
visibility rules. Model data and the drawing code stay in the host.

The Video tab captures the selected Test patterns settings, accepts exact rational
or decimal FPS and a positive integer frame count (MathExpr), then explicitly saves
lossless AVI through the existing optional FFmpeg component. Duration is determined
by count/rate; no playback loop is started. Export runs off EDT, progress updates
are coalesced, Cancel/close interrupt only this export and late completions are
discarded. A completed publication remains saved after a late cancel. Source/form
changes or close during the native chooser prevent stale export. Local undo/Ctrl+Z
restores FPS/count edits. Ru/En guide describes the format and separate runtime.
Package permissions
declare host.project.read, native.runtime and display.output. FFmpeg is an external optional host
component, not a fictional dependency in the managed-package graph; no binary is
bundled or installed automatically.

Playback uses the selected procedural pattern, exact nominal FPS, frames per pass
and optional repeat. One explicit worker follows monotonic elapsed time and skips
obsolete frames. One latest-frame mailbox coalesces EDT delivery, including the
final frame/completion; no catch-up queue accumulates. Static patterns share one
image. Render allocation is capped at16777216pixels/frame, independently of PNG
and video budgets; cancellation is checked before allocation and between rows.
Frame labels identify source images, never measured presentation FPS.

Play preview stays in the panel. Full screen requires Refresh displays and an
explicit selection (the first scan selects nothing). A borderless owned window
does not change display modes or request exclusive access. Default centered1:1
uses device pixels under HiDPI, with crop/black padding; optional Fit preserves
aspect with nearest-neighbour scaling. Display configuration is checked at most
once per second while frames arrive; a change stops output. Esc/window close,
Stop, leaving the Playback tab, workspace close and package disable release the
output and interrupt the owned worker. Idle activation does not enumerate
displays or create a timer/thread/window/process.

Next: common optional NDI backend (DE-14), including ATPG sender. Native-window,
monitor/HiDPI and media-server acceptance remain separate from headless rendering
and simulated-output checks. No compatibility or sync claim follows from them.

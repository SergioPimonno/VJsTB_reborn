# ATPG local patterns and PNG — DE-13

Java 21 optional-module foundation, separate from the host reactor/classpath.
Reuses the host's `StreamingPngWriter`; no copied PNG encoder, native library,
NDI, GUI, worker, playback scheduler or output-device access. The provided host
SDK is not embedded in this JAR. Local coordinate 0.0.0 is not a public release.

Build here: `mvn verify -DargLine=-Djava.awt.headless=true`.
The host defaults to `../../testbuild/device-engine/led-scheme-test.jar`;
override with `-Dave.host.jar=<absolute path>` when needed.

Windows CLI example (run from the repository root; the output folder must exist):

```text
java -Djava.awt.headless=true -cp "addons/device-engine-atpg/target/atpg-patterns.jar;testbuild/device-engine/led-scheme-test.jar" com.vjstb.ledscheme.deviceatpg.AtpgCli COLOR_BARS 1920 1080 output.png
```

Patterns: RED, GREEN, BLUE, WHITE, BLACK, COLOR_BARS, GRAYSCALE_H, GRAYSCALE_V,
CHECKER, PIXEL_GRID, GEOMETRY, MOVING_BAR, FRAME_ID, GAMMA_RAMP_H, GAMMA_RAMP_V,
FRAME_LABEL. Options: `--cell n`, `--bar n`, `--step n`, `--frame unsigned64`,
`--gamma value`. Defaults: cell 32 px (FRAME_LABEL: 4 px), bar min(16,width),
step 1 px/frame, frame 0, gamma 2.2. CLI exit 0 means file written; exit 2 reports
an error. `--gamma` is accepted only for the two gamma-ramp patterns.

- Colors are exact 8-bit RGB code values, full range 0..255. Bars are white,
  yellow, cyan, green, magenta, red, blue, black; floor(x*8/width) assigns every
  pixel. This is a simple 100% RGB pattern, not a standardized SMPTE/EBU chart.
- Grayscale covers black through white by floor(position*255/(size-1)); a
  single-pixel axis is black. It is a code-value ramp, not calibrated luminance
  or a gamma measurement. No ICC/HDR/color-management claims.
- Grid lines and geometry borders are exactly one pixel. Geometry's red centre
  uses floor(width/2), floor(height/2), with white border precedence. No smoothing.
- Moving bar wraps at the right edge, position=(unsigned frameId*step) mod width.
  It samples a requested frame; it neither schedules FPS nor measures latency.
- FRAME_ID encodes all 64 bits as an 8x8 cell grid, LSB at top left, row-major;
  white=1, black=0. Outside that square is black. The image must fit 8*cell on
  each axis. This binary fixture has no font-dependent human-readable label.
- FRAME_LABEL displays the same unsigned64 value in decimal, centred on black.
  White 5×7 digits use integer scale `cell`, one scaled pixel between digits,
  no system font or smoothing. All digits must fit: width >= (6*digits-1)*cell,
  height >= 7*cell. The tool refuses truncation instead of hiding high digits.
  A 20-digit maximum value requires 119*cell pixels of width.
- GAMMA_RAMP_H/V use `round(255 * t^(1/gamma))` for normalized position `t`.
  Gamma is positive and finite. Endpoints are exactly black/white; an axis of
  one pixel is black. `StrictMath` gives reproducible power samples, including
  extreme positive gamma values. This is a declared code-value transform,
  not an sRGB transfer curve, display calibration or a measured gamma result.
  Existing GRAYSCALE_H/V retain their original linear floor formula.

PNG is RGB/8-bit, generated one row at a time through the existing writer.
Row buffers use approximately 11 bytes per image-width pixel plus encoder buffers;
memory is independent of frame height. Horizontal invariant rows are reused;
vertical gamma is calculated once per row. No frame-sized image or axis LUT is
allocated. There is no 16K-side limit. Default
resource budgets: 268,435,456 pixels and width 1,000,000; the library accepts an
explicit larger Budget within integer-buffer limits. These are resource guards,
not supported-display limits. The CLI currently uses the default budget.

Export uses a temporary sibling file, then a move without replacement. Existing
targets, including a target appearing during export, are preserved. Cancellation
or interruption removes the temporary file. The library never starts threads;
the caller owns cancellation/scheduling and the returned frame needs no close.

Tests cover exact pixels, odd sizes, all patterns through PNG decoding, unsigned
64-bit frames/decimal labels, known power samples, extreme gamma endpoints,
width 30,001 px, bounds, cancellation/interruption and file races.
Existing `StreamingPngWriterTest` and `MaskStreamingExportTest` also pass.

`FrameRate` stores an exact positive int rational. Decimal59.94 remains2997/50;
60000/1001 is a different rate. Deadlines are computed from absolute frame index
using integer arithmetic and rounded up only at the nanosecond boundary; no
repeated rounded interval can accumulate drift. The nominal rate is not measured
presentation FPS. Extreme counts/times use BigInteger without silent overflow.

`PatternSequence` is a finite deterministic source with explicit frame count,
uint64 frame-ID wrap, exact raw byte estimate and advance validation that every
decimal frame label fits. `writeRgb24` writes tightly packed RGB rows to a caller-
owned stream; it never closes/flushes it, creates threads, or launches a backend.
The caller supplies a total output-byte budget, cancellation and frame-progress
callback. Only completed frames are reported. Working raster memory is one row.

Optional UI/package, project masks and wiring already exist in
`../device-engine-atpg-ui/` through host MaskImage/PixelGridRenderer/SchemeRenderer.
`AtpgVideoExporter.exportInstalled` uses the existing host FfmpegTool locator only
after an explicit request; it never downloads FFmpeg. The external runtime remains
optional, outside the package. Export streams RGB24 to one owned FFmpeg process,
encodes FFV1/bgr0 AVI with one encoder thread and preserves rational frame rate.
The caller supplies the finite sequence, raw-byte budget, cancellation and progress.
Only a completed nonempty temporary AVI is published, without replacing a target.
Stderr is drained into an8KiB tail; stdout is discarded. A short-lived watcher
destroys only this child on cancellation/interruption, including a blocked input
pipe. Finally removes temporary files and closes streams/watchers. No background
locator, process, SDK or polling runs during idle use of the pattern library.

Actual exporter round trips retain RGB, odd127×63 dimensions, frame count and
60000/1001 timing on installed FFmpeg8.0. Other player/runtime versions require
acceptance. FFV1/AVI currently serves as the exact lossless export backend; it
does not establish Resolume/SMODE playback compatibility. Matroska's tested default
timebase changed the rate, so requested input FPS alone is insufficient verification.
PlaybackTiming maps monotonic elapsed nanoseconds to the latest due frame, its
next exact deadline and finite completion or loop. BigInteger prevents overflow
at extreme rates; it owns no thread or actual clock. PatternFrame.render creates
a full-resolution RGB image only after an explicit pixel-budget check and checks
cancellation before allocation and between rows. Identical rows are copied;
gamma-vertical rows are filled once. The optional UI owns rendering and output.
NDI remains a separate optional backend.

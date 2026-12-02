# EDID offline reader — DE-12

Independent Java 21 library and offline CLI. It is not in the host reactor,
classpath or ServiceLoader. No runtime dependencies, UI, discovery, DDC access,
background workers or device writes. `0.0.0` denotes a local research artifact.

Run `mvn verify -DargLine=-Djava.awt.headless=true` here, then:

```text
java -jar target/edid-reader.jar src/test/resources/synthetic-1080p60.hex
java -jar target/edid-reader.jar captured.bin
java -jar target/edid-reader.jar convert captured.bin exported.hex
java -jar target/edid-reader.jar convert exported.hex roundtrip.bin
java -jar target/edid-reader.jar diff captured.bin roundtrip.bin
```

The CLI checks the 8-byte header, 128-byte alignment, declared extension count
and checksum of each block. It accepts at most 32 KiB BIN or 128 KiB ASCII HEX.
HEX permits digits and ASCII spaces/tabs/newlines, not address prefixes/comments.
Exit 0 means these implemented checks passed (and `diff` is identical); 1 reports detected data errors or byte differences;
2 reports malformed input or file I/O failure. A passing result is not EDID
conformance or proof that a source/display/cable supports a mode.

For undamaged EDID 1.3/1.4 base blocks the library decodes manufacturer/product/
unsigned serial and the four DTD slots. Progressive mono separate-sync timings
have a calculated frame rate. Interlace retains encoded vertical fields and
leaves frame rate unknown. Invalid geometry is reported without clamping.

CTA rev3 has bounded data-block/DTD parsing, explicit flags, numeric VIC/native
flags and vendor OUI. DisplayID 1.2/1.3/2.0 has bounded sections and its internal
checksum, raw data-block inventory and Type I/VII timings for block revisions
0/1. Unsupported revisions/fields remain opaque. Semantics from damaged
extensions are suppressed. Standard/established modes, other monitor descriptors,
stereo and sync semantics are outside this interpretation boundary.
SPWG notebook-panel DTD layouts are preserved without timing interpretation.
Non-zero DTD borders leave refresh unknown because their timing semantics are not handled.
`Document.bytes()`/`hex()` preserve all bytes, including unknown or damaged
blocks; neither repairs nor edits the source. Returned arrays are copies and
lists immutable. `convert` writes a new BIN/HEX file through a temporary sibling
and a move without replacement; existing targets are preserved. The output folder
must already exist. Damaged EDID can be copied byte-exactly, with issues printed
and exit 1; export never repairs a checksum. The input file is unchanged.

`diff` compares every byte, including unknown blocks, extension count and checksum.
Absent bytes differ from zero bytes. Output includes block/local/absolute offsets,
shows at most 64 changes and reports the total. Library `EdidDiff` retains the full
bounded difference list. Identical bytes do not imply semantic completeness or
device compatibility; two identical damaged files still produce CLI exit 1.

## Evidence and provenance

The checked-in fixture is synthetic: ABC, product 0x1234, serial 0xffffffff;
1920x1080 active, 2200x1125 total, 148.5 MHz, 60 Hz. It is not a hardware capture
or a monitor template. Tests cover damage, endian/bit fields, unknown blocks,
four DTD slots, interlace, strict input bounds and byte-exact BIN/HEX round-trip.

Field layout was checked against the primary Linux DRM implementation at v6.18:
[drm_edid.h](https://raw.githubusercontent.com/torvalds/linux/v6.18/include/drm/drm_edid.h)
and [drm_edid.c](https://raw.githubusercontent.com/torvalds/linux/v6.18/drivers/gpu/drm/drm_edid.c).
They are implementation references, not the normative VESA specification.
This module uses independently written parsing and validation; no vendor SDK
or copied Linux runtime is packaged.

The optional UI and provenance store are in `../device-engine-edid-ui`.
Remaining interpretation boundaries include VIC-to-mode tables, HDR/audio/vendor
payloads, additional DisplayID timing types, preferred modes and cross-section
consistency. Real-device writes require a separately confirmed adapter and
permission; hardware support has not been established.

Extension layouts were checked against Linux DRM
[DisplayID framing](https://raw.githubusercontent.com/torvalds/linux/v6.18/drivers/gpu/drm/drm_displayid.c)
and [structures](https://raw.githubusercontent.com/torvalds/linux/v6.18/drivers/gpu/drm/drm_displayid_internal.h),
plus the maintained edid-decode [CTA parser](https://raw.githubusercontent.com/gjasny/v4l-utils/master/utils/edid-decode/parse-cta-block.cpp)
and [DisplayID parser](https://raw.githubusercontent.com/gjasny/v4l-utils/master/utils/edid-decode/parse-displayid-block.cpp).
These are implementation references, not a normative conformance suite. The
extension reader is read-only and base DTD editing retains all extension bytes.

## Explicit DTD replacement

`EdidTimingEditor` generates one replacement DTD from explicit timings in an
existing EDID 1.3/1.4. The selected slot (0..3) must already be a decoded,
borderless progressive mono separate-sync DTD. Base checks must pass. The API
does not replace monitor descriptors, infer SPWG/interlace/borders, create a new
EDID identity, or infer device capability. Physical image dimensions remain as
in the template. The selected timing fields and base checksum are updated;
all other bytes and every extension, including damaged extensions, are retained.

Clock range is intentionally 10..655.35 MHz in exact 10 kHz steps, with no silent
rounding. Active/blank fields fit 12 bits, horizontal porch/sync 10 bits, vertical
porch/sync 6 bits; front/sync/back porches must be positive. The resulting mode
is **calculated, not device-verified**. Other advertised modes/ranges/extensions
are not reconciled, so full EDID conformance is not claimed.

Example: change the synthetic 1080p60 fixture to a calculated 1080p50 DTD:

```text
java -jar target/edid-reader.jar set-dtd src/test/resources/synthetic-1080p60.hex calculated-1080p50.bin 0 148500000 1920 720 1080 45 528 44 4 5 + +
```

Arguments after the paths: slot, clockHz, hActive, hBlank, vActive, vBlank,
hFront, hSync, vFront, vSync, hPolarity, vPolarity. Polarity must be `+` or `-`.
Output must be new; no file overwrite or hardware write occurs. Exit 1 retains
any extension errors, exit 2 rejects unsupported input or an existing target.

The field packing was checked against the Linux DRM header linked above and
[v4l-utils edid-decode, detailed_timings](https://raw.githubusercontent.com/gjasny/v4l-utils/master/utils/edid-decode/parse-base-block.cpp)
(accessed 2026-12-02). These are implementation references, not a normative
VESA conformance certificate. The independent decoder executable was unavailable;
fixed expected-byte fixtures and byte-difference bounds are used in tests.

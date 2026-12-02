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

CTA, DisplayID and other extensions are identified by tag, checksum checked,
and preserved without semantic decoding. Standard/established modes, other
monitor descriptors, stereo and sync semantics are outside this first slice.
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

Next boundaries: extension semantics, editing/generation with provenance,
optional package integration and UI. Real-device writes require a separately
confirmed adapter and permission; hardware support has not been established.

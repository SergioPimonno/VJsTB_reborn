# Java dependency review

`deslop-please` and its linked Python/TypeScript port do not analyse Java. This tool is a separate, limited audit; it does not emit or suppress their diagnostics.

From the repository root, compile both modules with Java 21, then run:

```powershell
& "$env:JAVA_HOME/bin/jdeps.exe" --ignore-missing-deps -verbose:class -filter:none core/target/classes app/target/classes > outputs/structure-audit-20261128/jdeps-after.txt
python tools/structure-audit/java_dependencies.py after
```

The report records top-level class/package strongly connected components, Maven-module direction, source sizes and getter-use candidates. It collapses nested classes into their owning source file. Only `core`/`app` sources are included; external model dependencies and reflective/runtime edges are not covered. Getter occurrences are a text search, not semantic `field-leak` detections. A dependency cycle needs design review; not every cycle is a defect.

The `before` snapshot was captured before the theme refactor. Do not regenerate it from the current source tree. `after` additionally checks the chosen theme boundaries: immutable format vocabulary is independent, node parsing does not depend on the theme document/storage/factories, and document parsing does not depend on storage/factories. Other cycles remain visible in the report.

See `docs/next-version/STRUCTURE_AUDIT_2026-11-28.md` for the rationale, diagrams, remaining review work and verification.

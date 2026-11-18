"""Source inventory for the UI/API parity review, not a proof of semantic coverage.

Run from any directory. Uses only the checkout; never attaches to the running app.
Method-name matches are intentionally labelled candidates: overloads, nested helpers and
direct bean edits still need review. Keeping evidence beside the checklist prevents a
new operation from being mistaken for complete coverage of an entire editor.
"""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
BASE = "src/main/java/com/vjstb/ledscheme"


def source_lines(path):
    text = path.read_text(encoding="utf-8-sig")
    # Keep line numbers stable while removing comments and string contents.
    return re.sub(r'/\*.*?\*/|//[^\n]*|"(?:\\.|[^"\\])*"',
                  lambda m: "\n" * m.group().count("\n"), text, flags=re.S).splitlines()


def run():
    model = ROOT / "core" / BASE / "service/AppModel.java"
    declarations = []
    for n, line in enumerate(source_lines(model), 1):
        match = re.match(r"\s+public\s+(?!class\b|record\b|enum\b|interface\b)(?:[\w.<>,?\[\] ]+)\s+(\w+)\s*\(", line)
        if match:
            declarations.append((match[1], n))
    ui = list((ROOT / "app" / BASE / "ui").rglob("*.java"))
    api = list((ROOT / "core" / BASE / "api").rglob("*.java"))
    api += list((ROOT / "app" / BASE / "api").rglob("*.java"))
    names = {name for name, _ in declarations}
    refs = {name: {"ui": [], "api": []} for name in names}
    direct = {}
    for kind, files in (("ui", ui), ("api", api)):
        for path in sorted(files):
            edits = set()
            for n, line in enumerate(source_lines(path), 1):
                for called in re.findall(r"\.\s*(\w+)\s*\(", line):
                    if called in names:
                        refs[called][kind].append(f"{path.relative_to(ROOT).as_posix()}:{n}")
                    if kind == "ui" and called.startswith("set") and called not in names:
                        edits.add(called)
            if edits:
                direct[path.relative_to(ROOT).as_posix()] = sorted(edits)
    operations = []
    for path in api:
        for name in re.findall(r'(?:ApiOperation\.op|op|read|write|edit|lifecycle|screenWrite|cabinetWrite|sceneWrite)\s*\(\s*(?:r\s*,\s*)?"([a-z][A-Za-z0-9]*(?:\.[A-Za-z0-9]+)+)"', path.read_text(encoding="utf-8-sig")):
            operations.append(name)
    lines = ["# Аудит поверхности инженерного редактирования", "",
             "Срез исходников: 2026-11-18. Генератор: `tools/api/audit-engineering-surface.py`.", "",
             f"Проанализировано UI-файлов: **{len(ui)}**; публичных объявлений AppModel: **{len(declarations)}**; "
             f"явных имён операций API в исходниках: **{len(set(operations))}**.", "",
             "Это индекс доказательств для ручной проверки, **не процент готовности**. Совпадение имени метода "
             "в API означает только найденную ссылку; не доказывает покрытие перегрузок, всех аргументов, "
             "чтения результата, отмены или тестов. Ссылки на UI могут отсутствовать при вызове через helper. "
             "Сгенерированные/динамические операции, ссылки на методы `::` и методы других сервисов требуют отдельного ревью.", "",
             "Целевые разделы и критерии: [FULL_ENGINEERING_PARITY.md](FULL_ENGINEERING_PARITY.md).", "",
             "## Публичные действия и запросы модели", "",
             "Повторные строки — перегрузки. Методы чтения оставлены: без них агент не сможет проверить правку.", "",
             "| Метод | Строка AppModel | Найдено в UI | Найдено в API | Статус проверки полноты |",
             "|---|---:|---|---|---|"]
    for name, n in declarations:
        evidence = refs[name]
        def compact(items):
            return "; ".join(f"`{p}`" for p in items[:3]) + (f" (+{len(items)-3})" if len(items) > 3 else "") if items else "—"
        lines.append(f"| `{name}` | {n} | {compact(evidence['ui'])} | {compact(evidence['api'])} | Не проверено |")
    lines += ["", "## Редакторы с дополнительными setter-вызовами", "",
              "Здесь смешаны редактирование предметной модели и свойства Swing. Это список кандидатов для "
              "проверки каждого редактора, а не список готовых API-команд. Swing-оформление исключать после "
              "проверки; сохранение проектных параметров через bean setter включать в покрытие.", ""]
    for path, setters in sorted(direct.items()):
        lines += [f"### `{path}`", "", ", ".join(f"`{s}`" for s in setters), ""]
    lines += ["## Найденные имена API", "", ", ".join(f"`{op}`" for op in sorted(set(operations))), ""]
    target = ROOT / "docs/external-api/EDITABLE_SURFACE_AUDIT.md"
    target.write_text("\n".join(lines), encoding="utf-8")
    print(f"UI files={len(ui)}; AppModel declarations={len(declarations)}; API names={len(set(operations))}; report={target}")


if __name__ == "__main__":
    run()

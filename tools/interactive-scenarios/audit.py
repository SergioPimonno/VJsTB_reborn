"""
Audit of the interactive scenarios (INTERACTIVE_SCENARIOS) against the application.

    python audit.py <scenarios.json> [--out report.md]

<scenarios.json> is the server record ({"payloadJson": "..."}), the admin export (a list or {"scenarios": [...]}), or
the output of build_full_scenarios.py. Fetch the live record with:

    curl -sk https://138.16.177.176:8443/api/library/singleton/INTERACTIVE_SCENARIOS -o server-scenarios.json

Checks (a failing check is a defect of the scenario, not of this script):
  1. shape    ids are unique; every step has a title and a body; 4..13 steps; the HTML tags are balanced;
              an image decodes; a hotspot is a rectangle inside the picture (0..1 fractions, with a positive size);
  2. labels   every «quoted» label of a body exists as text of the application (i18n *_ru.properties of app/core/add-ons
              and Russian string literals of the code), so a button that was renamed or removed is caught;
  3. menus    «Menu → Item» paths must exist in menu-map.json (the real top menu);
  4. stale    phrases listed in stale-phrases.txt (one per line, "phrase # why") must not appear;
  5. coverage coverage.json lists the features of the application with the words that show a scenario covers them;
              a feature that no scenario mentions is reported as a gap.
"""
import argparse
import base64
import glob
import io
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, '..', '..'))


def load_scenarios(path):
    data = json.load(io.open(path, encoding='utf8'))
    if isinstance(data, dict) and 'payloadJson' in data:
        data = json.loads(data['payloadJson'])
    if isinstance(data, dict):
        data = data.get('scenarios', [])
    return data


def app_text():
    parts = []
    patterns = [ROOT + '/app/src/main/resources/i18n/*_ru.properties', ROOT + '/core/src/main/resources/i18n/*_ru.properties',
                ROOT + '/addons/*/src/main/resources/**/*_ru.properties']
    for pattern in patterns:
        for f in glob.glob(pattern, recursive=True):
            parts.append(io.open(f, encoding='utf8').read())
    parts.append(io.open(ROOT + '/core/src/main/resources/designer/index.html', encoding='utf8').read())  # the browser designer
    for pattern in (ROOT + '/app/src/main/java/**/*.java', ROOT + '/core/src/main/java/**/*.java',
                    ROOT + '/addons/*/src/main/java/**/*.java'):
        for f in glob.glob(pattern, recursive=True):
            parts.append(io.open(f, encoding='utf8', errors='ignore').read())
    return '\n'.join(parts).lower()


def plain(html):
    return re.sub(r'\s+', ' ', re.sub(r'<[^>]+>', ' ', html or '')).strip()


def normalise(label):
    label = re.sub(r'<[^>]+>', '', label).replace('…', '').replace('...', '').strip(' .,:;')
    return re.sub(r'^[+✕＋✎⧉🗑▲▼\s]+', '', label).lower()


def balanced(html):
    stack = []
    for m in re.finditer(r'<(/?)([a-zA-Z0-9]+)[^>]*?(/?)>', html or ''):
        closing, tag, selfclose = m.group(1), m.group(2).lower(), m.group(3)
        if tag in ('br', 'img', 'hr') or selfclose:
            continue
        if closing:
            if not stack or stack[-1] != tag:
                return False
            stack.pop()
        else:
            stack.append(tag)
    return not stack


def check_shape(scenarios):
    problems = []
    seen = set()
    for s in scenarios:
        sid = s.get('id', '?')
        if sid in seen:
            problems.append((sid, 0, 'duplicate id'))
        seen.add(sid)
        steps = s.get('steps', [])
        if not (4 <= len(steps) <= 13):
            problems.append((sid, 0, 'steps: %d (expected 4..13)' % len(steps)))
        for i, st in enumerate(steps, 1):
            if not st.get('title', '').strip():
                problems.append((sid, i, 'empty title'))
            if not plain(st.get('bodyHtml')):
                problems.append((sid, i, 'empty body'))
            if not balanced(st.get('bodyHtml')):
                problems.append((sid, i, 'unbalanced HTML tags'))
            img = st.get('imageBase64')
            if img:
                try:
                    raw = base64.b64decode(img)
                    if not (raw[:2] == b'\xff\xd8' or raw[:4] == b'\x89PNG'):
                        problems.append((sid, i, 'image is neither JPEG nor PNG'))
                except Exception:
                    problems.append((sid, i, 'image is not valid base64'))
            x, y, w, h = (st.get(k) for k in ('hotspotX', 'hotspotY', 'hotspotWidth', 'hotspotHeight'))
            if any(v is not None for v in (x, y, w, h)):
                if None in (x, y, w, h) or w <= 0 or h <= 0 or x < 0 or y < 0 or x + w > 1.0001 or y + h > 1.0001:
                    problems.append((sid, i, 'hotspot outside the picture: %s' % ((x, y, w, h),)))
                if not img:
                    problems.append((sid, i, 'hotspot without a picture'))
    return problems


def check_labels(scenarios, hay):
    found = []
    # a «quoted» lesson title ("Дальше — урок «Первый чертёж»") is a reference, not a label of the application
    titles = {re.sub(r'^[A-Za-zА-Я]\d+\.\s*', '', s.get('title', '')).lower().rstrip('.') for s in scenarios}
    for s in scenarios:
        for i, st in enumerate(s.get('steps', []), 1):
            text = st.get('title', '') + ' ' + st.get('bodyHtml', '')
            for m in re.finditer(r'«([^»]{2,70})»', text):
                label = normalise(m.group(1))
                if len(label) < 3 or '×' in label or any(label in t or t in label for t in titles if len(t) > 8):
                    continue
                for part in [p.strip() for p in re.split(r'[›→]', label) if p.strip()]:
                    if part not in hay:
                        found.append((s.get('id', '?'), i, part))
    return found


def check_menus(scenarios):
    """Every «Menu → Item» of a text must be an item of that menu in menu-map.json (the top menu as it is now)."""
    path = os.path.join(HERE, 'menu-map.json')
    if not os.path.exists(path):
        return []
    menus = {k: v for k, v in json.load(io.open(path, encoding='utf8')).items() if not k.startswith('_')}
    names = sorted(set(menus) | {'Справка', 'Предпочтения'}, key=len, reverse=True)
    pattern = re.compile(r'«\s*(%s)\s*→\s*([^»]+)»' % '|'.join(re.escape(n) for n in names))
    found = []
    for s in scenarios:
        for i, st in enumerate(s.get('steps', []), 1):
            text = re.sub(r'<[^>]+>', '', st.get('title', '') + ' ' + st.get('bodyHtml', ''))
            for m in pattern.finditer(text):
                menu, item = m.group(1), m.group(2).strip().rstrip('…').strip()
                first = re.split(r'\s*→\s*', item)[0].rstrip('…').strip()
                items = menus.get(menu)
                if items is None or not any(first.lower() == x.lower() or first.lower().startswith(x.lower()) for x in items):
                    found.append((s.get('id', '?'), i, '«%s → %s» — в меню «%s» нет такого пункта' % (menu, item, menu)))
    return found


def check_stale(scenarios):
    path = os.path.join(HERE, 'stale-phrases.txt')
    if not os.path.exists(path):
        return []
    phrases = []
    for line in io.open(path, encoding='utf8'):
        line = line.strip()
        if line and not line.startswith('#'):
            phrase, _, why = line.partition('#')
            phrases.append((phrase.strip().lower(), why.strip()))
    found = []
    for s in scenarios:
        for i, st in enumerate(s.get('steps', []), 1):
            text = plain(st.get('title', '') + ' ' + st.get('bodyHtml', '')).lower()
            for phrase, why in phrases:
                if phrase and phrase in text:
                    found.append((s.get('id', '?'), i, '«%s» — %s' % (phrase, why)))
    return found


def check_coverage(scenarios):
    path = os.path.join(HERE, 'coverage.json')
    if not os.path.exists(path):
        return []
    features = json.load(io.open(path, encoding='utf8'))
    corpus = {s.get('id', '?'): plain(' '.join(st.get('title', '') + ' ' + st.get('bodyHtml', '') for st in s.get('steps', []))).lower()
              for s in scenarios}
    gaps = []
    for feature in features:
        words = [w.lower() for w in feature['words']]
        hits = [sid for sid, text in corpus.items() if any(w in text for w in words)]
        if not hits:
            gaps.append((feature['feature'], feature.get('since', '')))
    return gaps


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('scenarios')
    parser.add_argument('--out')
    args = parser.parse_args()
    scenarios = load_scenarios(args.scenarios)
    hay = app_text()
    shape, labels, stale, gaps = check_shape(scenarios), check_labels(scenarios, hay), check_stale(scenarios), check_coverage(scenarios)
    menus = check_menus(scenarios)
    lines = ['# Аудит интерактивных примеров', '', 'Сценариев: %d, шагов: %d.' % (len(scenarios), sum(len(s.get('steps', [])) for s in scenarios)), '']

    def section(title, rows, fmt):
        lines.append('## %s (%d)' % (title, len(rows)))
        lines.extend(fmt(r) for r in rows) if rows else lines.append('нет')
        lines.append('')

    section('Форма', shape, lambda r: '- %s шаг %s: %s' % r)
    section('Подписи, которых нет в приложении', labels, lambda r: '- %s шаг %d: «%s»' % r)
    section('Пункты меню, которых нет', menus, lambda r: '- %s шаг %d: %s' % r)
    section('Устаревшие формулировки', stale, lambda r: '- %s шаг %d: %s' % r)
    section('Функции, которых не касается ни один сценарий', gaps, lambda r: '- %s%s' % (r[0], ' (с %s)' % r[1] if r[1] else ''))
    report = '\n'.join(lines)
    if args.out:
        io.open(args.out, 'w', encoding='utf8', newline='\n').write(report)
    sys.stdout.buffer.write((report + '\n').encode('utf8'))
    return 1 if shape or menus or stale else 0


if __name__ == '__main__':
    sys.exit(main())

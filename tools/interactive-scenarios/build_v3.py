"""
Builds the interactive-scenarios payload of the current version from the live set and spec/v3.json.

    python build_v3.py <server-scenarios.json> [--out interactive-scenarios.v3.full.json] [--check-overlays DIR]

  1. takes the live set (the server record or a list) as the base;
  2. "fixes" of spec/v3.json replace the title/body of one step and, when the entry has a frame, its picture and hotspot;
  3. "replace" swaps whole scenarios with the same id for the ones in the file; "scenarios" adds new ones (an id that
     already exists is replaced, so the build can be repeated);
  4. a frame is shots/v3/<frame>.png, a hotspot is a key of shots/v3/hotspots.json (fractions of the frame); both are
     checked here, and a hotspot that leaves the picture is clamped and reported;
  5. the result is the payload an admin imports ("Импортировать из файла…") or push_scenarios.py uploads. Publishing is a
     separate step that needs the user's permission (skill interactive-scenarios).

--check-overlays writes a copy of every frame with its hotspots drawn, to look at before publishing.
"""
import argparse
import base64
import io
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SHOTS = os.path.join(HERE, 'shots', 'v3')
MAX_WIDTH = 1400
QUALITY = 82


def load_base(path):
    data = json.load(io.open(path, encoding='utf8'))
    if isinstance(data, dict) and 'payloadJson' in data:
        data = json.loads(data['payloadJson'])
    return data if isinstance(data, list) else data.get('scenarios', [])


def jpeg_base64(png_path):
    from PIL import Image
    image = Image.open(png_path).convert('RGB')
    if image.width > MAX_WIDTH:
        image = image.resize((MAX_WIDTH, round(image.height * MAX_WIDTH / image.width)), Image.LANCZOS)
    buffer = io.BytesIO()
    image.save(buffer, 'JPEG', quality=QUALITY, optimize=True)
    return base64.b64encode(buffer.getvalue()).decode('ascii')


def clamp_rect(rect):
    x, y, w, h = rect
    x, y = max(0.0, x), max(0.0, y)
    w, h = min(w, 1.0 - x), min(h, 1.0 - y)
    return [round(v, 5) for v in (x, y, w, h)], (x, y, w, h) != tuple(rect)


def apply_frame(step, entry, hotspots, problems, where):
    frame = entry.get('frame')
    if not frame:
        return
    png = os.path.join(SHOTS, frame + '.png')
    if not os.path.exists(png):
        problems.append('%s: frame %s.png is missing (run ScenarioShotsV3)' % (where, frame))
        return
    step['imageBase64'] = jpeg_base64(png)
    hot = entry.get('hot')
    if hot:
        if hot not in hotspots:
            problems.append('%s: hotspot %s is not in hotspots.json' % (where, hot))
            return
        rect, changed = clamp_rect(hotspots[hot])
        if changed:
            problems.append('%s: hotspot %s left the picture and was clamped' % (where, hot))
        if rect[2] <= 0 or rect[3] <= 0:
            problems.append('%s: hotspot %s has no size' % (where, hot))
            return
        step['hotspotX'], step['hotspotY'], step['hotspotWidth'], step['hotspotHeight'] = rect
    else:
        for key in ('hotspotX', 'hotspotY', 'hotspotWidth', 'hotspotHeight'):
            step.pop(key, None)


def new_step(entry, hotspots, problems, where):
    step = {'title': entry['title'], 'bodyHtml': entry['bodyHtml']}
    apply_frame(step, entry, hotspots, problems, where)
    return step


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('base')
    parser.add_argument('--out', default=os.path.join(HERE, 'interactive-scenarios.v3.full.json'))
    parser.add_argument('--check-overlays')
    args = parser.parse_args()

    base = load_base(args.base)
    spec = json.load(io.open(os.path.join(HERE, 'spec', 'v3.json'), encoding='utf8'))
    hotspots = json.load(io.open(os.path.join(SHOTS, 'hotspots.json'), encoding='utf8'))
    by_id = {s['id']: s for s in base}
    problems = []

    for fix in spec.get('fixes', []):
        scenario = by_id.get(fix['id'])
        if not scenario or not (1 <= fix['step'] <= len(scenario['steps'])):
            problems.append('fix %s step %s: no such step' % (fix['id'], fix['step']))
            continue
        step = scenario['steps'][fix['step'] - 1]
        step['bodyHtml'] = fix['bodyHtml']
        if fix.get('title'):
            step['title'] = fix['title']
        apply_frame(step, fix, hotspots, problems, 'fix %s/%d' % (fix['id'], fix['step']))

    for kind in ('replace', 'scenarios'):
        for entry in spec.get(kind, []):
            steps = [new_step(s, hotspots, problems, '%s step %d' % (entry['id'], i)) for i, s in enumerate(entry['steps'], 1)]
            scenario = {'id': entry['id'], 'title': entry['title'], 'steps': steps}
            if entry['id'] in by_id:
                base[base.index(by_id[entry['id']])] = scenario
            else:
                base.append(scenario)
            by_id[entry['id']] = scenario

    io.open(args.out, 'w', encoding='utf8', newline='\n').write(json.dumps(base, ensure_ascii=False))
    size = os.path.getsize(args.out)
    print('scenarios: %d, steps: %d, file: %.1f MB' % (len(base), sum(len(s['steps']) for s in base), size / 1048576))
    for p in problems:
        print('PROBLEM', p)

    if args.check_overlays:
        from PIL import Image, ImageDraw
        os.makedirs(args.check_overlays, exist_ok=True)
        for s in base:
            if not s['id'].startswith('scn-c') and s['id'] != 'scn-a8':
                continue
            for i, st in enumerate(s['steps'], 1):
                if not st.get('imageBase64'):
                    continue
                image = Image.open(io.BytesIO(base64.b64decode(st['imageBase64']))).convert('RGB')
                if st.get('hotspotX') is not None:
                    d = ImageDraw.Draw(image)
                    x, y, w, h = st['hotspotX'], st['hotspotY'], st['hotspotWidth'], st['hotspotHeight']
                    d.rectangle([x * image.width, y * image.height, (x + w) * image.width, (y + h) * image.height], outline=(255, 60, 60), width=3)
                image.save(os.path.join(args.check_overlays, '%s_%02d.jpg' % (s['id'], i)))
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main())

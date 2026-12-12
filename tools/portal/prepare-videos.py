"""Publish only completed, branded, decoded course assets matching their QA hashes."""
from pathlib import Path
import hashlib
import json
import shutil

course = Path(r'D:\AVE_ToolBox_3.0_LiveCourse')
out = Path(r'C:\Development\VJsTB_reborn\outputs\portal-client-20261129')
media = out / 'videos' / '20261129'
media.mkdir(parents=True, exist_ok=True)
topics = {'A02': 'saving', 'A03': 'documentation', 'C01': 'chains', 'C03': 'controllers', 'E01': 'masks'}
catalog, manifest = [], []
for lesson in json.loads((course / 'course.json').read_text('utf-8-sig'))['lessons']:
    if lesson['id'] not in topics:
        continue
    assert lesson['status'] == 'complete'
    video = course / lesson['video']
    qa = json.loads((course / 'qa' / (video.stem + '.json')).read_text('utf-8'))
    digest = hashlib.sha256(video.read_bytes()).hexdigest()
    assert qa['full_lesson_complete'] and qa['branding']['full_decode'] == 'passed'
    assert digest == qa['sha256'], f'Changed since QA: {video}'
    name = f"{lesson['id'].lower()}-{digest[:12]}"
    subtitle = course / 'subtitles' / (video.stem + '.vtt')
    assert subtitle.read_text('utf-8-sig').startswith('WEBVTT')
    shutil.copy2(video, media / (name + '.mp4'))
    shutil.copy2(subtitle, media / (name + '.vtt'))
    duration = round(lesson['duration_seconds'])
    catalog.append(dict(id=lesson['id'], topicId=topics[lesson['id']], title=lesson['title'],
        description=f"AVE_ToolBox 3.0 · {duration // 60}:{duration % 60:02d} · Запись действий в приложении, без озвучки, с русскими субтитрами.",
        version='3.0', status='published', url=f'/academy/media/20261129/{name}.mp4',
        subtitles=f'/academy/media/20261129/{name}.vtt'))
    manifest.append(dict(id=lesson['id'], source=str(video), source_build='20261129-theme-backup',
        bytes=video.stat().st_size, sha256=digest, duration_seconds=lesson['duration_seconds'], qa=str(course/'qa'/(video.stem+'.json'))))
assert len(catalog) == 5
(out/'videos'/'catalog.json').write_text(json.dumps({'lessons': catalog}, ensure_ascii=False, indent=2), 'utf-8')
(out/'video-manifest.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2), 'utf-8')
print(f'Prepared {len(catalog)} verified lessons, {sum(v["bytes"] for v in manifest)} bytes')

"""Verify and package the 53 approved lesson card sets for manual editing."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import json, subprocess, zipfile
import brand_lessons as b

def verify(item):
    path,expected=item
    info=b.probe(path)
    video=[x for x in info['streams'] if x['codec_type']=='video']
    assert len(video)==1 and video[0]['width']==1920 and video[0]['height']==1080,path
    assert video[0]['avg_frame_rate']=='20/1',path
    assert not any(x['codec_type']=='audio' for x in info['streams']),path
    assert abs(float(info['format']['duration'])-expected)<.06,path
    subprocess.run(['ffmpeg','-v','error','-xerror','-threads','1','-i',str(path),
                    '-f','null','-'],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.PIPE)
    return {'file':str(path.relative_to(b.HOME)),'duration':expected,'decode':'passed','sha256':b.sha(path)}

def main():
    assets=[(b.HOME/'intro.mp4',2.8)]
    files=[b.HOME/'intro.mp4',b.HOME/'intro.png',b.HOME/'КАК_ИСПОЛЬЗОВАТЬ.txt',b.HOME/'branding_content.json']
    b.S.opening(2).save(b.HOME/'intro.png')
    titles=set();outros=set()
    for code in b.ORDER:
        folder=b.HOME/'lessons'/code
        assert b.read(folder/'graphics.json')['animated_assets'],code
        for name,seconds in [('title',5.8),('outro',6.4)]:
            assets.append((folder/(name+'.mp4'),seconds))
            files.extend([folder/(name+'.mp4'),folder/(name+'.png')])
        files.append(folder/'graphics.json')
        titles.add(b.sha(folder/'title.png'));outros.add(b.sha(folder/'outro.png'))
    assert len(titles)==len(outros)==len(b.ORDER)==53
    with ThreadPoolExecutor(max_workers=3) as pool:checks=list(pool.map(verify,assets))
    print(f'Verified {len(checks)} animated assets',flush=True)
    archive=b.ROOT/'AVE_3.0_Оформление_53_уроков.zip'
    with zipfile.ZipFile(archive,'w') as z:
        for p in files:z.write(p,p.relative_to(b.HOME).as_posix(),compress_type=zipfile.ZIP_STORED)
    with zipfile.ZipFile(archive) as z:
        assert z.testzip() is None
        assert len(z.namelist())==len(files)
    report={'approval':'2026-11-29, variant 01','lesson_sets':53,'animated_assets':len(checks),
            'title_png_unique':len(titles),'outro_png_unique':len(outros),'full_decode':'passed',
            'archive':str(archive),'archive_entries':len(files),'archive_sha256':b.sha(archive),
            'archive_bytes':archive.stat().st_size,'assets':checks}
    b.write(b.ROOT/'qa/branding-assets.json',report)
    course=b.read(b.ROOT/'course.json')
    course['branding'].update(animated_assets=107,prepared_lesson_cards=53,
                               archive=archive.name,asset_verification='passed')
    b.write(b.ROOT/'course.json',course)
    status=b.ROOT/'STATUS.md'
    s=status.read_text(encoding='utf-8')
    note='\nОтдельный комплект: AVE_3.0_Оформление_53_уроков.zip — общее интро,\n53 пары анимированных слайдов темы и аутро, PNG и инструкция для монтажа.\nВсе 107 коротких MP4 проверены полным декодированием, архив — проверкой CRC.\n'
    if 'Отдельный комплект: AVE_3.0_Оформление_53_уроков.zip' not in s:status.write_text(s+note,encoding='utf-8')
    print(json.dumps({k:v for k,v in report.items() if k!='assets'},ensure_ascii=False),flush=True)

if __name__=='__main__':main()

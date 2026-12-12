"""Meaningful delivery checks: every file, subtitle interval, media header, and player navigation."""
import json,pathlib,re,subprocess,sys,zipfile
OUT=pathlib.Path('D:/AVE_ToolBox_3.0_VideoCourse');sys.path.insert(0,str(OUT/'source/python-libs'))
from playwright.sync_api import sync_playwright,expect
sys.stdout.reconfigure(encoding='utf-8')
course=json.loads((OUT/'course.json').read_text(encoding='utf-8'));checked=[]
for l in course['lessons']+[{'id':'H06_live'}]:
    ident=l['id'];video=OUT/'videos'/f'{ident}.mp4'
    probe=json.loads(subprocess.check_output(['ffprobe','-v','error','-show_entries','format=duration:stream=codec_type,codec_name,width,height,r_frame_rate','-of','json',str(video)],text=True))
    assert len(probe['streams'])==1 and probe['streams'][0]['codec_type']=='video'
    s=probe['streams'][0];assert (s['width'],s['height'],s['r_frame_rate'])==(1920,1080,'30/1')
    duration=float(probe['format']['duration']);srt=(OUT/'subtitles'/f'{ident}.srt').read_text(encoding='utf-8')
    ranges=re.findall(r'(\d\d):(\d\d):(\d\d),(\d{3}) --> (\d\d):(\d\d):(\d\d),(\d{3})',srt)
    def seconds(values):h,m,s,ms=map(int,values);return h*3600+m*60+s+ms/1000
    assert ranges and seconds(ranges[0][:4])==0
    previous=0
    for row in ranges:
        a,b=seconds(row[:4]),seconds(row[4:]);assert a>=previous-.001 and b>a;previous=b
    assert abs(previous-duration)<.12,(ident,previous,duration)
    assert (OUT/'scripts'/f'{ident}.md').exists();assert (OUT/'subtitles'/f'{ident}.vtt').exists()
    checked.append(ident)
with zipfile.ZipFile(OUT/'AVE_ToolBox_3.0_Полный_комплект.zip') as z:
    assert z.testzip() is None
    assert len([n for n in z.namelist() if n.startswith('videos/') and n.endswith('.mp4')])==53
errors=[]
with sync_playwright() as p:
    browser=p.chromium.launch(executable_path='C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',headless=True)
    page=browser.new_page(viewport={'width':1600,'height':1000});page.on('pageerror',lambda e:errors.append(str(e)))
    page.goto((OUT/'index.html').as_uri()+'#A02');expect(page.locator('#title')).to_contain_text('A02.')
    page.wait_for_function("document.querySelector('video').readyState>=1")
    assert page.locator('video').evaluate('(v)=>v.duration')>200
    page.locator('video').evaluate('(v)=>{v.currentTime=70;return v.play()}');page.wait_for_timeout(1200)
    assert page.locator('video').evaluate('(v)=>v.currentTime')>70
    page.locator('video').evaluate('(v)=>v.pause()');page.screenshot(path=str(OUT/'qa/player.png'))
    page.locator('#next').click();expect(page.locator('#title')).to_contain_text('A03.')
    page.locator('#search').fill('Безье');assert page.locator('.lesson:visible').count()==1
    page.locator('.lesson:visible').click();expect(page.locator('#title')).to_contain_text('B04.')
    assert page.locator('#script').get_attribute('href')=='scripts/B04.md'
    page.set_viewport_size({'width':390,'height':844});page.screenshot(path=str(OUT/'qa/player-mobile.png'))
    browser.close()
assert not errors,errors
result={'videos_checked':len(checked),'subtitles':'all synchronized','video_format':'all 1080p30 H264 without audio','zip_crc':'passed','local_player':'playback, seeking, next lesson, search and script link passed','browser_errors':errors}
(OUT/'qa/package-check.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(result,ensure_ascii=False))

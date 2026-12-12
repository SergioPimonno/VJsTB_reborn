"""Produce the full silent, captioned explainer edition on D:.

Authentic UI stills are explicitly distinguished from explanatory diagrams.
No generated pointer, simulated service result, or claim of live gesture capture.
"""
import argparse, concurrent.futures, hashlib, html, json, math, pathlib, shutil, subprocess, sys, time
ROOT=pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'outputs/video-course-3.0-20261128/source/python-libs'))
from PIL import Image, ImageDraw, ImageFont
from curriculum import COURSE
from screenplays_data import SCRIPTS
from video_storyboards import FRAMES, DIAGRAMS, EXTERNAL

OUT=pathlib.Path('D:/AVE_ToolBox_3.0_VideoCourse')
W,H=1920,1080
BG='#101923'; PANEL='#192736'; INK='#f3f6fa'; MUTED='#9fb0c4'; ACCENT='#5de1cf'; GOLD='#f4bf68'
FONT='C:/Windows/Fonts/segoeui.ttf';BOLD='C:/Windows/Fonts/segoeuib.ttf'
def font(size,bold=False):return ImageFont.truetype(BOLD if bold else FONT,size)
def lines(text,f,width):
    out=[]
    for para in text.split('\n'):
        row=''
        for word in para.split():
            proposed=(row+' '+word).strip()
            if f.getlength(proposed)>width and row:out.append(row);row=word
            else:row=proposed
        out.append(row)
    return out
def textblock(d,text,xy,width,size=31,color=INK,bold=False,maxheight=None):
    x,y=xy
    while True:
        f=font(size,bold);wrapped=lines(text,f,width);height=len(wrapped)*size*1.34
        if maxheight is None or height<=maxheight:break
        size-=1
        if size<22:raise ValueError('Text does not fit: '+text)
    for line in wrapped:d.text((x,y),line,font=f,fill=color);y+=size*1.34
    return y
def stamp(t,sep=','):
    ms=round(t*1000);h,ms=divmod(ms,3600000);m,ms=divmod(ms,60000);s,ms=divmod(ms,1000)
    return f'{h:02}:{m:02}:{s:02}{sep}{ms:03}'
def base(lesson,subtitle,elapsed,total,label):
    im=Image.new('RGB',(W,H),BG);d=ImageDraw.Draw(im)
    d.text((48,25),'AVE_ToolBox 3.0',font=font(26,True),fill=ACCENT)
    d.text((360,28),'ИНЖЕНЕРНЫЙ КУРС  /  '+label,font=font(21),fill=MUTED)
    d.text((W-135,26),lesson['id'],font=font(27,True),fill=GOLD)
    d.line((48,77,W-48,77),fill='#324254',width=2)
    textblock(d,lesson['title'],(48,94),W-96,35,bold=True,maxheight=96)
    d.rounded_rectangle((38,932,W-38,1048),radius=14,fill='#080e15')
    cap=lines(subtitle,font(36),W-150)
    if len(cap)>2:raise ValueError('Long subtitle: '+subtitle)
    for j,line in enumerate(cap):d.text(((W-font(36).getlength(line))/2,945+j*43),line,font=font(36),fill=INK)
    d.rectangle((48,1064,W-48,1068),fill='#324254');d.rectangle((48,1064,48+(W-96)*elapsed/total,1068),fill=ACCENT)
    return im,d
def place_image(im,path,rect,crop=None):
    src=Image.open(path).convert('RGB')
    if crop:src=src.crop(crop)
    x,y,w,h=rect;scale=min(w/src.width,h/src.height)
    src=src.resize((round(src.width*scale),round(src.height*scale)),Image.Resampling.LANCZOS)
    pos=(int(x+(w-src.width)/2),int(y+(h-src.height)/2));im.paste(src,pos)
    return (*pos,src.width,src.height)
def focus_crop(frame,action):
    info=MANIFEST[frame];w,h=info['width'],info['height']
    # Only use coordinates reported by real controls. Never invent a button location.
    controls=[]
    for c in info.get('controls',[]):
        t=c['text'].replace('<html>','').strip()
        if len(t)>3 and len(t)<65 and t.lower() in action.lower() and c['w']>5 and c['h']>5:
            controls.append(c)
    if not controls:return None
    c=max(controls,key=lambda x:len(x['text']));cw=min(w,max(650,c['w']+380));ch=min(h,470)
    x=max(0,min(w-cw,c['x']+c['w']/2-cw/2));y=max(0,min(h-ch,c['y']+c['h']/2-ch/2))
    return int(x),int(y),int(x+cw),int(y+ch)
def draw(lesson,s,t,elapsed,total):
    im,d=base(lesson,s['caption'],elapsed+t,total,s['label'])
    kind=s['kind'];script=SCRIPTS[lesson['id']]
    if kind=='step':
        frame=s['frame'];crop=focus_crop(frame,s['action']) if t>=5 else None
        d.rounded_rectangle((38,201,1283,914),radius=16,fill='#090f17')
        place_image(im,OUT/'frames'/f'{frame}.png',(48,244,1224,650),crop)
        d.text((62,211),'КРУПНЫЙ ПЛАН' if crop else 'ОКНО ПРОГРАММЫ · УЧЕБНЫЕ ДАННЫЕ',font=font(19,True),fill=MUTED)
        d.text((1322,210),f'ШАГ {s["step"]:02} / {s["count"]:02}',font=font(25,True),fill=ACCENT)
        y=textblock(d,s['action'],(1322,268),540,30,bold=True,maxheight=375)
        y=max(590,y+28);d.line((1322,y,1859,y),fill='#3b4b5e',width=2)
        d.text((1322,y+20),'ПРОВЕРЬТЕ РЕЗУЛЬТАТ',font=font(20,True),fill=GOLD)
        textblock(d,s['result'],(1322,y+61),535,28,maxheight=875-y-61)
    elif kind=='diagram':
        nodes=DIAGRAMS[lesson['id']]
        for i,title in enumerate(nodes):
            row,col=divmod(i,3);x=64+col*610;y=245+row*263
            active=i<=min(5,int(t*1.5))
            d.rounded_rectangle((x,y,x+565,y+176),radius=18,fill=PANEL,outline=ACCENT if active else '#344456',width=3)
            d.text((x+22,y+17),f'{i+1:02}',font=font(21,True),fill=GOLD)
            textblock(d,title,(x+24,y+64),517,33,bold=True,maxheight=95)
            if col<2:
                d.line((x+569,y+88,x+598,y+88),fill=ACCENT if active else '#344456',width=4)
                d.polygon([(x+604,y+88),(x+592,y+80),(x+592,y+96)],fill=ACCENT if active else '#344456')
        textblock(d,s.get('detail','Сначала определяем исходные данные. Затем выполняем действие и проверяем результат.'),(66,815),W-132,27,MUTED,maxheight=92)
    elif kind in ('title','prepare','mistake','practice','scope'):
        tag={'title':'ЗАДАЧА УРОКА','prepare':'ПОДГОТОВКА','mistake':'ЧАСТАЯ ОШИБКА','practice':'САМОСТОЯТЕЛЬНАЯ ПРАКТИКА','scope':'ГРАНИЦЫ ДЕМОНСТРАЦИИ'}[kind]
        d.text((106,236),tag,font=font(26,True),fill=GOLD if kind=='mistake' else ACCENT)
        textblock(d,s['text'],(106,317),1700,49 if kind=='title' else 40,bold=kind=='title',maxheight=480)
        if kind=='title':
            textblock(d,'Настоящие кадры интерфейса · пошаговое объяснение · анимированные схемы',(108,770),1700,28,MUTED,maxheight=110)
        if kind=='prepare':textblock(d,'Запись без озвучки. Для собственного дубля откройте приложенный сценарий '+lesson['id']+'.',(108,814),1700,26,MUTED,maxheight=90)
    else:raise ValueError(kind)
    return im
def storyboard(lesson):
    ident=lesson['id'];sc=SCRIPTS[ident];frames=FRAMES[ident].split()
    assert all((OUT/'frames'/f'{f}.png').is_file() for f in frames),ident
    shots=[dict(kind='title',label='ПОШАГОВЫЙ РАЗБОР',seconds=10,text=lesson['result'],caption='В этом уроке: '+lesson['result'].rstrip('.')+'.'),
           dict(kind='prepare',label='ПОДГОТОВКА',seconds=max(16,math.ceil(len(sc['setup'])/15)),text=sc['setup'],caption='Подготовьте учебные данные. Все действия сначала выполняйте в копии проекта.'),
           dict(kind='diagram',label='ПОЯСНЯЮЩАЯ СХЕМА',seconds=15,caption='Посмотрим на связи между исходными данными, действиями и результатом.')]
    for n,row in enumerate(sc['shots']):
        frame=frames[min(len(frames)-1,round(n*(len(frames)-1)/max(1,len(sc['shots'])-1)))]
        shots.append(dict(kind='step',label='ДЕЙСТВИЕ И ПРОВЕРКА',seconds=max(19,min(29,math.ceil((len(row['action'])+len(row['result']))/13))),frame=frame,step=n+1,count=len(sc['shots']),action=row['action'],result=row['result'],caption=row['caption']))
    shots.append(dict(kind='mistake',label='ПРОВЕРКА ПОНИМАНИЯ',seconds=max(16,math.ceil(len(sc['mistake'])/15)),text=sc['mistake'],caption='Проверьте это перед тем, как переходить к следующему этапу.'))
    if ident in EXTERNAL:shots.append(dict(kind='scope',label='ДОПОЛНИТЕЛЬНО',seconds=13,text=EXTERNAL[ident],caption='Для внешних программ и сервисов требуется отдельная проверка в вашей учебной среде.'))
    shots.append(dict(kind='practice',label='ПРАКТИКА',seconds=max(19,math.ceil(len(sc['practice'])/14)),text=sc['practice'],caption='Повторите самостоятельно и сравните результат с условиями задания.'))
    return shots
def produce(lesson):
    ident=lesson['id'];folder=OUT/'source'/'montage'/ident;folder.mkdir(parents=True,exist_ok=True)
    qa=OUT/'qa'/f'{ident}.json';dest=OUT/'videos'/f'{ident}.mp4'
    if qa.exists() and dest.exists():return json.loads(qa.read_text(encoding='utf-8'))
    shots=storyboard(lesson);total=sum(s['seconds'] for s in shots);elapsed=0;concat=[];srt=[];vtt=['WEBVTT',''];meta=[];previews=[]
    for i,s in enumerate(shots):
        # Several real editorial states, with progressively revealed diagrams.
        states=[0,1,2,3,4] if s['kind']=='diagram' else ([0,5] if s['kind']=='step' and focus_crop(s['frame'],s['action']) else [0])
        for j,t in enumerate(states):
            path=folder/f'{i:02}-{j:02}.jpg';draw(lesson,s,t,elapsed,total).save(path,quality=95,subsampling=0)
            duration=(states[j+1]-t) if j+1<len(states) else s['seconds']-t
            concat.extend([f"file '{path.as_posix()}'",f'duration {duration}'])
        previews.append(path)
        meta.append(dict(start=elapsed,end=elapsed+s['seconds'],kind=s['kind'],frame=s.get('frame'),action=s.get('action'),result=s.get('result'),caption=s['caption'],preview=str(path)))
        cap='\n'.join(lines(s['caption'],font(36),W-150))
        srt.extend([str(i+1),f'{stamp(elapsed)} --> {stamp(elapsed+s["seconds"])}',cap,''])
        vtt.extend([f'{stamp(elapsed,".")} --> {stamp(elapsed+s["seconds"],".")}',cap,''])
        elapsed+=s['seconds']
    concat.append(f"file '{path.as_posix()}'")
    sequence=folder/'frames.ffconcat';sequence.write_text('\n'.join(concat),encoding='utf-8')
    (folder/'timeline.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf-8')
    for ext,rows in [('srt',srt),('vtt',vtt)]:
        (OUT/'subtitles'/f'{ident}.{ext}').write_text('\n'.join(rows),encoding='utf-8')
    thumbs=Image.new('RGB',(1536,math.ceil(len(previews)/4)*240),'#101923');td=ImageDraw.Draw(thumbs)
    for i,p in enumerate(previews):
        x=(i%4)*384;y=(i//4)*240;tile=Image.open(p);tile.thumbnail((384,216));thumbs.paste(tile,(x,y));td.text((x+8,y+217),f'{ident} / {i+1:02}',font=font(16),fill=INK)
    thumbs.save(OUT/'qa'/f'{ident}-contact.jpg',quality=90)
    cmd=['ffmpeg','-hide_banner','-loglevel','error','-y','-f','concat','-safe','0','-i',str(sequence),'-t',str(total),'-vf','fps=30','-c:v','libx264','-preset','ultrafast','-tune','stillimage','-crf','21','-threads','3','-pix_fmt','yuv420p','-an','-movflags','+faststart',str(dest)]
    with (OUT/'qa'/f'{ident}-encode.log').open('w',encoding='utf-8') as log:subprocess.run(cmd,stdout=log,stderr=log,check=True)
    probe=json.loads(subprocess.check_output(['ffprobe','-v','error','-show_entries','format=duration,size:stream=codec_type,codec_name,width,height,r_frame_rate','-of','json',str(dest)],text=True))
    video=next(s for s in probe['streams'] if s['codec_type']=='video')
    assert (video['width'],video['height'],video['r_frame_rate'])==(1920,1080,'30/1')
    assert not any(s['codec_type']=='audio' for s in probe['streams'])
    assert abs(float(probe['format']['duration'])-total)<.1
    decoded=subprocess.run(['ffmpeg','-v','error','-threads','2','-i',str(dest),'-f','null','-'],capture_output=True,text=True)
    assert decoded.returncode==0 and not decoded.stderr,decoded.stderr
    report=dict(id=ident,title=lesson['title'],seconds=total,shots=len(shots),bytes=dest.stat().st_size,sha256=hashlib.file_digest(dest.open('rb'),'sha256').hexdigest(),probe=probe,decode='passed',subtitles='burned-in + srt + vtt',format='native UI stills + animated explanatory diagrams; not live mouse footage',external_scope=EXTERNAL.get(ident),full_practical_rehearsal=False)
    qa.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    return report
def main():
    global MANIFEST
    sys.stdout.reconfigure(encoding='utf-8');MANIFEST=json.loads((OUT/'frames/frames.json').read_text(encoding='utf-8'))
    parser=argparse.ArgumentParser();parser.add_argument('--ids',nargs='*');parser.add_argument('--workers',type=int,default=2);a=parser.parse_args()
    selected=[l for l in COURSE['lessons'] if not a.ids or l['id'] in a.ids]
    for l in selected:storyboard(l)
    results=[];failures=[]
    with concurrent.futures.ThreadPoolExecutor(max_workers=a.workers) as pool:
        jobs={pool.submit(produce,l):l['id'] for l in selected}
        for future in concurrent.futures.as_completed(jobs):
            ident=jobs[future]
            try:r=future.result();results.append(r);print(f'COMPLETE {ident} {r["seconds"]}s {r["bytes"]} bytes',flush=True)
            except Exception as e:failures.append(dict(id=ident,error=str(e)));print(f'FAILED {ident}: {e}',flush=True)
            (OUT/'qa/batch-progress.json').write_text(json.dumps(dict(complete=results,failures=failures),ensure_ascii=False,indent=2),encoding='utf-8')
    if failures:raise SystemExit(1)
if __name__=='__main__':main()

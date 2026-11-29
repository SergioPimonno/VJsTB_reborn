"""Reproducible silent video montage: true UI frames, explanatory graphics, captions.

No generated imitation of application UI. Native frames are labelled in the
production manifest. MP4s are drafts until visual review, not coverage evidence.
"""
import argparse, json, math, pathlib, subprocess, sys, textwrap

ROOT=pathlib.Path(__file__).resolve().parents[2]
OUT=ROOT/'outputs/video-course-3.0-20261128'
sys.path.insert(0,str(OUT/'source/python-libs'))
from PIL import Image, ImageDraw, ImageFont
from curriculum import COURSE
from pilot import PILOT

W,H=1920,1080
BG='#101923'; PANEL='#192736'; INK='#f3f6fa'; MUTED='#9fb0c4'; ACCENT='#5de1cf'; GOLD='#f4bf68'
FONT=pathlib.Path('C:/Windows/Fonts/segoeui.ttf')
BOLD=pathlib.Path('C:/Windows/Fonts/segoeuib.ttf')
def font(size,bold=False):return ImageFont.truetype(str(BOLD if bold else FONT),size)
def wrap_px(text,f,max_width):
    out=[]
    for paragraph in text.split('\n'):
        row=''
        for word in paragraph.split():
            candidate=(row+' '+word).strip()
            if f.getlength(candidate)>max_width and row:out.append(row);row=word
            else:row=candidate
        out.append(row)
    return out
def centered(d,text,y,f,color=INK,width=W,x=0):
    for line in text.split('\n'):
        d.text((x+(width-f.getlength(line))/2,y),line,font=f,fill=color);y+=f.size*1.25
def base(lesson,shot,elapsed,total):
    im=Image.new('RGB',(W,H),BG);d=ImageDraw.Draw(im)
    d.text((54,28),'AVE_ToolBox',font=font(27,True),fill=ACCENT)
    d.text((270,31),'3.0  /  ИНЖЕНЕРНЫЙ КУРС',font=font(22),fill=MUTED)
    d.text((W-160,30),lesson['id'],font=font(26,True),fill=GOLD)
    d.line((54,81,W-54,81),fill='#324254',width=2)
    d.text((54,101),shot.get('heading',lesson['title']),font=font(34,True),fill=INK)
    d.rounded_rectangle((44,925,W-44,1049),radius=15,fill='#080e15')
    lines=wrap_px(shot['subtitle'],font(37),W-170)
    if len(lines)>2:raise ValueError('Subtitle exceeds two lines: '+shot['subtitle'])
    for j,line in enumerate(lines):centered(d,line,942+j*45,font(37))
    d.rectangle((54,1064,W-54,1068),fill='#324254')
    d.rectangle((54,1064,54+(W-108)*elapsed/total,1068),fill=ACCENT)
    return im,d
def arrow(d,a,b,p=1,color=ACCENT):
    x=a[0]+(b[0]-a[0])*p;y=a[1]+(b[1]-a[1])*p
    d.line((a[0],a[1],x,y),fill=color,width=5)
    if p>.95:
        angle=math.atan2(b[1]-a[1],b[0]-a[0]);sz=15
        d.polygon([b,(b[0]-sz*math.cos(angle-.5),b[1]-sz*math.sin(angle-.5)),(b[0]-sz*math.cos(angle+.5),b[1]-sz*math.sin(angle+.5))],fill=color)
def box(d,rect,title,sub='',active=False):
    d.rounded_rectangle(rect,radius=20,fill=PANEL,outline=ACCENT if active else '#3b4b5e',width=3)
    x0,y0,x1,y1=rect
    centered(d,title,y0+28,font(37,True),width=x1-x0,x=x0)
    if sub:centered(d,sub,y0+86,font(25),MUTED,width=x1-x0,x=x0)
def draw(lesson,s,t,elapsed,total):
    im,d=base(lesson,s,elapsed,total)
    kind=s['kind'];reveal=min(1,t/4)
    if kind=='title':
        # Base heading is suppressed in title shots to keep the hero spacious.
        d.rectangle((44,95,W-44,190),fill=BG)
        d.text((140,240),'01 / НАЧАЛО РАБОТЫ',font=font(29,True),fill=GOLD)
        d.multiline_text((140,330),s['heading'],font=font(77,True),fill=INK,spacing=18)
        d.text((145,590),'Один проект. Понятный порядок. Проверяемый результат.',font=font(33),fill=MUTED)
        d.line((145,700,145+int(1200*reveal),700),fill=ACCENT,width=7)
        d.text((145,753),'БЕЗ ОЗВУЧКИ  ·  С РУССКИМИ СУБТИТРАМИ',font=font(23),fill=MUTED)
    elif kind=='ui':
        source=Image.open(OUT/'frames'/f"{s['frame']}.png").convert('RGB')
        if 'crop' in s:source=source.crop(tuple(s['crop']))
        source.thumbnail((W-112,742),Image.Resampling.LANCZOS)
        # Enlarge focused crops, keep aspect ratio; no invented interface content.
        ratio=min((W-112)/source.width,742/source.height)
        if ratio>1:source=source.resize((round(source.width*ratio),round(source.height*ratio)),Image.Resampling.LANCZOS)
        x=(W-source.width)//2;y=170+(742-source.height)//2
        im.paste(source,(x,y));d.rectangle((x-1,y-1,x+source.width,y+source.height),outline='#41566d',width=2)
    elif kind=='hierarchy':
        box(d,(600,215,1320,370),'Проект','Учебный концерт',s['active']==0)
        arrow(d,(960,370),(960,450),reveal)
        box(d,(600,450,1320,605),'Сцена','Главная сцена',s['active']==1)
        arrow(d,(830,605),(540,690),reveal);arrow(d,(1090,605),(1380,690),reveal)
        box(d,(200,690,880,850),'Центральный экран','Объект внутри сцены',s['active']==2)
        box(d,(1040,690,1720,850),'Боковой экран','Другой экран той же сцены',s['active']==2)
    elif kind=='workflow':
        names=[('Сетап','Форма и размещение'),('Питание','Силовые цепочки'),('Сигнал','Контроллеры и порты'),('Маски','Пиксельная раскладка'),('3D-сцена','Пространство и контент'),('Вывод','Комплект документов')]
        for i,(title,sub) in enumerate(names):
            row,col=divmod(i,3);x=110+col*585;y=280+row*310
            box(d,(x,y,x+530,y+165),title,sub,i==s['active'] or (s['active']==1 and i==2))
            if col<2:arrow(d,(x+530,y+82),(x+579,y+82),min(1,max(0,t-i*.6)/1.2))
        arrow(d,(1545,445),(1545,520),reveal);arrow(d,(1545,520),(375,520),reveal);arrow(d,(375,520),(375,590),reveal)
        d.text((114,790),'Это маршрут работы. К предыдущему этапу можно вернуться.',font=font(31),fill=MUTED)
    elif kind=='dimensions':
        x0,y0=130,270;cell=128
        for row in range(4):
            for col in range(8):
                ix=row*8+col;lit=ix<min(32,4+t*8)
                d.rounded_rectangle((x0+col*cell,y0+row*cell,x0+(col+1)*cell-6,y0+(row+1)*cell-6),radius=6,fill='#27424b' if lit else PANEL,outline=ACCENT if lit else '#3b4b5e',width=2)
        d.text((1260,290),'8 × 4 = 32 кабинета',font=font(36,True),fill=INK)
        d.text((1260,400),'Размер',font=font(29),fill=MUTED)
        d.text((1260,445),'4000 × 2000 мм',font=font(36,True),fill=ACCENT)
        d.text((1260,565),'Разрешение',font=font(29),fill=MUTED)
        d.text((1260,610),'1536 × 768 px',font=font(36,True),fill=GOLD)
        d.text((130,825),'Условные характеристики учебного кабинета, не паспорт оборудования.',font=font(26),fill=MUTED)
    elif kind=='card':
        for i,line in enumerate(s['lines']):
            y=285+i*160
            d.rounded_rectangle((110,y,1810,y+120),radius=18,fill=PANEL)
            d.text((155,y+32),line,font=font(38),fill=INK)
    else:raise ValueError(kind)
    return im
def stamp(seconds,sep=','):
    ms=round(seconds*1000);h,ms=divmod(ms,3600000);m,ms=divmod(ms,60000);s,ms=divmod(ms,1000)
    return f'{h:02}:{m:02}:{s:02}{sep}{ms:03}'
def render(lesson,encode=True):
    folder=OUT/'source'/'montage'/lesson['id'];folder.mkdir(parents=True,exist_ok=True)
    total=sum(s['seconds'] for s in lesson['shots']);elapsed=0;entries=[];srt=[];vtt=['WEBVTT',''];meta=[]
    for i,s in enumerate(lesson['shots']):
        animated=s['kind'] not in ('ui','card')
        count=int(min(s['seconds'],5)*12) if animated else 1
        for n in range(count):
            t=n/12 if animated else 0
            path=folder/f'{i:02}-{n:03}.png'
            draw(lesson,s,t,elapsed+t,total).save(path,optimize=False)
            duration=(1/12 if n<count-1 else s['seconds']-(count-1)/12) if animated else s['seconds']
            entries.extend([f"file '{path.as_posix()}'",f'duration {duration:.6f}'])
        sample=folder/f'{i:02}-{count-1:03}.png'
        meta.append({'start':elapsed,'end':elapsed+s['seconds'],'kind':s['kind'],'frame':s.get('frame'),'preview':str(sample)})
        caption='\n'.join(wrap_px(s['subtitle'],font(37),W-170))
        srt.extend([str(i+1),f'{stamp(elapsed)} --> {stamp(elapsed+s["seconds"])}',caption,''])
        vtt.extend([f'{stamp(elapsed,".")} --> {stamp(elapsed+s["seconds"],".")}',caption,''])
        elapsed+=s['seconds']
    entries.append(f"file '{sample.as_posix()}'")
    concat=folder/'frames.ffconcat';concat.write_text('\n'.join(entries),encoding='utf-8')
    for ext,rows in [('srt',srt),('vtt',vtt)]:
        (OUT/'subtitles'/f'{lesson["id"]}.{ext}').write_text('\n'.join(rows),encoding='utf-8')
    (folder/'timeline.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf-8')
    if encode:
        dest=OUT/'videos'/f'{lesson["id"]}.mp4'
        cmd=['ffmpeg','-hide_banner','-loglevel','warning','-y','-f','concat','-safe','0','-i',str(concat),'-t',str(total),'-vf','fps=30','-c:v','libx264','-preset','fast','-crf','20','-pix_fmt','yuv420p','-an','-movflags','+faststart',str(dest)]
        with (OUT/'qa'/f'{lesson["id"]}-encode.log').open('w',encoding='utf-8') as log:subprocess.run(cmd,stdout=log,stderr=log,check=True)
    print(json.dumps({'id':lesson['id'],'seconds':total,'shots':len(meta)},ensure_ascii=False))
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    parser=argparse.ArgumentParser();parser.add_argument('--no-encode',action='store_true');args=parser.parse_args()
    render(PILOT,not args.no_encode)

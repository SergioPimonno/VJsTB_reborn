"""Apply the user's approved splash-style titles to genuine recorded lessons.

Run with py -3.13 (Pillow is installed there). Original videos, sidecars and QA
are kept by content hash. Replacement happens only after a full decode and
subtitle timing check. Reapplying to the same finished video is a no-op.
"""
from pathlib import Path
import argparse, hashlib, importlib.util, json, re, shutil, subprocess, textwrap
from PIL import Image, ImageDraw

ROOT=Path('D:/AVE_ToolBox_3.0_LiveCourse')
HOME=ROOT/'source/branding-v1'
CONFIG=Path(__file__).with_name('branding_content.json')
STYLE_SOURCE=ROOT/'design-preview/v01/render_brand_sample.py'
VERSION='approved-splash-v1'
OFFSET=8.0

def read(path):return json.loads(path.read_text(encoding='utf-8-sig'))
def write(path,value):
    path.parent.mkdir(parents=True,exist_ok=True)
    tmp=path.with_name(path.name+'.tmp')
    tmp.write_text(json.dumps(value,ensure_ascii=False,indent=2),encoding='utf-8')
    tmp.replace(path)
def sha(path):
    with path.open('rb') as stream:return hashlib.file_digest(stream,'sha256').hexdigest()
def run(args,**kw):subprocess.run(args,check=True,stdout=subprocess.DEVNULL,**kw)
def probe(path):return json.loads(subprocess.check_output(['ffprobe','-v','error','-show_streams','-show_format','-of','json',str(path)]))
def duration(path):return float(probe(path)['format']['duration'])

def initialize():
    HOME.mkdir(parents=True,exist_ok=True)
    frozen=HOME/'style.py'
    if not frozen.exists():shutil.copy2(STYLE_SOURCE,frozen)
    spec=importlib.util.spec_from_file_location('approved_course_style',frozen)
    style=importlib.util.module_from_spec(spec);spec.loader.exec_module(style)
    return style

S=initialize()
COURSE=read(ROOT/'course.json')
CONTENT=read(CONFIG)
LESSONS={x['id']:x for x in COURSE['lessons']}
MODULES={x['id']:x['title'] for x in COURSE['modules']}
ORDER=list(LESSONS)
assert set(CONTENT)==set(LESSONS),'Each of the 53 lessons must have its own title content'
LAYOUT={}

def fit(d,xy,value,size=35,color=None,bold=False,width=820,min_size=22):
    size0=size
    while d.textlength(value,font=S.font(size,bold))>width and size>min_size:size-=1
    actual=d.textlength(value,font=S.font(size,bold))
    assert actual<=width, f'Text overflow: {value}'
    assert xy[0]+actual<=1809 and xy[1]+size<1040
    S.text(d,xy,value,size,color or S.WHITE,bold)
    LAYOUT[(value,size,width)]={'text':value,'font':size,'reduced':size<size0,'width':round(actual,1),'limit':width}

FEATURE={
 'A02':('32','кабинета','8 колонок × 4 ряда'),
 'A03':('5 этапов','','От геометрии до файлов'),
 'C01':('L1 · L2 · L3','','Распределение питания'),
 'C03':('Порт → цепочка','','Порядок подключения'),
 'E01':('3072 × 1080','','Общий канвас, пиксели')
}
METRICS={
 'A02':[('32','кабинета'),('4000 × 2000','миллиметров'),('1536 × 768','пикселей')],
 'A03':[('36','учебных кабинетов'),('8 PDF','схем питания и сигнала'),('4 PNG','маски экранов и канвасов')],
 'C01':[('L1 · L2 · L3','выбор фазы'),('Esc','завершение цепочки'),('Ctrl + Z','отмена изменения')],
 'C03':[('Контроллер','источник сигнала'),('Порт','начало цепочки'),('Цепочка','порядок кабинетов')],
 'E01':[('2','экрана на общем канвасе'),('3072 × 1080','размер PNG, пиксели'),('PNG','экспортированная маска')]
}

def title_frame(code,t):
    if code=='A02':return S.lesson_title(t)
    title,bullets,result,practice=CONTENT[code]
    im,d=S.base();S.header(d)
    kicker=f'{code}  /  {MODULES[LESSONS[code]["module"]].upper()}'
    S.tracked(d,(112,197),kicker,22,S.AMBER,1.8)
    lines=title.split('\n')
    assert len(lines)<=2
    size=84
    while any(d.textlength(v,font=S.font(size,True))>880 for v in lines):size-=1
    assert size>=54
    for i,v in enumerate(lines):fit(d,(106,281+i*99),v,size,S.WHITE,True,880,54)
    for i,v in enumerate(bullets):
        a=S.ease((t-.12-i*.13)/.38);yy=560+i*80+round((1-a)*12)
        S.text(d,(112,yy+4),f'0{i+1}',25,S.mix(S.BG,S.TEAL,a),True)
        fit(d,(183,yy),v,35,S.mix(S.BG,S.WHITE,a),False,810,29)
    S.tile_grid(d,t+.32,1110,307,tw=75,th=67,gap=10,rows=3,wires=True)
    main,unit,detail=FEATURE.get(code,('ПРАКТИКА','','Три шага к результату'))
    fit(d,(1110,666),main,64,S.TEAL,True,690,42)
    if unit:fit(d,(1224,699),unit,32,S.MUTED,False,560)
    fit(d,(1110,763),detail,29,S.MUTED,False,690)
    S.footer(d,'СОЗДАЁМ • НАСТРАИВАЕМ • ПРОВЕРЯЕМ','AVE_ToolBox 3.0')
    return im

def next_text(code):
    n=ORDER.index(code)+1
    if n>=len(ORDER):return 'Курс завершён — примените навыки в своём проекте'
    title=CONTENT[ORDER[n]][0].replace('\n',' ')
    if 'А'<=title[0]<='Я':title=title[0].lower()+title[1:]
    return 'Далее — '+title

def outro_frame(code,t):
    if code=='A02':return S.ending(t)
    title,bullets,result,practice=CONTENT[code]
    im,d=S.base();S.header(d)
    S.tracked(d,(112,197),f'{code}  /  РЕЗУЛЬТАТ УРОКА',22,S.AMBER,1.8)
    fit(d,(106,278),result,80,S.WHITE,True,1696,48)
    fit(d,(112,395),title.replace('\n',' '),35,S.MUTED,False,1696)
    metrics=METRICS.get(code,[(f'0{i+1}',b) for i,b in enumerate(bullets)])
    for x,width,(val,label) in zip([112,610,1245],[460,600,563],metrics):
        fit(d,(x,508),val,60,S.TEAL,True,width,34)
        fit(d,(x,591),label,28,S.MUTED,False,width,22)
    d.line((112,671,1808,671),fill=S.EDGE,width=1)
    S.tracked(d,(112,723),'ЗАКРЕПИТЕ РЕЗУЛЬТАТ',21,S.AMBER,2)
    fit(d,(112,771),practice,40,S.WHITE,True,1696,30)
    fit(d,(112,856),next_text(code),29,S.MUTED,False,1696,23)
    d.rounded_rectangle((112,953,112+round(1696*S.ease(t/1.1)),957),radius=2,fill=S.TEAL)
    S.footer(d,'ПРАКТИЧЕСКИЙ КУРС','AVE_ToolBox 3.0')
    return im

def render(fn,seconds,path):
    p=subprocess.Popen(['ffmpeg','-y','-hide_banner','-loglevel','error','-f','rawvideo',
       '-pix_fmt','rgb24','-s','1920x1080','-r','20','-i','-','-an','-c:v','libx264',
       '-preset','fast','-crf','18','-threads','3','-pix_fmt','yuv420p','-movflags','+faststart',str(path)],stdin=subprocess.PIPE)
    try:
        for i in range(round(seconds*20)):p.stdin.write(fn(i/20).tobytes())
    finally:p.stdin.close()
    if p.wait():raise RuntimeError('Render failed: '+str(path))

def prepare(code,animate=True):
    folder=HOME/'lessons'/code;folder.mkdir(parents=True,exist_ok=True)
    data={'id':code,'title':CONTENT[code][0],'contents':CONTENT[code][1],
          'result':CONTENT[code][2],'practice':CONTENT[code][3],'next':next_text(code),
          'metrics':METRICS.get(code),'version':VERSION,
          'status':'graphics_only_not_evidence_of_completed_recording'}
    signature=hashlib.sha256(json.dumps(data,ensure_ascii=False,sort_keys=True).encode()).hexdigest()
    manifest=folder/'graphics.json'
    if manifest.exists() and read(manifest).get('signature')==signature and (not animate or all((folder/f'{p}.mp4').exists() for p in ['title','outro'])):
        return folder
    title_frame(code,2).save(folder/'title.png')
    outro_frame(code,2).save(folder/'outro.png')
    if animate:
        render(lambda t:title_frame(code,t),5.8,folder/'title.mp4')
        render(lambda t:outro_frame(code,t),6.4,folder/'outro.mp4')
    data.update(signature=signature,animated_assets=animate)
    write(manifest,data)
    return folder

def parse_srt(path):
    cues=[]
    for block in path.read_text(encoding='utf-8-sig').strip().split('\n\n'):
        lines=block.splitlines()
        if not lines:continue
        a,b=lines[1].split(' --> ')
        def sec(v):
            h,m,s=v.replace(',','.').split(':');return int(h)*3600+int(m)*60+float(s)
        cues.append((sec(a),sec(b),'\n'.join(lines[2:])))
    return cues

def stamp(t,decimal=','):
    n=round(t*1000)
    return f'{n//3600000:02}:{n//60000%60:02}:{n//1000%60:02}{decimal}{n%1000:03}'

def build_subtitles(code,source,body_duration,total,path):
    cues=[(.15,2.5,'AVE_ToolBox 3.0. Практический курс.'),
          (2.8,8.0,CONTENT[code][0].replace('\n',' ')+'.\n'+'; '.join(CONTENT[code][1])+'.')]
    original=parse_srt(source)
    cues.extend((a+OFFSET,b+OFFSET,v) for a,b,v in original)
    cues.append((body_duration+OFFSET,total-.35,CONTENT[code][2]+'.\n'+CONTENT[code][3]+'.'))
    previous=0
    for a,b,v in cues:
        assert a>=previous-.015 and b>a and b<=total+.015,(a,b,previous,total)
        previous=b
    content='\n\n'.join(f'{i+1}\n{stamp(a)} --> {stamp(b)}\n{v}' for i,(a,b,v) in enumerate(cues))+'\n'
    path.write_text(content,encoding='utf-8')
    path.with_suffix('.vtt').write_text('WEBVTT\n\n'+re.sub(r'(\d{2}:\d{2}:\d{2}),(\d{3})',r'\1.\2',content),encoding='utf-8')
    return len(cues)

def apply(video):
    name=video.stem;code=name[:3]
    assert code in CONTENT and re.match(r'^[A-I]\d{2}_',name),name
    qa_path=ROOT/'qa'/(name+'.json')
    old=read(qa_path)
    digest=sha(video)
    if old.get('branding',{}).get('version')==VERSION and old.get('sha256')==digest:
        print('Already branded '+code,flush=True);return old
    assets=prepare(code)
    backup=ROOT/'source/pre-branding-v1'/name/digest[:12]
    backup.mkdir(parents=True,exist_ok=True)
    body=backup/video.name
    if not body.exists():shutil.copy2(video,body)
    assert sha(body)==digest
    for source in [qa_path,ROOT/'subtitles'/(name+'.srt'),ROOT/'subtitles'/(name+'.vtt')]:
        target=backup/source.name
        if not target.exists():shutil.copy2(source,target)
    D=duration(body)
    work=ROOT/'work-in-progress/branding'/name;work.mkdir(parents=True,exist_ok=True)
    chapters=work/'chapters.txt'
    chapter_text=';FFMETADATA1\n'
    for start,end,label in [(0,2.5,'Интро'),(2.5,8,'В этом уроке'),(8,8+D,'Практика в приложении'),(8+D,D+14.1,'Итоги и задание')]:
        chapter_text+=f'[CHAPTER]\nTIMEBASE=1/1000\nSTART={round(start*1000)}\nEND={round(end*1000)}\ntitle={label}\n'
    chapters.write_text(chapter_text,encoding='utf-8')
    candidate=work/'branded.mp4'
    filters=';'.join([f'[{i}:v]settb=AVTB,setpts=PTS-STARTPTS,format=yuv420p[v{i}]' for i in range(4)]+[
        '[v0][v1]xfade=transition=fade:duration=0.3:offset=2.5[a]',
        '[a][v2]xfade=transition=fade:duration=0.3:offset=8.0[b]',
        f'[b][v3]xfade=transition=fade:duration=0.3:offset={D+7.7:.3f},fade=t=in:st=0:d=0.15,fade=t=out:st={D+13.75:.3f}:d=0.35[out]'])
    print('Encoding '+code+f' ({D:.1f} s body)',flush=True)
    run(['ffmpeg','-y','-hide_banner','-loglevel','error','-i',str(HOME/'intro.mp4'),
         '-i',str(assets/'title.mp4'),'-i',str(body),'-i',str(assets/'outro.mp4'),'-i',str(chapters),
         '-filter_complex_threads','1','-filter_complex',filters,'-map','[out]','-map_metadata','4',
         '-an','-c:v','libx264','-preset','veryfast','-crf','18','-threads','3','-pix_fmt','yuv420p',
         '-movflags','+faststart',str(candidate)])
    run(['ffmpeg','-v','error','-xerror','-i',str(candidate),'-f','null','-'])
    p=probe(candidate);total=float(p['format']['duration']);vs=[s for s in p['streams'] if s['codec_type']=='video']
    assert len(vs)==1 and vs[0]['width']==1920 and vs[0]['height']==1080
    assert vs[0]['avg_frame_rate']=='20/1'
    assert not any(s['codec_type']=='audio' for s in p['streams'])
    assert abs(total-(D+14.1))<.08,(D,total)
    new_srt=work/(name+'.srt')
    count=build_subtitles(code,backup/(name+'.srt'),D,total,new_srt)
    frames=[]
    for t,label in [(4.0,'title'),(10.0,'body-start'),(D+10.0,'outro')]:
        shot=work/(label+'.png')
        run(['ffmpeg','-y','-v','error','-ss',str(t),'-i',str(candidate),'-frames:v','1',str(shot)])
        frames.append(str(shot))
    report=dict(old)
    report.update(duration=total,file=str(video),sha256=sha(candidate),
        source='real desktop recording with approved animated course cards')
    report['segments']=[dict(x,output_start=x['output_start']+OFFSET) for x in old.get('segments',[])]
    report['branding']={'version':VERSION,'approval':'User approved variant 01 on 2026-11-29',
        'body_duration':D,'body_offset':OFFSET,'backup':str(backup),'original_sha256':digest,
        'intro_seconds':2.8,'title_seconds':5.8,'outro_seconds':6.4,'transition_seconds':.3,
        'full_decode':'passed','subtitle_cues':count,'subtitle_shift_seconds':OFFSET,'qa_frames':frames,
        'body_edit':'complete original body retained, with 0.3 s boundary crossfades'}
    # Stage beside the destination, then atomic replacement; preserve candidate for QA.
    staged=video.with_name(video.stem+'.branding-pending.mp4')
    shutil.copy2(candidate,staged);staged.replace(video)
    shutil.copy2(new_srt,ROOT/'subtitles'/new_srt.name)
    shutil.copy2(new_srt.with_suffix('.vtt'),ROOT/'subtitles'/new_srt.with_suffix('.vtt').name)
    write(qa_path,report)
    current=read(ROOT/'course.json')
    for l in current['lessons']:
        if l['id']==code:
            l['branding']=VERSION
            if video.parent==ROOT/'videos':l['duration_seconds']=total
    write(ROOT/'course.json',current)
    print('Verified and updated '+code+f': {total:.2f} s',flush=True)
    return report

def main():
    p=argparse.ArgumentParser()
    p.add_argument('--prepare-all',action='store_true');p.add_argument('--apply-ready',action='store_true')
    p.add_argument('--video',type=Path);p.add_argument('--stills-only',action='store_true')
    args=p.parse_args()
    if not (HOME/'intro.mp4').exists():shutil.copy2(ROOT/'design-preview/v01/intro.mp4',HOME/'intro.mp4')
    shutil.copy2(CONFIG,HOME/'branding_content.json')
    c=read(ROOT/'course.json')
    c['branding'].update(status='approved',version=VERSION,approved_on='2026-11-29',
        required_for_all_lessons=True,body_offset_seconds=OFFSET,assets='source/branding-v1',
        pipeline='tools/video-course/brand_lessons.py')
    c['branding'].pop('apply_to_all_lessons_after_review',None)
    write(ROOT/'course.json',c)
    if args.prepare_all:
        for code in ORDER:
            prepare(code,not args.stills_only)
            print('Prepared '+code,flush=True)
        write(HOME/'layout-check.json',{'lessons':len(ORDER),'overflow':False,'text_checks':list(LAYOUT.values())})
    if args.apply_ready:
        reports=[apply(v) for v in sorted((ROOT/'videos').glob('*.mp4'))]
        write(HOME/'ready-videos.json',{'updated':len(reports),'files':[{'file':x['file'],'duration':x['duration'],'sha256':x['sha256']} for x in reports]})
    if args.video:apply(args.video.resolve())

if __name__=='__main__':main()

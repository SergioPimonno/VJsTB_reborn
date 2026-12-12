"""Assemble genuine desktop footage, removing operator waits and adding subtitles.
The practice section uses no re-created UI, synthetic cursor or freeze frames.
Approved animated course cards are added by the final branding stage.
"""
import argparse, json, pathlib, subprocess, textwrap, hashlib, re
ROOT=pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse'); RAW=ROOT/'raw'

def run(args):subprocess.run(args,check=True,stdout=subprocess.DEVNULL)
def stamp(t):
    m=round(t*1000);return f'{m//3600000:02}:{m//60000%60:02}:{m//1000%60:02},{m%1000:03}'
def edit(plan):
    name=plan['id']; work=ROOT/'source/live-edits'/name;work.mkdir(parents=True,exist_ok=True)
    events=[json.loads(x) for x in (RAW/'takes.jsonl').read_text(encoding='utf-8').splitlines()]
    clips=[];subs=[];ass_lines=[];timeline=[];clock=0
    for i,item in enumerate(plan['segments']):
        meta=json.loads((RAW/(item['recording']+'.json')).read_text(encoding='utf-8'))
        start=item.get('start');duration=item.get('duration',8)
        event=events[item['event']] if 'event' in item else None
        if start is None:start=max(0,(event['utc']-meta['utc_start_ms'])/1000-1.1)
        caption=item.get('caption',event['caption'] if event else '')
        crop=item.get('crop',plan['crops'][item['recording']])
        x,y,w,h=crop
        part=work/f'{i:03}.mp4'
        max_h, top = (860, 82) if plan.get('route') else (940, 20)
        vf=f'crop={w}:{h}:{x}:{y},scale=1880:{max_h}:force_original_aspect_ratio=decrease:force_divisible_by=2,pad=1920:1080:(ow-iw)/2:{top}:color=0x121923,setsar=1,fps=20'
        run(['ffmpeg','-y','-hide_banner','-loglevel','error','-ss',str(start),'-i',meta['file'],
             '-t',str(duration),'-vf',vf,'-an','-c:v','libx264','-preset','veryfast','-crf','19','-threads','3',str(part)])
        actual=float(subprocess.check_output(['ffprobe','-v','error','-show_entries','format=duration','-of','default=noprint_wrappers=1:nokey=1',str(part)]))
        if abs(actual-duration)>.2:raise RuntimeError(f'Truncated segment {i}: {actual} / {duration}')
        wrapped='\n'.join(textwrap.wrap(caption,83))
        assert len(wrapped.splitlines())<=2
        subs.append(f'{i+1}\n{stamp(clock)} --> {stamp(clock+actual)}\n{wrapped}\n')
        at=lambda t: stamp(t).replace(',', '.')[:-1].lstrip('0') if t>=3600 else '0'+stamp(t)[1:].replace(',', '.')[:-1]
        ass_text=wrapped.replace('\n',r'\N')
        ass_lines.append(f'Dialogue: 0,{at(clock)},{at(clock+actual)},Default,,0,0,0,,{ass_text}')
        if plan.get('route'):
            for stage,label in enumerate(plan['route']):
                color='&H71E5A8&' if stage==item.get('stage') else '&HABB4C0&'
                px=220+370*stage
                route_text = r'{\an5\pos('+str(px)+r',42)\fs26\c'+color+r'}'+str(stage+1)+'. '+label
                ass_lines.append(f'Dialogue: 1,{at(clock)},{at(clock+actual)},Default,,0,0,0,,{route_text}')
                if stage < len(plan['route'])-1:
                    arrow=r'{\an5\pos('+str(px+185)+r',42)\fs26\c&H738196&}→'
                    ass_lines.append(f'Dialogue: 1,{at(clock)},{at(clock+actual)},Default,,0,0,0,,{arrow}')
        timeline.append({'recording':item['recording'],'source_start':start,'source_duration':actual,
                         'output_start':clock,'caption':caption,'crop':crop})
        clock+=actual;clips.append(part)
    concat=work/'concat.txt';concat.write_text('\n'.join("file '"+p.as_posix()+"'" for p in clips),encoding='utf-8')
    clean=work/'joined.mp4';run(['ffmpeg','-y','-hide_banner','-loglevel','error','-f','concat','-safe','0','-i',str(concat),'-c','copy',str(clean)])
    srt=work/'captions.srt';srt.write_text('\n'.join(subs),encoding='utf-8')
    ass=work/'captions.ass'
    ass.write_text('[Script Info]\nScriptType: v4.00+\nPlayResX: 1920\nPlayResY: 1080\nWrapStyle: 2\n\n[V4+ Styles]\nFormat: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\nStyle: Default,Segoe UI,38,&H00FFFFFF,&H00FFFFFF,&H00121923,&H00121923,0,0,0,0,100,100,0,0,1,2,0,2,70,70,28,1\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n'+'\n'.join(ass_lines)+'\n',encoding='utf-8')
    output=ROOT/'work-in-progress'/f'{name}.mp4';output.parent.mkdir(exist_ok=True)
    # Relative filter path avoids Windows drive-colon escaping.
    subprocess.run(['ffmpeg','-y','-hide_banner','-loglevel','error','-i',str(clean),'-vf',
        'ass=captions.ass',
        '-an','-c:v','libx264','-preset','veryfast','-crf','19','-threads','3','-movflags','+faststart',str(output)],check=True,cwd=work)
    run(['ffmpeg','-v','error','-i',str(output),'-f','null','-'])
    (ROOT/'subtitles'/f'{name}.srt').write_text('\n'.join(subs),encoding='utf-8')
    vtt = re.sub(r'(\d{2}:\d{2}:\d{2}),(\d{3})', r'\1.\2', '\n'.join(subs))
    (ROOT/'subtitles'/f'{name}.vtt').write_text('WEBVTT\n\n'+vtt,encoding='utf-8')
    report={'id':name,'duration':clock,'segments':timeline,'file':str(output),'source':'real desktop recording',
            'full_lesson_complete':False,'audio':False,'sha256':hashlib.sha256(output.read_bytes()).hexdigest()}
    (ROOT/'qa'/f'{name}.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    course=json.loads((ROOT/'course.json').read_text(encoding='utf-8'))
    if course.get('branding',{}).get('status')=='approved' and re.match(r'^[A-I]\d{2}_',name):
        subprocess.run(['py','-3.13','-X','utf8',str(pathlib.Path(__file__).with_name('brand_lessons.py')),
                        '--video',str(output)],check=True)
        report=json.loads((ROOT/'qa'/f'{name}.json').read_text(encoding='utf-8'))
    print(json.dumps({'id':name,'duration':report['duration'],'body_duration':clock,'segments':len(clips)},ensure_ascii=False),flush=True)

if __name__=='__main__':
    a=argparse.ArgumentParser();a.add_argument('plan');args=a.parse_args()
    edit(json.loads(pathlib.Path(args.plan).read_text(encoding='utf-8')))

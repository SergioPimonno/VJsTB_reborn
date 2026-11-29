"""Continuous desktop recording with explicit start/stop commands and UTC timing.
No application automation. Real FFmpeg gdigrab frames, including the OS cursor.
"""
import json, pathlib, subprocess, time, sys

ROOT=pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse')
RAW=ROOT/'raw'; RAW.mkdir(exist_ok=True)

def backdrop():
    import tkinter as tk
    w=tk.Tk();w.title('AVE — фон учебной записи');w.geometry('1680x1120+0+0')
    w.overrideredirect(True);w.configure(bg='#121923')
    tk.Label(w,text='AVE_ToolBox 3.0',font=('Segoe UI',28),fg='#d7e6ef',bg='#121923').place(x=72,y=62)
    tk.Label(w,text='Учебная установка · 29.11.2026',font=('Segoe UI',15),fg='#8da4b6',bg='#121923').place(x=75,y=117)
    w.mainloop()

def main():
    commands=RAW/'commands.jsonl';commands.touch(exist_ok=True)
    (RAW/'recorder-ready.json').write_text(json.dumps({'utc':time.time(),'status':'ready'}))
    recording=None;log=None;meta=None
    with commands.open('r',encoding='utf-8') as incoming:
        incoming.seek(0,2)
        while True:
            line=incoming.readline()
            if not line:
                time.sleep(.1);continue
            command=json.loads(line)
            if command['op']=='start':
                if recording is not None:raise RuntimeError('Previous recording still active')
                name=command['name'];target=RAW/f'{name}.mkv'
                if target.exists():raise FileExistsError(target)
                log=(RAW/f'{name}.ffmpeg.log').open('wb')
                args=['ffmpeg','-hide_banner','-loglevel','warning','-f','gdigrab','-framerate','20',
                      '-offset_x','0','-offset_y','0','-video_size','2520x1680','-draw_mouse','1',
                      '-i','desktop','-an','-c:v','libx264','-preset','ultrafast','-crf','18',
                      '-pix_fmt','yuv420p',str(target)]
                started=time.time()*1000
                recording=subprocess.Popen(args,stdin=subprocess.PIPE,stdout=subprocess.DEVNULL,stderr=log,
                                           creationflags=subprocess.CREATE_NO_WINDOW)
                meta={'name':name,'file':str(target),'utc_start_ms':started,'ffmpeg_pid':recording.pid,
                      'fps':20,'width':2520,'height':1680,'audio':False,'source':'continuous desktop gdigrab'}
                (RAW/f'{name}.json').write_text(json.dumps(meta,indent=2),encoding='utf-8')
                print('START '+name,flush=True)
            elif command['op'] in ('stop','exit'):
                if recording is not None:
                    recording.communicate(b'q\n',timeout=30);log.close()
                    meta['utc_end_ms']=time.time()*1000;meta['exit_code']=recording.returncode
                    (RAW/f'{meta["name"]}.json').write_text(json.dumps(meta,indent=2),encoding='utf-8')
                    print('STOP '+meta['name'],flush=True);recording=None
                if command['op']=='exit':break

if __name__=='__main__':
    if '--backdrop' in sys.argv:backdrop()
    else:main()

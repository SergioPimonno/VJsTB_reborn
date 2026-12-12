"""Package verified lesson files, sources for self-recording, and a local player."""
import argparse,hashlib,html,json,pathlib,shutil,subprocess,sys,urllib.request,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[2];OUT=pathlib.Path('D:/AVE_ToolBox_3.0_VideoCourse')
sys.path.insert(0,str(ROOT/'outputs/video-course-3.0-20261128/source/python-libs'))
from PIL import Image,ImageDraw,ImageFont
from curriculum import COURSE
from video_storyboards import EXTERNAL
from batch_course import stamp
def dump(p,data):p.write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf-8')
def omit_nulls(value):
    if isinstance(value,dict):return {k:omit_nulls(v) for k,v in value.items() if v is not None}
    if isinstance(value,list):return [omit_nulls(v) for v in value]
    return value
def prepare():
    old=ROOT/'outputs/video-course-3.0-20261128'
    for p in (old/'scripts').glob('*'):shutil.copy2(p,OUT/'scripts'/p.name)
    for name in ['СЦЕНАРИИ_ВСЕХ_УРОКОВ.md','AVE_3.0_Сценарии_52_уроков.zip','screenplays.json']:shutil.copy2(old/name,OUT/name)
    manifest=json.loads((OUT/'frames/frames.json').read_text(encoding='utf-8'))
    for p in (OUT/'frames').glob('*.png'):
        w,h=Image.open(p).size
        if p.stem not in manifest:manifest[p.stem]=dict(width=w,height=h,controls=[],type='real-browser-capture' if p.stem.startswith('designer') else 'native-staged-frame')
    dump(OUT/'frames/frames.json',manifest)
    demo=next(OUT.glob('demo-data-*'));workspace=json.loads((demo/'workspace.json').read_text(encoding='utf-8'));lib=json.loads((demo/'library.json').read_text(encoding='utf-8'))
    dump(OUT/'materials/course-project.json',workspace['projects'][0])
    mapping={'cabinets':'cabinetTypes','equipment':'equipmentPresets','cables':'cableTypes','cableLengths':'cableLengthProfiles','hoists':'hoistTypes','trusses':'trussProfiles','structureFrames':'structureFrameTypes','cases':'caseTypes','vehicles':'vehicleTypes','roomEquipment':'roomEquipmentTypes','roomFurniture':'roomFurnitureTypes','receiverCards':'receiverCardTypes','powerSupplies':'powerSupplyTypes','networkDevices':'networkDeviceTypes','powerConnectors':'powerConnectorPresets'}
    dump(OUT/'materials/course-library.json',omit_nulls(dict(kind='AVE_LIBRARY',formatVersion=1,categories={k:lib.get(v,[]) for k,v in mapping.items()})))
    shutil.copy2(ROOT/'addons/company-equipment/src/test/resources/equipment/snapshot.json',OUT/'materials/equipment-demo-snapshot.json')
    connection=OUT/'source/api-demo/connection.json'
    if connection.exists():
        c=json.loads(connection.read_text())
        for op,name in [('library.import.preview','course-library.json'),('project.import.preview','course-project.json')]:
            body=json.dumps({'params':{'path':str(OUT/'materials'/name)}}).encode()
            req=urllib.request.Request(c['base']+'ops/'+op,data=body,headers={'Authorization':'Bearer '+c['token'],'Content-Type':'application/json'})
            try:
                with urllib.request.urlopen(req,timeout=90) as response:result=json.load(response)
            except urllib.error.HTTPError as error:
                print(op,error.read().decode('utf-8'),flush=True);raise
            dump(OUT/'qa'/(op+'.json'),result);assert result['ok']
    (OUT/'materials/Учебная_схема.graphml').write_text('''<?xml version="1.0" encoding="UTF-8"?>
<graphml xmlns="http://graphml.graphdrawing.org/xmlns" xmlns:y="http://www.yworks.com/xml/graphml">
<key id="d0" for="node" yfiles.type="nodegraphics"/><key id="d1" for="edge" yfiles.type="edgegraphics"/>
<graph id="G" edgedefault="directed">
<node id="n0"><data key="d0"><y:ShapeNode><y:Geometry x="0" y="0" width="180" height="80"/><y:NodeLabel>Учебный медиасервер</y:NodeLabel><y:Shape type="rectangle"/></y:ShapeNode></data></node>
<node id="n1"><data key="d0"><y:ShapeNode><y:Geometry x="300" y="0" width="180" height="80"/><y:NodeLabel>Учебный контроллер</y:NodeLabel><y:Shape type="rectangle"/></y:ShapeNode></data></node>
<node id="n2"><data key="d0"><y:ShapeNode><y:Geometry x="600" y="0" width="180" height="80"/><y:NodeLabel>Центральный экран</y:NodeLabel><y:Shape type="rectangle"/></y:ShapeNode></data></node>
<edge id="e0" source="n0" target="n1"><data key="d1"><y:PolyLineEdge><y:EdgeLabel>Видеосигнал</y:EdgeLabel></y:PolyLineEdge></data></edge>
<edge id="e1" source="n1" target="n2"><data key="d1"><y:PolyLineEdge><y:EdgeLabel>LED-данные</y:EdgeLabel></y:PolyLineEdge></data></edge>
</graph></graphml>''',encoding='utf-8')
    (OUT/'materials/README.md').write_text('''# Учебные материалы

`course-project.json` и `course-library.json` — основной вымышленный пример из кадров курса. Проверены штатными операциями предварительного просмотра импорта. Библиотека хранится отдельно от проекта. Импорт проекта через `project.import.preview` → `project.import` создаёт независимую копию; параметры берутся из capabilities текущей программы. Не подменяйте ими рабочий workspace.json.

`project.json` и `library.json` — второй демонстрационный пример, экспортированный самим приложением. `library-template.xlsx` — штатный шаблон Excel. Откройте шаблон в табличном редакторе и заполните свою копию по H03.

`equipment-demo-snapshot.json` — вымышленный склад для I02, не выгрузка вашей компании. `equipment-check.json` — настоящий ответ проверки: нужно 4, доступно 3, нехватка 1. Даты и остатки в этом примере условные.

`Учебная_схема.graphml` — три подписанных узла для D05; сопоставление с библиотекой выполняется в окне импорта. `test-pattern.mp4` — короткое видео без звука для контента и маппинга.

`API/` — ответы реального локального учебного экземпляра: возможности, состояние, сцена и экспорты. Секреты подключения сюда не включены. Полный каталог API относится к зафиксированной сборке 3.0.
''',encoding='utf-8')
    if not (OUT/'materials/test-pattern.mp4').exists():subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-y','-f','lavfi','-i','testsrc2=size=1280x720:rate=30','-t','6','-c:v','libx264','-preset','fast','-crf','20','-pix_fmt','yuv420p','-an',str(OUT/'materials/test-pattern.mp4')],check=True)
    print('PREPARED materials and frame index',flush=True)
def live():
    data=json.loads((OUT/'source/designer-live/timeline.json').read_text(encoding='utf-8'));events=data['events'];raw=data['recording']
    duration=float(subprocess.check_output(['ffprobe','-v','error','-show_entries','format=duration','-of','default=nw=1:nk=1',raw],text=True));total=events[-1]['time'];offset=max(0,duration-total)
    srt=[];vtt=['WEBVTT',''];rows=[]
    for i,event in enumerate(events[:-1]):
        begin=0 if i==0 else event['time'];end=events[i+1]['time'];cap=event['caption']
        srt.extend([str(i+1),f'{stamp(begin)} --> {stamp(end)}',cap,'']);vtt.extend([f'{stamp(begin,".")} --> {stamp(end,".")}',cap,''])
        rows.append(f'{stamp(begin,".")} — {cap}')
    (OUT/'subtitles/H06_live.srt').write_text('\n'.join(srt),encoding='utf-8');(OUT/'subtitles/H06_live.vtt').write_text('\n'.join(vtt),encoding='utf-8')
    (OUT/'scripts/H06_live.md').write_text('# H06. Живой пример в браузерном конструкторе\n\n'+'\n\n'.join(rows),encoding='utf-8')
    dest=OUT/'videos/H06_live.mp4'
    if not dest.exists():
        subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-y','-ss',str(offset),'-i',raw,'-t',str(total),'-vf',"fps=30,subtitles=H06_live.srt:force_style='FontName=Segoe UI,FontSize=20,Outline=1,BorderStyle=3,BackColour=&H80000000,MarginV=14'",'-c:v','libx264','-crf','21','-preset','fast','-threads','3','-pix_fmt','yuv420p','-an','-movflags','+faststart',str(dest)],cwd=OUT/'subtitles',check=True)
    result=subprocess.run(['ffmpeg','-v','error','-i',str(dest),'-f','null','-'],capture_output=True,text=True);assert result.returncode==0 and not result.stderr
    dump(OUT/'qa/H06_live.json',dict(seconds=total,decode='passed',type='live browser actions',subtitles='burned-in+srt+vtt',sha256=hashlib.file_digest(dest.open('rb'),'sha256').hexdigest()))
    print('PREPARED live designer video',flush=True)
def finish():
    reports=[json.loads((OUT/'qa'/f'{l["id"]}.json').read_text(encoding='utf-8')) for l in COURSE['lessons']]
    assert len(reports)==52 and all(r['decode']=='passed' for r in reports)
    seconds=sum(r['seconds'] for r in reports);size=sum(r['bytes'] for r in reports)
    lessons=[];coverage=[];programme=['# AVE_ToolBox 3.0 — 52 видеоурока','',f'Общая длительность основных уроков: {seconds//3600} ч {(seconds%3600)//60} мин {seconds%60} с.','',
      'Пошаговые видеоразборы: настоящие кадры интерфейса, крупные планы, русские субтитры и поясняющие схемы. Дополнительно — живая запись браузерного конструктора H06_live.','']
    for mod in COURSE['modules']:
        programme.extend([f'## {mod["id"]}. {mod["title"]}',''])
        for l in COURSE['lessons']:
            if l['module']!=mod['id']:continue
            r=next(r for r in reports if r['id']==l['id']);lesson=dict(l,seconds=r['seconds'],status='video-explainer-ready',video=f'videos/{l["id"]}.mp4',script=f'scripts/{l["id"]}.md');lessons.append(lesson)
            programme.append(f'- [{l["id"]}. {l["title"]}]({lesson["video"]}) — {r["seconds"]//60}:{r["seconds"]%60:02}; [сценарий]({lesson["script"]}).')
            for feature in l['coverage']:coverage.append(dict(lesson=l['id'],feature=feature,script='written-source-checked',video='explanatory-lesson-exported',practical_acceptance='not-individually-certified'))
        programme.append('')
    dump(OUT/'course.json',dict(COURSE,lessons=lessons));dump(OUT/'coverage.json',coverage)
    (OUT/'ПРОГРАММА_КУРСА.md').write_text('\n'.join(programme),encoding='utf-8')
    scope='Основные ролики — монтаж настоящих кадров приложения и поясняющей графики. Это пошаговые разборы, а не непрерывная запись каждого жеста. H06_live содержит живую запись браузерного конструктора. Облачный обмен, подключение к оборудованию и импорт в сторонние программы объясняются без выполнения операций в реальных аккаунтах или на технике.'
    readme=f'''# AVE_ToolBox 3.0 — видеокурс

Готовы **52 основных видеоурока** и дополнительный **H06_live**. Основной курс: **{seconds//3600} ч {(seconds%3600)//60} мин {seconds%60} с**. Инженерная станция AVE; курс менеджера AVM сюда не входит.

Откройте [оглавление с плеером](index.html) или [программу курса](ПРОГРАММА_КУРСА.md). Видео находятся в `videos/`. [Все 52 сценария одной книгой](СЦЕНАРИИ_ВСЕХ_УРОКОВ.md), отдельные сценарии — `scripts/`, [учебные файлы](materials/README.md).

Видео: H.264, 1920×1080, 30 кадров/с, **без звука**. Русские субтитры вшиты; SRT/VTT в `subtitles/` предназначены для вашего монтажа. Не включайте второй слой субтитров поверх вшитых.

{scope}

Каждый основной урок содержит задачу, подготовку, последовательность шагов с проверками, поясняющую схему, типичную ошибку и самостоятельное задание. Сценарии сначала были написаны целиком, затем подготовлены видео. Для собственной записи используйте последовательность кадров в сценарии; монтажные таймкоды текущих видео лежат в `source/montage/`.

Технически проверены все MP4: декодирование без ошибок, размер, частота кадров, отсутствие звука, длительность. Контактные листы и отчёты — `qa/`. Карта `coverage.json` отделяет объяснение темы в ролике от индивидуальной приёмки функции: сквозное выполнение всех операций всех уроков на оборудовании и в сторонних программах не заявляется.

Кадры основаны на отдельной сборке 3.0 и вымышленных данных. Для редактора траекторий использованы актуальные исходники 3.0 из текущего проекта, в отдельной папке производства. Основная установленная программа и рабочие данные пользователя не подменялись.
'''
    (OUT/'README.md').write_text(readme,encoding='utf-8')
    cards=[]
    for mod in COURSE['modules']:
        cards.append(f'<h2>{html.escape(mod["id"]+". "+mod["title"])}</h2>')
        for l in lessons:
            if l['module']==mod['id']:cards.append(f'<button class="lesson" data-id="{l["id"]}"><b>{l["id"]}</b> {html.escape(l["title"])}<small>{l["seconds"]//60}:{l["seconds"]%60:02}</small></button>')
    page='''<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>AVE_ToolBox 3.0 · Видеокурс</title><style>
*{box-sizing:border-box}body{margin:0;background:#101923;color:#f3f6fa;font:16px/1.5 Segoe UI,Arial,sans-serif}header{padding:26px 32px;border-bottom:1px solid #324254}header b{color:#5de1cf}h1{font-size:27px;margin:5px 0}header p{color:#9fb0c4;margin:6px 0}a{color:#5de1cf}main{display:grid;grid-template-columns:370px 1fr;gap:24px;padding:24px}nav{max-height:78vh;overflow:auto;padding-right:12px}nav h2{font-size:17px;color:#f4bf68;margin:25px 0 12px}input{width:100%;padding:11px;border:1px solid #42546a;border-radius:8px;background:#192736;color:white}.lesson{display:block;text-align:left;width:100%;color:#f3f6fa;background:#192736;border:1px solid #304256;border-radius:8px;padding:11px 12px;margin:7px 0;cursor:pointer;font:inherit}.lesson[hidden]{display:none}.lesson b{color:#5de1cf}.lesson small{display:block;color:#9fb0c4}.lesson.active{border-color:#5de1cf;background:#233b44}video{display:block;width:100%;max-height:70vh;background:black}article h2{font-size:23px;margin:0 0 14px}.links{display:flex;gap:20px;flex-wrap:wrap;padding:16px 0}.scope{color:#9fb0c4;font-size:14px}.controls button{background:#223c44;color:#f3f6fa;border:1px solid #5de1cf;border-radius:7px;padding:8px 16px;margin-right:10px;cursor:pointer}footer{padding:18px 30px;color:#9fb0c4}@media(max-width:900px){main{grid-template-columns:1fr}nav{max-height:280px}header,main{padding:16px}}</style>
<header><b>AVE_ToolBox 3.0 / ИНЖЕНЕРНЫЙ КУРС</b><h1>От первого экрана до рабочего комплекта</h1><p>52 урока · без голоса · русские субтитры · __DURATION__</p><a href="СЦЕНАРИИ_ВСЕХ_УРОКОВ.md">Все сценарии</a> · <a href="materials/README.md">Учебные файлы</a> · <a href="videos/H06_live.mp4">Живой пример конструктора</a></header>
<main><nav><input id="search" type="search" placeholder="Найти урок" aria-label="Найти урок">__CARDS__</nav><article><h2 id="title"></h2><video id="video" controls preload="metadata" playsinline></video><div class="links"><a id="script">Сценарий урока</a><a id="srt">Субтитры SRT</a><a id="download" download>Сохранить MP4</a></div><div class="controls"><button id="prev">← Предыдущий</button><button id="next">Следующий →</button></div><p id="result"></p><p class="scope">__SCOPE__</p><p class="scope">Субтитры уже вшиты. Для чтения подробностей используйте паузу и полный экран.</p></article></main><footer>Локальный комплект. Для просмотра не требуется сервер или вход в аккаунт.</footer><script>
const lessons=__DATA__;let current=0;const video=document.querySelector('#video');function choose(i){current=Math.max(0,Math.min(lessons.length-1,i));let l=lessons[current];video.src=l.video;document.querySelector('#title').textContent=l.id+'. '+l.title;document.querySelector('#script').href=l.script;document.querySelector('#srt').href='subtitles/'+l.id+'.srt';document.querySelector('#download').href=l.video;document.querySelector('#result').textContent='Результат: '+l.result;document.querySelectorAll('.lesson').forEach(b=>b.classList.toggle('active',b.dataset.id===l.id));location.hash=l.id;try{localStorage.setItem('ave-course-last',l.id)}catch(e){}}
document.querySelectorAll('.lesson').forEach(b=>b.onclick=()=>choose(lessons.findIndex(l=>l.id===b.dataset.id)));document.querySelector('#next').onclick=()=>choose(current+1);document.querySelector('#prev').onclick=()=>choose(current-1);document.querySelector('#search').oninput=e=>{let q=e.target.value.toLowerCase();document.querySelectorAll('.lesson').forEach(b=>b.hidden=!b.textContent.toLowerCase().includes(q))};let id=location.hash.slice(1);if(!id)try{id=localStorage.getItem('ave-course-last')}catch(e){}choose(Math.max(0,lessons.findIndex(l=>l.id===id)));
</script></html>'''
    page=page.replace('__DURATION__',f'{seconds//3600} ч {(seconds%3600)//60} мин').replace('__CARDS__','\n'.join(cards)).replace('__SCOPE__',html.escape(scope)).replace('__DATA__',json.dumps(lessons,ensure_ascii=False))
    (OUT/'index.html').write_text(page,encoding='utf-8')
    report=dict(lessons=52,bonus=1,seconds=seconds,bytes=size,feature_rows=len(coverage),technical_checks='passed for all main videos',voice=False,scope=scope,full_live_functional_acceptance=False)
    dump(OUT/'qa/final-verification.json',report)
    (ROOT/'docs/video-course/STATUS.md').write_text(f'# Статус производства\n\n52 основных ролика и дополнительная запись H06_live сохранены в D:/AVE_ToolBox_3.0_VideoCourse.\n\nОсновной курс: {seconds//3600} ч {(seconds%3600)//60} мин {seconds%60} с. Все MP4 прошли техническую проверку.\n\n'+scope+'\n\nВсе 52 сценария находятся в SCREENPLAYS.md и scripts/. Карта покрытия отделяет готовое объяснение от индивидуальной практической приёмки. Последняя для всех внешних интеграций не заявляется.\n',encoding='utf-8')
    (ROOT/'docs/video-course/PROGRAMME.md').write_text('\n'.join(programme).replace('(videos/','(D:/AVE_ToolBox_3.0_VideoCourse/videos/'),encoding='utf-8')
    for p in (ROOT/'tools/video-course').glob('*.py'):shutil.copy2(p,OUT/'source'/p.name)
    for p in (ROOT/'tools/video-course').glob('*.java'):shutil.copy2(p,OUT/'source'/p.name)
    archive=OUT/'AVE_ToolBox_3.0_Полный_комплект.zip'
    with zipfile.ZipFile(archive,'w',compression=zipfile.ZIP_STORED,allowZip64=True) as z:
        for folder in ['videos','subtitles','scripts','materials']:
            for p in (OUT/folder).rglob('*'):
                if p.is_file():z.write(p,p.relative_to(OUT))
        for name in ['README.md','index.html','ПРОГРАММА_КУРСА.md','СЦЕНАРИИ_ВСЕХ_УРОКОВ.md','course.json','coverage.json','qa/final-verification.json']:z.write(OUT/name,name)
    print(json.dumps(report,ensure_ascii=False),flush=True)
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8');p=argparse.ArgumentParser();p.add_argument('--prepare',action='store_true');p.add_argument('--live',action='store_true');a=p.parse_args()
    if a.prepare:prepare()
    elif a.live:live()
    else:finish()

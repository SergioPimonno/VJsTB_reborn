import json,pathlib
r=pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse')
events=[json.loads(x) for x in (r/'raw/takes.jsonl').read_text(encoding='utf-8').splitlines()]
recording='A03-C03-signal-01'
meta=json.loads((r/'raw'/f'{recording}.json').read_text(encoding='utf-8'))
base=meta['utc_start_ms']
def start(i):return max(0,(events[i]['utc']-base)/1000-1.1)
indices=[244,246,248,250,252,254,256,258,260,262,264,266,268,270,272,274,276,278,280,282,284,286,288,290,292,294,296,298,300,303,305,307,309,311,313,315,317,319,321,323,325,327,329,331,333,335,337,339,341,343,345]
overrides={
244:'Сигнал → Расключение экрана. Проверяем проект, сцену и экран «Центральный».',
256:'Добавляем кабинет 1,2. Порядок звеньев задаём последовательностью кликов.',
258:'Следующий кабинет — 1,3. В этой сборке новые стрелки полностью появляются после сохранения.',
260:'Esc сохраняет цепочку: в списке появились порт 1, три кабинета и 110 592 пикселя.',
300:'В параметрах экрана видны 60 Гц и 8 бит. Оценка ёмкости порта зависит от заданного режима.',
309:'Задаём боковому экрану две колонки и две строки. Он использует тот же тип кабинета.',
}
segments=[{'recording':recording,'start':start(343)+1.5,'duration':7,
 'caption':'Подключим экран к двум портам, проверим режим и различим одинаковые номера выходов разных контроллеров.'}]
for n,i in enumerate(indices):
    s=start(i)
    next_s=start(indices[n+1]) if n+1<len(indices) else (meta['utc_end_ms']-base)/1000-1
    duration=round(min(9,max(1,next_s-s)),2)
    if i==300:
        next_s=start(303)
        duration=round(min(10,next_s-s),2)
    item={'recording':recording,'start':s,'duration':duration,
          'caption':overrides.get(i,events[i]['caption'])}
    segments.append(item)
plan={'id':'C03_Сигнал_контроллеры_и_порты','crops':{recording:[249,135,2022,1340]},'segments':segments}
out=pathlib.Path(__file__).with_name('C03-edit.json')
out.write_text(json.dumps(plan,ensure_ascii=False,indent=2),encoding='utf-8')
print(out)

import json, pathlib
r = pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse')
events = [json.loads(x) for x in (r/'raw/takes.jsonl').read_text(encoding='utf-8').splitlines()]
recording = 'A03-E01-canvases-01'
meta = json.loads((r/'raw'/f'{recording}.json').read_text(encoding='utf-8'))
base = meta['utc_start_ms']
def start(i): return max(0, (events[i]['utc']-base)/1000-1.1)
indices = list(range(395,471,2)) + [475,477,479,481,483,487,489,491,493,495]
overrides = {
    405: 'Маску можно перетаскивать мышью. Для привязки к краям удерживают Shift; здесь показываем свободное перемещение.',
    407: 'Для точного стыка используем числовые координаты в таблице. Двойной щелчок открывает редактирование X.',
    453: 'Новый экран появился в 0,0. Для стыковки задаём X = 1536 — ширину центрального экрана в пикселях.',
}
segments = [{'recording':recording,'start':start(493)+2,'duration':7,
             'crop':[0,0,2520,1464],
             'caption':'Создадим два канваса, исправим обрезку, состыкуем маски и проверим размер экспортированного PNG.'}]
for n,i in enumerate(indices):
    s = start(i)
    end = start(indices[n+1]) if n+1<len(indices) else (meta['utc_end_ms']-base)/1000-1
    duration = round(min(9,max(1,end-s)),2)
    if i==475: duration=12  # The folder dialog opens asynchronously.
    if i==483: duration=1.7  # Cut before Explorer appears outside the app rectangle.
    item = {'recording':recording,'start':s,'duration':duration,
            'caption':overrides.get(i,events[i]['caption'])}
    if i in [487,489]: item['crop']=[408,48,2112,1420]
    if i>=491: item['crop']=[0,0,2520,1464]
    segments.append(item)
plan={'id':'E01_Маска_экрана_и_общий_канвас','crops':{recording:[249,135,2022,1340]},'segments':segments}
out=pathlib.Path(__file__).with_name('E01-edit.json')
out.write_text(json.dumps(plan,ensure_ascii=False,indent=2),encoding='utf-8')
print(out)

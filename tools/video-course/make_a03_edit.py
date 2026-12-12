import json,pathlib
r=pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse')
events=[json.loads(x) for x in (r/'raw/takes.jsonl').read_text(encoding='utf-8').splitlines()]
records=['A02-first-screen-01','A03-C01-power-01','A03-C05-auto-power-01','A03-C03-signal-01','A03-C05-finish-wiring-01','A03-E01-canvases-01','A03-G01-output-01']
metas={n:json.loads((r/'raw'/f'{n}.json').read_text(encoding='utf-8')) for n in records}
segments=[]
def add(rec,i,d=7,caption=None,stage=0,crop=None,offset=-1.1):
    n=records[rec];meta=metas[n]
    s=max(0,(events[i]['utc']-meta['utc_start_ms'])/1000+offset)
    available=(meta['utc_end_ms']-meta['utc_start_ms'])/1000-s-0.5
    item={'recording':n,'start':s,'duration':min(d,available),'caption':caption or events[i]['caption'],'stage':stage}
    if crop:item['crop']=crop
    segments.append(item)
add(6,536,8,'Пройдём путь от геометрии экрана до проверенных файлов: питание, сигнал, маски и документация.',4,[0,60,2180,1524],2)
for i in [163,165,167]:add(0,i,7,stage=0)
add(0,169,8,stage=0)
for i in [170,172,174,180,182,184,186]:add(1,i,5,stage=1)
add(1,210,7,'Аналогично создаём цепочки L2 и L3. Подробные ручные операции разобраны в уроке C01.',1)
add(1,220,7,stage=1)
for i in [223,225,227,231,233,237,239,241,243]:add(2,i,6,stage=1)
for i in [244,246,248,250,252,254,260,262,274,276,294]:add(3,i,6,stage=2)
add(3,317,8,'Добавим боковой экран 2 × 2. Теперь в сцене 36 кабинетов; список контроллеров общий для обоих экранов.',2)
for i in [325,327,329,333,335,337]:add(3,i,6,stage=2)
for i in [347,349,351,353,355,357]:add(4,i,5,stage=2)
add(4,365,7,'При необходимости меняем направление. Здесь последний ряд подключён справа налево к C1P4.',2)
add(4,367,7,stage=2)
for i in [373,375,381,387,393]:add(4,i,6,stage=1)
for i in [395,399,401,403,419]:add(5,i,7,stage=3)
add(5,457,8,'В уроке E01 собрали второй канвас с обоими экранами. Раскладка в пикселях независима от положения в прериге.',3)
for i in [469,475,477,479]:add(5,i,9 if i==475 else 6,stage=4)
add(6,497,7,stage=4)
add(6,499,7,stage=4)
add(6,521,8,stage=4)
add(6,523,10,stage=4)
add(6,525,8,stage=4)
add(6,530,7,stage=4,crop=[408,48,2112,1420])
add(6,532,8,stage=4,crop=[408,48,2112,1420])
add(6,536,10,stage=4,crop=[0,60,2180,1524])
add(6,538,9,stage=4,crop=[0,60,2180,1524])
# Genuine footage after the PDF opened. Native window binding failed, but the
# continuous recording visibly contains the exported document and its four rows.
n=records[6];m=metas[n];end=(m['utc_end_ms']-m['utc_start_ms'])/1000
segments.append({'recording':n,'start':end-24,'duration':10,'crop':[213,540,2106,1000],'stage':4,
 'caption':'В PDF видны все четыре ряда: C1P1–C1P3 идут слева направо, C1P4 — справа налево.'})
add(5,493,9,'В готовом PNG сверяем размер 3072 × 1080, подписи и положение экранов.',4,[0,0,2520,1464],2)
add(5,495,9,'Практика: повторите цикл на экране 4 × 3. Откройте схемы, маску и XLSX и сравните их с исходной сценой.',4,[0,0,2520,1464])
plan={'id':'A03_Полный_цикл_от_экрана_до_документов','route':['Геометрия','Питание','Сигнал','Маски','Файлы'],
      'crops':{n:[249,135,2022,1340] for n in records},'segments':segments}
p=pathlib.Path(__file__).with_name('A03-edit.json');p.write_text(json.dumps(plan,ensure_ascii=False,indent=2),encoding='utf-8');print(p)

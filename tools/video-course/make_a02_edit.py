import json,pathlib
r=pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse')
events=[json.loads(x) for x in (r/'raw/takes.jsonl').read_text(encoding='utf-8').splitlines()]
recording='A02-first-screen-01'
segments=[{'recording':recording,'event':169,'duration':8,'caption':'В этом уроке создадим проект, сцену и экран 8 × 4. Получим 32 кабинета и проверим расчёты.'}]
for i in range(131,169,2):
    item={'recording':recording,'event':i,'duration':9}
    if i==131:item['start']=1
    if i==157:item['duration']=12
    if i==165:item['duration']=14
    segments.append(item)
segments.append({'recording':recording,'event':169,'duration':10})
segments.append({'recording':recording,'event':169,'start':(events[169]['utc']-json.loads((r/'raw'/f'{recording}.json').read_text())['utc_start_ms'])/1000+10,'duration':8,'caption':'Практика: создайте второй экран 4 × 3. Проверьте 12 кабинетов, 2000 × 1500 мм и 768 × 576 пикселей.'})
plan={'id':'A02_Первый_проект_и_экран','crops':{recording:[249,135,2022,1340]},'segments':segments}
out=pathlib.Path(__file__).with_name('A02-edit.json');out.write_text(json.dumps(plan,ensure_ascii=False,indent=2),encoding='utf-8')
print(out)

import json,pathlib
r=pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse')
recording='A03-C01-power-01'
segments=[{'recording':recording,'event':222,'duration':7,'caption':'Научимся строить силовые цепочки L1, L2 и L3, исправлять звенья и продолжать сохранённое подключение.'}]
segments.append({'recording':recording,'start':1,'duration':10,'caption':'Питание → Расключение экрана. Проверяем проект, сцену и экран «Центральный».'})
for i in range(172,222,2):
    item={'recording':recording,'event':i,'duration':8}
    if i==176:
        item['caption']='Быстрая протяжка здесь пропустила промежуточные кабинеты. Проверяем стрелки и исправляем порядок.'
        item['duration']=10
    segments.append(item)
segments.append({'recording':recording,'event':222,'duration':11})
plan={'id':'C01_Ручные_цепочки_питания','crops':{recording:[249,135,2022,1340]},'segments':segments}
out=pathlib.Path(__file__).with_name('C01-edit.json');out.write_text(json.dumps(plan,ensure_ascii=False,indent=2),encoding='utf-8')
print(out)

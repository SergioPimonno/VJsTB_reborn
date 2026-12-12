"""Assemble shooting scripts for the author and the course production pipeline."""
import hashlib, json, pathlib, shutil, sys, zipfile
from curriculum import COURSE
from screenplays_data import SCRIPTS
from package_course import SOURCES

ROOT=pathlib.Path(__file__).resolve().parents[2]
DOC=ROOT/'docs/video-course'
OUT=pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse')
DATE='2026-11-29'
INSTALL_SOURCES=['installer/ave_toolbox.iss','installer/toolbox-selector.iss',
                 'core/src/main/java/com/vjstb/ledscheme/AppPaths.java',
                 'core/src/main/java/com/vjstb/ledscheme/ProductIdentity.java']

INTRO='''# Сценарии видеокурса AVE_ToolBox 3.0

Редакция 29 ноября 2026 года. **53 урока, 9 разделов.** Инженерная рабочая станция
AVE. Первый урок A00 посвящён установке в разных конфигурациях, включая выбор AVM.
Курс по работе в AVM для менеджера готовится отдельно.

Это рабочие сценарии для самостоятельной записи и последующего монтажа. Сначала
завершён весь комплект сценариев, затем продолжается производство видео — по
уточнённому порядку пользователя. Видео без голоса, с русскими субтитрами.

## Как пользоваться

Каждый урок содержит результат, подготовку, исходные данные, последовательность
кадров, дословные субтитры, видимый результат шага, объясняющую графику, типичную
ошибку и самостоятельное задание. Новый комплект требует реальной записи действий
в программе. Прежний монтаж кадров не считается выполненной съёмкой. В кадре
оставляйте приложение, указатель и текст из строки «Субтитр».

Ориентир для одного рабочего кадра — 20–40 секунд вместе с действием и проверкой.
На чтение каждой фразы оставляйте не меньше 6–8 секунд; длинную фразу разделите на
два последовательных титра. У субтитра не больше двух строк. Сначала покажите
целевой элемент, затем действие, затем результат. Перед переходом задержитесь на
результате на 2–3 секунды. Точные таймкоды выставляются по фактически снятому видео.

Первые 10–15 секунд: показать результат урока и назвать задачу. Затем пройти
кадры по порядку. В конце оставить самостоятельное задание и наблюдаемый критерий
проверки. При длинной операции допускается монтажная склейка с подписью ожидания;
нельзя убирать сообщение об ошибке так, будто действие завершилось успешно.

## Общие исходные данные

- Проект «Учебный концерт», сцена «Главная сцена».
- Учебный кабинет: 500 × 500 мм, 192 × 192 px, 140 Вт, 7,5 кг.
- Центральный экран: 8 колонок × 4 ряда = 32 кабинета; 4000 × 2000 мм;
  1536 × 768 px; по этим учебным значениям 4480 Вт и 240 кг.
- Боковой экран: 4 × 3 = 12 кабинетов; 2000 × 1500 мм; 768 × 576 px.
- Характеристики вымышлены для обучения. Не подписывать их именем реальной модели.
- Для каждого урока используйте копию исходного учебного проекта, чтобы ошибка
  одного дубля не изменила все следующие. После съёмки сохраните проверенный результат.

## Подготовка записи

Классический облик и русский язык — основа первых уроков. Изменение облика само
становится предметом H05–H06. Рабочее окно держите одинакового размера; в монтаже
используйте крупные планы полей, текста предупреждений и результатов. Указатель
должен быть виден. Не двигайте мышью, пока зритель читает важный титр.

Записывайте само действие: открытие окна, ввод, протяжку, результат. Статичные
кадры подходят для увеличения и объяснения, но не заменяют жесты, управление
камерой и движение таймлайна. Анимированные схемы отделяйте от реального интерфейса.
Токены, вход в аккаунт и личные пути вырезайте из записи; используйте учебные данные.

Для повторного дубля сверяйте: проект → сцена → экран/лист → режим → выбранный
порт/фаза → исходное состояние. Назовите файлы, например `C01_03_take02.mp4`.
Отдельно сохраните кадр результата и список отклонений от сценария.

## Что проверено и что ещё требует репетиции

Названия и поведение сверялись с текущими исходниками, строками интерфейса и
проектной документацией. Практический проход всех 53 уроков ещё не выполнен.
Сценарий является готовым текстом для записи, а не подтверждением живой проверки
каждой операции. Внешние программы, облачная тестовая команда и реальные сетевые
проверки требуют соответствующего учебного окружения; условные кадры отмечены
прямо в сценариях и не должны выдаваться за состоявшуюся демонстрацию.

29 ноября пользователь остановил запись из-за устаревшей сборки. Перед продолжением
используйте сведения агента «План исправлений релиза» в
CURRENT_BUILD_HANDOFF_2026-11-29.md и сверяйте точный EXE, его cfg, активный JAR и
отпечаток установщика. Один номер «3.0» не гарантирует одинаковый набор поздних правок.
Перед съёмкой каждый сценарий повторно сопоставляется с выбранной сборкой.
Импорт NovaLCT .scr скрыт из меню и не включён как доступная практическая операция.

## Навигация

'''

def lesson_text(lesson,script,level=1):
    h='#'*level;ident=lesson['id'];n=len(script['shots'])
    result=[f'{h} {ident}. {lesson["title"]}','',
        f'**Результат урока:** {lesson["result"]}.','',
        f'**До урока:** {script["before"]}','',
        f'**Подготовить:** {script["setup"]}','',
        (f'**Ориентир записи:** {n} рабочих эпизодов, 12–18 минут после сокращения ожидания загрузки и установки. Это план, не готовые таймкоды.' if ident=='A00' else f'**Ориентир записи:** {n} рабочих кадров, примерно {max(4,n*20//60)}–{(n*40+40)//60+1} минут с проверками. Это план, не готовые таймкоды.'),'',
        '**Начало:** покажите готовый результат и назовите задачу урока. Затем вернитесь к исходному состоянию.','',
        f'{h}# Последовательность записи','']
    for i,shot in enumerate(script['shots'],1):
        result += [f'{h}## Кадр {i:02}','',
            f'**В программе:** {shot["action"]}','',
            f'**Остановиться на результате:** {shot["result"]}','',
            f'**Субтитр:** «{shot["caption"]}»','']
    result += [f'{h}# Поясняющая графика','',script['graphic'],'',
        'Сначала покажите схему целиком, затем выделяйте текущий элемент. Возвращайтесь к тому же объекту в приложении, чтобы связать объяснение с действием.','',
        f'{h}# Ошибка, которую нужно объяснить','',script['mistake'],'',
        f'{h}# Практика и проверка','',script['practice'],'',
        '**Перед сдачей ролика:** каждый результат из кадров виден; титры читаются; '
        'важные предупреждения сохранены; нет чужих данных; конечный проект и файлы открываются.','',
        f'{h}# Покрытие и источники','', '; '.join(lesson['coverage'])+'.','']
    for source in (INSTALL_SOURCES if ident=='A00' else SOURCES[ident[0]]):
        result.append(f'- `{source}`')
    if script.get('recording_notes'):
        result += ['',f'{h}# Уточнения по подтверждённой сборке','',script['recording_notes'],'']
    result += ['','Проверка перед записью: [ ] пройдено на выбранной сборке; [ ] снято; [ ] проверен монтаж.','']
    return '\n'.join(result)

def main():
    desired={l['id'] for l in COURSE['lessons']}
    assert set(SCRIPTS)==desired,(desired-set(SCRIPTS),set(SCRIPTS)-desired)
    assert all(6<=len(s['shots'])<=12 for s in SCRIPTS.values())
    assert all(len(x['caption'])<=170 and x['action'] and x['result'] for s in SCRIPTS.values() for x in s['shots'])
    source_missing=[p for p in [*(p for paths in SOURCES.values() for p in paths),*INSTALL_SOURCES] if not (ROOT/p).exists()]
    assert not source_missing,source_missing
    folder=DOC/'scripts';folder.mkdir(parents=True,exist_ok=True)
    package=OUT/'scripts';package.mkdir(parents=True,exist_ok=True)
    (OUT/'qa').mkdir(parents=True,exist_ok=True)
    nav=[];book=[INTRO];index=['# Сценарии для записи','',
        f'{len(COURSE["lessons"])} готовых текста сценариев. Практическая репетиция и съёмка отмечаются отдельно.','',
        '[Общий сборник](../SCREENPLAYS.md)','']
    for mod in COURSE['modules']:
        nav += [f'**{mod["id"]}. {mod["title"]}**','']
        index += [f'## {mod["id"]}. {mod["title"]}','']
        for lesson in [l for l in COURSE['lessons'] if l['module']==mod['id']]:
            ident=lesson['id'];script=SCRIPTS[ident];content=lesson_text(lesson,script)
            (folder/f'{ident}.md').write_text(content,encoding='utf-8')
            (package/f'{ident}.md').write_text(content,encoding='utf-8')
            nav.append(f'- [{ident}. {lesson["title"]}](scripts/{ident}.md)')
            index.append(f'- [{ident}. {lesson["title"]}]({ident}.md)')
        nav.append('');index.append('')
    book += ['\n'.join(nav)]
    for lesson in COURSE['lessons']:book += ['---\n',lesson_text(lesson,SCRIPTS[lesson['id']],2)]
    text='\n'.join(book)
    text=text.replace('(../CURRENT_BUILD_HANDOFF_2026-11-29.md)','(CURRENT_BUILD_HANDOFF_2026-11-29.md)')
    (DOC/'SCREENPLAYS.md').write_text(text,encoding='utf-8')
    (OUT/'СЦЕНАРИИ_ВСЕХ_УРОКОВ.md').write_text(text,encoding='utf-8')
    (folder/'README.md').write_text('\n'.join(index),encoding='utf-8')
    (package/'README.md').write_text('\n'.join(index).replace('../SCREENPLAYS.md','../СЦЕНАРИИ_ВСЕХ_УРОКОВ.md'),encoding='utf-8')
    full={l['id']:{**l,**SCRIPTS[l['id']],'script_status':'written-recheck-selected-build','live_rehearsal':'pending'} for l in COURSE['lessons']}
    (OUT/'screenplays.json').write_text(json.dumps(full,ensure_ascii=False,indent=2),encoding='utf-8')
    matrix=[{'lesson':l['id'],'feature':feature,'script':'written-recheck-selected-build',
             'script_file':f'scripts/{l["id"]}.md','live_recording':'pending'}
            for l in COURSE['lessons'] for feature in l['coverage']]
    (OUT/'coverage.json').write_text(json.dumps(matrix,ensure_ascii=False,indent=2),encoding='utf-8')
    check={'date':DATE,'scripts':len(full),'shots':sum(len(s['shots']) for s in SCRIPTS.values()),
        'missing_scripts':[],'source_files_exist':True,'captions_max_chars':max(len(x['caption']) for s in SCRIPTS.values() for x in s['shots']),
        'book_chars':len(text),'script_sha256':hashlib.sha256(text.encode()).hexdigest(),
        'voice':False,'full_live_rehearsal':False,'next':'Verify the agent-confirmed build and rehearse before real desktop recording.'}
    (OUT/'qa/scripts-verification.json').write_text(json.dumps(check,ensure_ascii=False,indent=2),encoding='utf-8')
    handoff=DOC/'CURRENT_BUILD_HANDOFF_2026-11-29.md'
    if handoff.exists():shutil.copy2(handoff,OUT/handoff.name)
    zip_path=OUT/f'AVE_3.0_Сценарии_{len(full)}_уроков.zip'
    with zipfile.ZipFile(zip_path,'w',zipfile.ZIP_DEFLATED) as z:
        z.write(OUT/'СЦЕНАРИИ_ВСЕХ_УРОКОВ.md','СЦЕНАРИИ_ВСЕХ_УРОКОВ.md')
        for p in sorted(package.glob('*.md')):z.write(p,'scripts/'+p.name)
        z.write(OUT/'screenplays.json','screenplays.json')
        z.write(OUT/'qa/scripts-verification.json','scripts-verification.json')
        if handoff.exists():z.write(handoff,handoff.name)
    print(json.dumps(check,ensure_ascii=False))

if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8');main()

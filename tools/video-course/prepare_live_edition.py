"""Freeze the verified distribution and update the real-recording course catalogue.

Does not launch an app, run an installer, or change any installed copy/user data.
The release agent's handoff remains the authority for selection.
"""
import hashlib, json, pathlib, shutil, zipfile
from curriculum import COURSE

ROOT=pathlib.Path(__file__).resolve().parents[2]
OUT=pathlib.Path('D:/AVE_ToolBox_3.0_LiveCourse')
DIST=ROOT/'dist/Toolbox_Current'
DOC=ROOT/'docs/video-course'

def digest(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f,'sha256').hexdigest()

def main():
    evidence=json.loads((ROOT/'outputs/theme-backup-20261129/verification.json').read_text(encoding='utf-8-sig'))
    frozen=OUT/'source/builds/20261129-theme-backup'
    frozen.mkdir(parents=True,exist_ok=True)
    records=[]
    for product in ('AVE_ToolBox','AVM_Toolbox'):
        original=DIST/product
        cfg=original/'app'/f'{product}.cfg'
        content=cfg.read_text(encoding='utf-8-sig')
        jar_name=next(line.split('\\')[-1] for line in content.splitlines() if line.startswith('app.classpath='))
        jar=original/'app'/jar_name
        assert digest(jar)==evidence['jarSha256'],f'Changed source JAR: {jar}'
        target=frozen/product
        target.mkdir(exist_ok=True)
        shutil.copy2(original/f'{product}.exe',target/f'{product}.exe')
        shutil.copytree(original/'app',target/'app',dirs_exist_ok=True)
        shutil.copytree(original/'runtime',target/'runtime',dirs_exist_ok=True)
        # This marker isolates future course launches; it does not copy user data.
        (target/'portable.flag').write_text('',encoding='utf-8')
        assert digest(target/'app'/jar_name)==evidence['jarSha256']
        records.append({'product':product,'version':'3.0','build':'20261129-theme-backup',
            'source_exe':str(original/f'{product}.exe'),'source_cfg':str(cfg),
            'active_jar':str(jar),'jar_sha256':digest(jar),
            'frozen_exe':str(target/f'{product}.exe'),'frozen_data':str(target/'data'),
            'launched':False,'isolation':'portable.flag in course copy only'})
    installs=[]
    dest=frozen/'installers';dest.mkdir(exist_ok=True)
    for source,expected in evidence['installers'].items():
        source=pathlib.Path(source)
        assert digest(source)==expected,f'Changed installer: {source}'
        copied=dest/source.name;shutil.copy2(source,copied)
        assert digest(copied)==expected
        installs.append({'source':str(source),'course_copy':str(copied),'sha256':expected})
    manifest={'verified_on':'2026-11-29','source':'outputs/theme-backup-20261129/verification.json',
              'products':records,'installers':installs,'recording_status':'stopped-user-request-build-confirmed',
              'release_agent_handoff':'CURRENT_BUILD_HANDOFF_2026-11-29.md',
              'warning':'Old course JAR and custom CourseLiveSession are not the selected recording application.'}
    (OUT/'qa/selected-build.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf-8')
    for filename in ('README.txt','SHA256.txt'):
        if (DIST/filename).exists():shutil.copy2(DIST/filename,frozen/filename)
    programme=['# AVE_ToolBox 3.0 — программа 53 практических видеоуроков','',
       'Редакция 29.11.2026. Запись на прежней сборке остановлена по указанию пользователя.',
       'Новый комплект: реальные действия в актуальном приложении, русские субтитры, без голоса.',
       'Сценарии готовы; наличие сценария не означает, что урок уже снят.','',
       'A00 добавлен перед знакомством с программой. Работа в AVM остаётся отдельным курсом; здесь показывается выбор и установка продукта.','']
    for module in COURSE['modules']:
        programme += [f'## {module["id"]}. {module["title"]}','']
        for lesson in COURSE['lessons']:
            if lesson['module']==module['id']:
                programme.append(f'- [{lesson["id"]}. {lesson["title"]}](scripts/{lesson["id"]}.md) — сценарий; практическая запись ожидается.')
        programme.append('')
    programme += ['## Предыдущая редакция','',
       '52 смонтированных видеоразбора и браузерная запись H06_live находятся в D:/AVE_ToolBox_3.0_VideoCourse.',
       'Их длительность и техническая проверка относятся только к предыдущему комплекту. Они не подтверждают выполнение новой практической записи.','']
    text='\n'.join(programme)
    (DOC/'PROGRAMME.md').write_text(text,encoding='utf-8')
    (OUT/'PROGRAMME.md').write_text(text,encoding='utf-8')
    (OUT/'course.json').write_text(json.dumps(COURSE,ensure_ascii=False,indent=2),encoding='utf-8')
    with zipfile.ZipFile(OUT/'AVE_3.0_Сценарии_53_уроков.zip') as archive:
        assert archive.testzip() is None
        assert 'scripts/A00.md' in archive.namelist()
    print(json.dumps({'scripts':len(COURSE['lessons']),'products_verified':len(records),
                      'installers_verified':len(installs),'zip':'passed'},ensure_ascii=False))

if __name__=='__main__':main()

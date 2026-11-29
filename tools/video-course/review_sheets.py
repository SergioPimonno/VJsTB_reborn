import json,pathlib,sys,math
ROOT=pathlib.Path(__file__).resolve().parents[2];OUT=pathlib.Path('D:/AVE_ToolBox_3.0_VideoCourse')
sys.path.insert(0,str(ROOT/'outputs/video-course-3.0-20261128/source/python-libs'))
from PIL import Image,ImageDraw,ImageFont
from curriculum import COURSE
for mod in COURSE['modules']:
    lessons=[l for l in COURSE['lessons'] if l['module']==mod['id']]
    canvas=Image.new('RGB',(1536,len(lessons)*320),'#101923');d=ImageDraw.Draw(canvas)
    for row,l in enumerate(lessons):
        timeline=json.loads((OUT/'source/montage'/l['id']/'timeline.json').read_text(encoding='utf-8'));shots=[s for s in timeline if s['kind']=='step']
        for col,n in enumerate([0,len(shots)//2,len(shots)-1]):
            im=Image.open(shots[n]['preview']);im.thumbnail((512,288));canvas.paste(im,(col*512,row*320))
        d.text((12,row*320+291),l['id']+' — '+l['title'],font=ImageFont.truetype('C:/Windows/Fonts/segoeui.ttf',20),fill='white')
    canvas.save(OUT/'qa'/f'module-{mod["id"]}.jpg',quality=92)
print('9 review sheets created')

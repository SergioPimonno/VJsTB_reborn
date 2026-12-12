"""Export actual isolated demo files and retain credential-free API examples."""
import json,pathlib,urllib.request,shutil,sys
OUT=pathlib.Path('D:/AVE_ToolBox_3.0_VideoCourse');sys.stdout.reconfigure(encoding='utf-8')
c=json.loads((OUT/'source/api-demo/connection.json').read_text())
apiout=OUT/'materials/API';apiout.mkdir(parents=True,exist_ok=True)
def request(op,params=None,get=False):
    url=c['base']+(op if get else 'ops/'+op)
    body=None if get else json.dumps({'params':params or {}}).encode()
    req=urllib.request.Request(url,data=body,headers={'Authorization':'Bearer '+c['token'],'Content-Type':'application/json'})
    with urllib.request.urlopen(req,timeout=120) as r:data=json.load(r)
    (apiout/(op.replace('.','-')+'.json')).write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf-8')
    return data
cap=request('capabilities',get=True);projects=request('project.list');state=request('model.state');request('scene.get')
pid=projects['result'][0]['id']
for name,params in [('export.project.json',{'projectId':pid}),('export.library.json',{}),('export.library.xlsxTemplate',{})]:
    try:r=request(name,params);print(name,'OK',flush=True)
    except Exception as e:print(name,type(e).__name__,str(e),flush=True)
for file in (OUT/'source/api-demo/exports').rglob('*'):
    if file.is_file():shutil.copy2(file,OUT/'materials'/file.name)
print('materials',sorted(x.name for x in (OUT/'materials').iterdir()),flush=True)

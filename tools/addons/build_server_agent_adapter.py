"""Package the private TLS adapter. Never copies or launches the native agent."""
import argparse
import json
from pathlib import Path
import zipfile
from build_device_engine import ROOT, encoded, sha, check_jar

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--output',type=Path,required=True)
p.add_argument('--host-label',default='3.0')
a=p.parse_args()
a.output.mkdir(parents=True,exist_ok=True)
if any(a.output.iterdir()): raise FileExistsError('Use a fresh output directory')
module=ROOT/'addons/device-engine-server-agent'
jar=module/'target/server-agent-adapter.jar'
provider='com.vjstb.ledscheme.serveragent.ServerAgentProvider'
check_jar(jar,provider.replace('.','/')+'.class',['com/vjstb/ledscheme/addon/','com/vjstb/ledscheme/deviceengine/','com/fasterxml/','org/junit/'])
host=ROOT/'testbuild/device-engine/led-scheme-test.jar'
check_jar(host,'com/vjstb/ledscheme/addon/AddonHost.class',['com/vjstb/ledscheme/serveragent/'])
descriptor={'schemaVersion':1,'id':'ave-server-agent','version':'0.0.0','kind':'adapter',
 'host':{'addonApi':{'minInclusive':1,'maxExclusive':2},'javaRelease':21,'requiredCapabilities':['packages.v1'],
         'applicationLabels':[a.host_label],'products':['ave','custom']},
 'platforms':[{'os':'any','arch':'any'}],
 'entry':{'interface':'device-adapter-v1','className':provider,'jar':jar.name,'classpath':[],'uiEntry':False},
 'dependencies':[{'id':'device-engine','range':{'minInclusive':'0.0.0','maxExclusive':'0.0.1'},'optional':False}],
 'conflicts':[],'permissions':['network.read']}
files={'package.json':encoded(descriptor),jar.name:jar.read_bytes(),'README.md':(module/'README.md').read_bytes(),
       'LICENSE.txt':(ROOT/'addons/device-engine/LOCAL_USE.txt').read_bytes()}
inventory=[{'path':n,'bytes':len(b),'sha256':sha(b)} for n,b in files.items()]
archive=a.output/'ave-server-agent-0.0.0-any-any.zip'
with zipfile.ZipFile(archive,'w',compression=zipfile.ZIP_DEFLATED) as z:
    for name,data in files.items():
        info=zipfile.ZipInfo(name,(2026,12,4,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED;z.writestr(info,data)
asset={'schemaVersion':1,'packageId':'ave-server-agent','version':'0.0.0','platform':{'os':'any','arch':'any'},
       'archive':{'file':archive.name,'sha256':sha(archive.read_bytes()),'downloadBytes':archive.stat().st_size,
                  'unpackedBytes':sum(map(len,files.values())),'urls':[]},'inventory':inventory,
       'licenses':[{'name':'Project-owned local R&D','path':'LICENSE.txt','redistribution':'verified'}]}
(a.output/'ave-server-agent.asset.json').write_bytes(encoded(asset))
report={'hostBytes':host.stat().st_size,'hostSha256':sha(host.read_bytes()),'baseJarDeltaBytes':0,
        'engineSha256':sha((ROOT/'addons/device-engine/target/device-engine.jar').read_bytes()),
        'archive':asset['archive'],'inventory':inventory,'localDevelopmentOnly':True}
(a.output/'measurements.json').write_bytes(encoded(report))
print(json.dumps(report))

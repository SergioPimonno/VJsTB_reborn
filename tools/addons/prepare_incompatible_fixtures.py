"""Prepare private package-test fixtures with valid hashes but an unavailable host capability."""
import argparse
import json
from pathlib import Path
import zipfile
from build_device_engine import encoded, sha

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--assets',type=Path,required=True,help='JSON list of real asset paths')
p.add_argument('--output',type=Path,required=True)
a=p.parse_args();a.output.mkdir(parents=True,exist_ok=False)
for path in json.loads(a.assets.read_text('utf-8')):
    source=Path(path);asset=json.loads(source.read_text('utf-8'))
    with zipfile.ZipFile(source.parent/asset['archive']['file']) as z:files={n:z.read(n) for n in z.namelist() if not n.endswith('/')}
    descriptor=json.loads(files['package.json']);descriptor['host']['requiredCapabilities'].append('matrix-unavailable-capability.v999')
    files['package.json']=encoded(descriptor)
    target=a.output/asset['archive']['file']
    with zipfile.ZipFile(target,'w',compression=zipfile.ZIP_DEFLATED) as z:
        for name,data in files.items():z.writestr(name,data)
    asset['archive'].update(sha256=sha(target.read_bytes()),downloadBytes=target.stat().st_size,unpackedBytes=sum(map(len,files.values())))
    asset['inventory']=[dict(path=name,bytes=len(data),sha256=sha(data)) for name,data in files.items()]
    (a.output/source.name).write_bytes(encoded(asset))
print(json.dumps({'fixtures':len(list(a.output.glob('*.asset.json'))),'capability':'matrix-unavailable-capability.v999'}))

"""Run the Device Engine modules' local test suites, retaining compact per-module evidence."""
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import json
import os
import re
from pathlib import Path
import subprocess
import time
import xml.etree.ElementTree as ET
from build_device_engine import ROOT, encoded

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--output',type=Path,required=True)
p.add_argument('--maven',type=Path,required=True)
p.add_argument('--java-home',type=Path,required=True)
p.add_argument('--workers',type=int,choices=[1,2,3],default=2)
a=p.parse_args();a.output.mkdir(parents=True,exist_ok=False)
modules=sorted(f.parent for f in (ROOT/'addons').glob('device-engine*/pom.xml'))
env=dict(os.environ,JAVA_HOME=str(a.java_home))
def run(module):
    began=time.monotonic();log=a.output/(module.name+'.log')
    # test preserves already packaged immutable artifacts; no install, native launch or publishing.
    with log.open('wb') as stream:
        result=subprocess.run([str(a.maven),'-B','-ntp','-DargLine=-Djava.awt.headless=true','test'],cwd=module,env=env,stdout=stream,stderr=subprocess.STDOUT)
    totals={k:0 for k in ['tests','failures','errors','skipped']}
    reports=list((module/'target/surefire-reports').glob('TEST-*.xml'))
    for report in reports:
        suite=ET.parse(report).getroot()
        for key in totals: totals[key]+=int(suite.attrib.get(key,0))
    summaries=re.findall(r'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)\s*\n',log.read_text('utf-8',errors='replace'))
    current=list(map(int,summaries[-1])) if summaries else [0]*4
    if current!=list(totals.values()):raise RuntimeError('Stale/missing Surefire reports: '+module.name)
    data={'module':module.name,'exitCode':result.returncode,'seconds':round(time.monotonic()-began,3),'log':str(log.resolve()),**totals}
    print(json.dumps(data),flush=True);return data
results=[]
with ThreadPoolExecutor(max_workers=a.workers) as pool:
    for future in as_completed([pool.submit(run,m) for m in modules]):results.append(future.result())
report={'suites':sorted(results,key=lambda r:r['module']),'totals':{k:sum(r[k] for r in results) for k in ['tests','failures','errors','skipped']},'failedModules':[r['module'] for r in results if r['exitCode']]}
(a.output/'verification.json').write_bytes(encoded(report))
raise SystemExit(bool(report['failedModules']))

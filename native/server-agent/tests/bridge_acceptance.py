"""Run the Java adapter against only an owned, hidden native loopback agent."""
import argparse
import json
from pathlib import Path
import queue
import subprocess
import threading

p=argparse.ArgumentParser()
p.add_argument('--exe',type=Path,required=True)
p.add_argument('--java',type=Path,required=True)
p.add_argument('--classpath',required=True)
p.add_argument('--identity',type=Path,required=True)
p.add_argument('--output',type=Path,required=True)
p.add_argument('--probe-class',default='com.vjstb.ledscheme.serveragent.ServerAgentBridgeProbe')
p.add_argument('--probe-args',nargs='*',default=[])
args=p.parse_args()
name='bridge-acceptance'
exe=str(args.exe.resolve())
process=subprocess.Popen([exe,'--serve','--id',name,'--listen','127.0.0.1','--port','0','--allow','127.0.0.1',
                          '--identity',str(args.identity.resolve()),'--pid','self','--drive','C','--interfaces','--displays','--gpu','--events'],
                         stdout=subprocess.PIPE,stderr=subprocess.PIPE,creationflags=subprocess.CREATE_NO_WINDOW)
answer=queue.Queue()
threading.Thread(target=lambda:answer.put(process.stdout.readline()),daemon=True).start()
try:
    line=answer.get(timeout=8)
    if not line: raise RuntimeError(process.stderr.read().decode(errors='replace'))
    port=json.loads(line)['port']
    result=subprocess.run([str(args.java),'-Djava.awt.headless=true','-cp',args.classpath,
                           args.probe_class,str(port),str(args.identity.resolve()),str(args.output),name,*args.probe_args],
                          creationflags=subprocess.CREATE_NO_WINDOW,capture_output=True,timeout=45)
    print(result.stdout.decode(errors='replace'))
    if result.returncode:
        print(result.stderr.decode(errors='replace'))
        raise RuntimeError('Java bridge probe failed')
finally:
    if process.poll() is None:
        stop=subprocess.run([exe,'--stop','--id',name],capture_output=True,creationflags=subprocess.CREATE_NO_WINDOW,timeout=5)
        try: process.wait(timeout=6)
        except subprocess.TimeoutExpired:
            process.kill() # Only the owned ave_tb fixture child.
            process.wait(timeout=5)
            raise

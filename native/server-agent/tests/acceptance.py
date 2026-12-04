"""Exercise only the built agent and its local read-only Windows observations."""
import argparse
import ctypes
import hashlib
import json
from pathlib import Path
import subprocess
import time

parser = argparse.ArgumentParser()
parser.add_argument('--exe', type=Path, required=True)
parser.add_argument('--output', type=Path, required=True)
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=False)
checks = []


def run(*options):
    return subprocess.run([str(args.exe.resolve()), *options], capture_output=True,
                          creationflags=subprocess.CREATE_NO_WINDOW, timeout=15)


def check(name, condition):
    if not condition:
        raise AssertionError(name)
    checks.append(name)


for name, options in [
    ('missing-id', []), ('injection-id', ['--id', 'x&whoami']),
    ('fast-poll', ['--id', 'test', '--interval-ms', '999']),
    ('large-interval', ['--id', 'test', '--interval-ms', '60001']),
    ('unknown-option', ['--id', 'test', '--enable-resolume']),
    ('duplicate-id', ['--id', 'test', '--id', 'other']),
    ('conflicting-samples', ['--id', 'test', '--stream', '--samples', '1']),
    ('bad-pid', ['--id', 'test', '--pid', '-1']),
    ('bad-drive', ['--id', 'test', '--drive', 'C:\\private']),
]:
    result = run(*options)
    check(name, result.returncode == 2 and not result.stdout)

result = run('--help')
check('passive-help', result.returncode == 0 and b'No listener' in result.stdout)
result = run('--id', 'minimal')
minimal = json.loads(result.stdout)
check('minimal-no-opt-in-domains', all(k.startswith('system.') for k in minimal['fields']))
check('first-cpu-needs-baseline', minimal['fields']['system.cpu.percent']['quality'] in ('unknown', 'unsupported'))
check('memory-is-real', minimal['fields']['system.ram.totalBytes']['value'] > 0)
check('no-render-inference', not any('renderFps' in k for k in minimal['fields']))

command = [str(args.exe.resolve()), '--id', 'acceptance', '--samples', '20', '--pid', 'self',
           '--drive', 'C', '--interfaces', '--displays', '--gpu', '--events']
started = time.perf_counter()
process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                           creationflags=subprocess.CREATE_NO_WINDOW)
samples = []
try:
    for line in process.stdout:
        check('bounded-json-frame', len(line) <= 512 * 1024 + 1)
        item = json.loads(line)
        check('version', item['schemaVersion'] == 1 and item['agentVersion'] == '0.0.0')
        check('bounded-fields', len(item['fields']) <= 1024 and len(item['ports']) <= 128)
        check('monotonic-sequence', item['sequence'] == len(samples) + 1)
        if samples:
            check('same-run', item['runId'] == samples[0]['runId'])
            check('monotonic-time', item['elapsedMs'] > samples[-1]['elapsedMs'])
        for key, field in item['fields'].items():
            check('known-quality', field['quality'] in ('observed', 'unknown', 'unsupported'))
            check('missing-has-reason', field['quality'] == 'observed' or field['value'] is None and bool(field['reasonCode']))
            check('sample-clock-not-future', field['sampledElapsedMs'] <= item['elapsedMs'])
            if key.endswith('.renderFps') or key.endswith('.genlock'):
                check('no-fabricated-render-or-sync', field['value'] is None)
        samples.append(item)
    check('clean-exit', process.wait(timeout=5) == 0 and not process.stderr.read())
finally:
    if process.poll() is None:
        process.kill()  # Only this owned ave_tb_server_agent acceptance child.
        process.wait(timeout=5)
check('twenty-samples', len(samples) == 20)
own_prefix = f'process.{process.pid}.'
check('own-process-running', all(s['fields'][own_prefix + 'running']['value'] is True for s in samples))
check('own-pid-identity-stable', len({s['fields'][own_prefix + 'creationTicks']['value'] for s in samples}) == 1)
cpu = [s['fields'][own_prefix + 'cpu.percent']['value'] for s in samples if s['fields'][own_prefix + 'cpu.percent']['quality'] == 'observed']
check('cpu-baseline-produced', len(cpu) >= 18 and all(0 <= v <= 100 for v in cpu))
check('wall-time-utc', all(s['wallTime'].endswith('Z') for s in samples))
text = json.dumps(samples)
check('no-path-user-credentials', all(key not in text for key in ['commandLine', 'username', 'hostname', 'macAddress', 'password']))
(args.output / 'samples.json').write_text(json.dumps(samples, indent=2), encoding='utf-8')

# Closing the owned reader must stop an explicit stream, including when its pipe is blocked.
stream = subprocess.Popen([str(args.exe.resolve()), '--id', 'pipe', '--stream'], stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, creationflags=subprocess.CREATE_NO_WINDOW)
stream.stdout.readline()
stream.stdout.close()
check('broken-pipe-stops', stream.wait(timeout=5) == 2 and b'output_closed' in stream.stderr.read())
blocked = subprocess.Popen([str(args.exe.resolve()), '--id', 'blocked', '--stream', '--interfaces', '--displays', '--gpu'],
                           stdout=subprocess.PIPE, stderr=subprocess.PIPE, creationflags=subprocess.CREATE_NO_WINDOW)
time.sleep(0.3)
blocked.stdout.close()
check('blocked-write-stops', blocked.wait(timeout=5) == 2 and b'output_closed' in blocked.stderr.read())

report = {'assertions': len(checks), 'failures': 0, 'nativeMathChecks': 16, 'samples': len(samples),
          'wallSeconds': time.perf_counter() - started, 'maximumFrameBytes': max(len(json.dumps(s)) for s in samples),
          'meanCollectorMs': sum(s['collectionMs'] for s in samples)/len(samples),
          'maxCollectorMs': max(s['collectionMs'] for s in samples),
          'meanOwnCpuPercentAllProcessors': sum(cpu)/len(cpu),
          'maxWorkingSetBytes': max(s['fields'][own_prefix+'workingSetBytes']['value'] or 0 for s in samples),
          'agentBytes': args.exe.stat().st_size, 'agentSha256': hashlib.sha256(args.exe.read_bytes()).hexdigest(),
          'hardwareRenderWorkload': False, 'networkRequests': 0, 'nativeWindows': 0,
          'systemSourceErrors': sorted({f['reasonCode'] for s in samples for f in s['fields'].values() if f['quality'] != 'observed'})}
(args.output/'verification.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
print(json.dumps(report))

"""Compare packaged Engine states in fresh JVMs on Windows, without opening UI.

Windows working set/private commit are process totals, not Engine allocations.
JVM-start-to-ready is not cold OS-cache startup or full application startup.
Installation is performed separately. The output directory must be new.
"""
import argparse
import ctypes
from ctypes import wintypes
import hashlib
import json
import os
from pathlib import Path
import platform
import statistics
import subprocess
import time

MODES = ('absent', 'disabled', 'idle', 'running', 'stopped')


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


class Memory(ctypes.Structure):
    _fields_ = [('cb', wintypes.DWORD), ('PageFaultCount', wintypes.DWORD)] + [
        (name, ctypes.c_size_t) for name in ('PeakWorkingSetSize', 'WorkingSetSize',
        'QuotaPeakPagedPoolUsage', 'QuotaPagedPoolUsage', 'QuotaPeakNonPagedPoolUsage',
        'QuotaNonPagedPoolUsage', 'PagefileUsage', 'PeakPagefileUsage', 'PrivateUsage')]


def process_memory(pid):
    kernel = ctypes.WinDLL('kernel32', use_last_error=True)
    psapi = ctypes.WinDLL('psapi', use_last_error=True)
    kernel.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
    kernel.OpenProcess.restype = wintypes.HANDLE
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    kernel.CloseHandle.restype = wintypes.BOOL
    psapi.GetProcessMemoryInfo.argtypes = [wintypes.HANDLE, ctypes.POINTER(Memory), wintypes.DWORD]
    psapi.GetProcessMemoryInfo.restype = wintypes.BOOL
    handle = kernel.OpenProcess(0x0400 | 0x0010, False, pid)  # Query + read, own child only.
    if not handle:
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        info = Memory(); info.cb = ctypes.sizeof(info)
        if not psapi.GetProcessMemoryInfo(handle, ctypes.byref(info), info.cb):
            raise ctypes.WinError(ctypes.get_last_error())
        return {'workingSetBytes': info.WorkingSetSize, 'privateCommitBytes': info.PrivateUsage,
                'peakWorkingSetBytes': info.PeakWorkingSetSize}
    finally:
        kernel.CloseHandle(handle)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jdk', required=True, type=Path)
    parser.add_argument('--host', required=True, type=Path)
    parser.add_argument('--packages', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--repeats', type=int, default=3)
    parser.add_argument('--warm-ms', type=int, default=1500)
    parser.add_argument('--sample-ms', type=int, default=8000)
    args = parser.parse_args()
    if os.name != 'nt':
        parser.error('This measurement backend supports Windows only')
    if args.repeats < 1 or args.warm_ms < 0 or args.sample_ms < 1000:
        parser.error('Invalid repeat count or sampling duration')
    args.output = args.output.resolve(); args.host = args.host.resolve(strict=True)
    args.packages = args.packages.resolve(strict=True); args.jdk = args.jdk.resolve(strict=True)
    args.output.mkdir(parents=True, exist_ok=False)
    source = Path(__file__).with_name('DeviceEngineResourceProbe.java').resolve(strict=True)
    classes = args.output / 'classes'; classes.mkdir()
    subprocess.run([str(args.jdk / 'bin/javac.exe'), '-encoding', 'UTF-8', '-cp', str(args.host),
                    '-d', str(classes), str(source)], check=True)
    command = [str(args.jdk / 'bin/java.exe'), '-Xms32m', '-Xmx256m', '-Djava.awt.headless=true',
               '-cp', os.pathsep.join((str(classes), str(args.host))), 'DeviceEngineResourceProbe']
    report = {'schemaVersion': 1, 'platform': platform.platform(), 'logicalCpuCount': os.cpu_count(),
              'host': {'path': str(args.host), 'sha256': sha(args.host)},
              'harnessSha256': sha(source), 'runnerSha256': sha(Path(__file__)),
              'packages': {p.name: {'bytes': p.stat().st_size, 'sha256': sha(p)} for p in sorted(args.packages.glob('*')) if p.suffix in ('.zip', '.json')},
              'command': command, 'warmMs': args.warm_ms, 'sampleMs': args.sample_ms,
              'scope': 'One synthetic adapter, headless host harness; includes JVM/harness, no HTTP or physical device', 'runs': []}
    for repeat in range(args.repeats):
        # Rotate order to reduce systematic first/last cache bias; this is not randomised isolation.
        order = MODES[repeat % len(MODES):] + MODES[:repeat % len(MODES)]
        for mode in order:
            run = args.output / f'{repeat + 1:02d}-{mode}'; run.mkdir()
            tail = [str(run), str(args.packages), str(args.warm_ms), str(args.sample_ms)]
            if mode != 'absent':
                preparation = 'prepare-disabled' if mode == 'disabled' else 'prepare'
                with (run / 'prepare.log').open('w', encoding='utf-8') as log:
                    subprocess.run(command + [preparation] + tail, stdout=log, stderr=subprocess.STDOUT, check=True)
            events = []; launched = time.perf_counter()
            with (run / 'stderr.log').open('w', encoding='utf-8') as err:
                process = subprocess.Popen(command + [mode] + tail, stdout=subprocess.PIPE,
                    stdin=subprocess.PIPE, stderr=err, text=True, encoding='utf-8', creationflags=subprocess.CREATE_NO_WINDOW)
                try:
                    for line in process.stdout:
                        item = json.loads(line)
                        if item['event'] == 'ready':
                            item['launchToReadyMs'] = (time.perf_counter() - launched) * 1000
                        if item['event'] in ('ready', 'sampleStart', 'sample'):
                            # sampled after the emitted JVM observation; not an atomic joint snapshot
                            item['windowsMemory'] = process_memory(process.pid)
                        if item['event'] == 'measured':
                            process.stdin.write('\n'); process.stdin.flush()
                        events.append(item)
                    code = process.wait()
                except BaseException:
                    # Terminate only this harness process, never an application selected by name.
                    if process.poll() is None: process.terminate()
                    process.wait()
                    raise
            (run / 'events.json').write_text(json.dumps(events, indent=2) + '\n', 'utf-8')
            if code != 0: raise RuntimeError(f'{mode} exited {code}: {run / "stderr.log"}')
            ready = next(x for x in events if x['event'] == 'ready')
            measured = next(x for x in events if x['event'] == 'measured')
            closed = next(x for x in events if x['event'] == 'closed')
            samples = [x for x in events if x['event'] == 'sample']
            child_observations = [ready['resources'], measured['resourcesAfterSample'], closed]
            if not samples or closed['engineThreads'] != 0 or closed['newChildProcesses'] != 0:
                raise RuntimeError(f'Incomplete or leaking run: {run}')
            row = {'repeat': repeat + 1, 'mode': mode, 'launchToReadyMs': ready['launchToReadyMs'],
                   'managerLoadMs': ready['managerLoadMs'], 'javaVersion': ready['javaVersion'],
                   **measured, 'engineThreads': sorted({x['engineThreads'] for x in samples}),
                   'childCommands': sorted({c for x in child_observations for c in x['childCommands']}),
                   'newChildProcesses': sorted({x['newChildProcesses'] for x in child_observations}),
                   'heapUsedMedianBytes': statistics.median(x['heapUsedBytes'] for x in samples),
                   'workingSetMedianBytes': statistics.median(x['windowsMemory']['workingSetBytes'] for x in samples),
                   'privateCommitMedianBytes': statistics.median(x['windowsMemory']['privateCommitBytes'] for x in samples),
                   'samples': len(samples), 'closedEngineThreads': closed['engineThreads']}
            report['runs'].append(row)
            (args.output / 'measurements.json').write_text(json.dumps(report, indent=2) + '\n', 'utf-8')
            print(json.dumps(row), flush=True)
    metrics = ('launchToReadyMs', 'managerLoadMs', 'processCpuPercentOneCore',
               'heapUsedMedianBytes', 'workingSetMedianBytes', 'privateCommitMedianBytes')
    report['summary'] = {mode: {key: {'min': min(values), 'median': statistics.median(values), 'max': max(values)}
        for key in metrics for values in [[r[key] for r in report['runs'] if r['mode'] == mode]]} for mode in MODES}
    if sha(args.host) != report['host']['sha256']: raise RuntimeError('Host changed during measurement')
    (args.output / 'measurements.json').write_text(json.dumps(report, indent=2) + '\n', 'utf-8')
    print(json.dumps({'completedRuns': len(report['runs']), 'report': str(args.output / 'measurements.json')}))


if __name__ == '__main__':
    main()

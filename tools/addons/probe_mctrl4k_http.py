"""Bounded read-only bench probe for the MCTRL4K V1.3.0.0 web interface.

Keys and decoding come from the connected controller's BrightConfig_VM.js.
This is a research probe, not a released Device Engine adapter. There is no
arbitrary command/key, write, discovery, retry, or redirect path.
"""
import argparse
import datetime
import ipaddress
import json
import math
from pathlib import Path
import statistics
import time
import urllib.parse
import urllib.request

PORT_KEYS = ('aaan', 'aaao', 'aaap', 'aaaq', 'aabk', 'aabl', 'aabm', 'aabn',
             'aabo', 'aabp', 'aabq', 'aabr', 'aabs', 'aabt', 'aabu', 'aabv')
KEYS = ('asaa', 'aaat', 'aaau', 'abaa', 'alaa', 'apaa', 'aabd', 'aabe',
        'aaab', 'aaac', 'aaad', 'aaae', 'aaag', 'aaah', 'aaai', 'aaaj',
        'aaak', 'aaal', 'aaam', 'aabx', 'aaby', 'aabz', 'aada',
        'aabg', 'aabh', 'aabi', 'aabj') + PORT_KEYS
# Additional keys observed in the vendor's main, fast-config and port-config
# read handlers. They remain raw: saved rows/columns are not live card counts.
EXTRA_KEYS = ('aaar', 'aaas', 'aaaw', 'acaa', 'acab', 'acac', 'acad', 'acae',
              'acaf', 'acag', 'akaa', 'akdg', 'akab', 'akac', 'akad', 'akae', 'akaf', 'akag')


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError('Controller redirect rejected')


def read_url(host, extended=False):
    address = ipaddress.IPv4Address(host)
    if not address.is_private or address.is_multicast or address.is_unspecified:
        raise ValueError('An explicit private unicast IPv4 address is required')
    # Match both the vendor helper and its jQuery cache:false suffix. Without
    # the latter, this firmware omits the last requested field (bench evidence).
    query = [('ReadWrite', '0'), ('DevidIndex', '0')]
    query += [(key, '0') for key in KEYS + (EXTRA_KEYS if extended else ())]
    query += [('anticache', str(time.time_ns() % 10000)), ('_', str(int(time.time() * 1000)))]
    return f'http://{address}/page/panel/leds.cgi?' + urllib.parse.urlencode(query)


def decode(body, expected_firmware, extended=False):
    if not isinstance(body, dict) or body.get('ERRC') != '0':
        raise ValueError('Controller returned an error or non-object response')
    missing = set(KEYS + (EXTRA_KEYS if extended else ())) - body.keys()
    if missing:
        raise ValueError('Incomplete response: ' + ','.join(sorted(missing)))
    if body['asaa'] != expected_firmware:
        raise ValueError('Controller firmware changed or does not match the bench profile')

    def number(key):
        value = body[key]
        if not isinstance(value, str) or not value.isascii() or not value.lstrip('-').isdigit():
            raise ValueError('Invalid integer field: ' + key)
        return int(value)

    def indicator(key):
        return True if body[key] == '1' else False if body[key] == '0' else None

    def timing(valid, width, height, refresh):
        if body[valid] != '1':
            return None  # The device retains old dimensions even with no input signal.
        return {'width': number(width), 'height': number(height), 'refreshHz': number(refresh) / 100}

    modes = {0: 'normal', 1: 'frozen', 2: 'black', 3: 'test-pattern'}
    inputs = {0: 'auto', 1: 'DP', 2: 'HDMI', 3: 'DVIx2', 4: 'DVI1', 5: 'DVI2'}
    return {
        'firmware': body['asaa'], 'temperatureC': number('aaat'),
        'voltageV': number('aaau') / 10, 'brightnessPercent': number('abaa'),
        'displayMode': modes.get(number('alaa')), 'displayModeRaw': body['alaa'],
        'selectedInput': inputs.get(number('aabe')), 'dviModeRaw': body['aabd'],
        'inputPresent': {name: indicator(key) for name, key in zip(('DP', 'HDMI', 'DVI1', 'DVI2'), ('aabx', 'aaby', 'aabz', 'aada'))},
        'inputChannel1Timing': timing('aaab', 'aaac', 'aaad', 'aaae'),
        'inputChannel2Timing': timing('aaag', 'aaah', 'aaai', 'aaaj'),
        'configuredScreenTiming': {'width': number('aaak'), 'height': number('aaal'), 'refreshHz': number('aaam') / 100},
        'ledPorts': [{'port': index + 1, 'webIndicator': indicator(key), 'raw': body[key]} for index, key in enumerate(PORT_KEYS)],
        'fiberIndicators': [indicator(key) for key in ('aabg', 'aabh', 'aabi', 'aabj')],
        # A global checkbox is not the port-pair topology or proof of failover.
        'globalBackupFlagRaw': body['apaa'],
        'extraRaw': {key: body[key] for key in EXTRA_KEYS if key in body},
    }


def summarize(samples, failure):
    latencies = sorted(sample['latencyMs'] for sample in samples)
    return {'successfulSamples': len(samples), 'failure': failure,
            'latencyMs': None if not latencies else {
                'min': min(latencies), 'median': statistics.median(latencies),
                'p95NearestRank': latencies[math.ceil(.95 * len(latencies)) - 1], 'max': max(latencies)},
            'temperatureC': sorted({s['decoded']['temperatureC'] for s in samples}),
            'voltageV': sorted({s['decoded']['voltageV'] for s in samples}),
            'displayModes': sorted({str(s['decoded']['displayMode']) for s in samples}),
            'controllerWriteRequests': 0}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--host', required=True)
    parser.add_argument('--expected-firmware', default='V1.3.0.0')
    parser.add_argument('--extended', action='store_true', help='Also record the fixed, verified configuration/status keys as raw values')
    parser.add_argument('--samples', type=int, default=12)
    parser.add_argument('--interval-seconds', type=float, default=5)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if not 1 <= args.samples <= 120 or not 5 <= args.interval_seconds <= 60:
        parser.error('Use 1..120 samples and a finite interval of 5..60 seconds')
    read_url(args.host, args.extended)  # Reject bad targets before creating files or opening sockets.
    args.output.mkdir(parents=True, exist_ok=False)
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
    samples, failure = [], None
    with (args.output / 'samples.jsonl').open('x', encoding='utf-8') as stream:
        for index in range(args.samples):
            start = time.perf_counter()
            url = read_url(args.host, args.extended)
            body = None
            try:
                request = urllib.request.Request(url, headers={'User-Agent': 'AVE-MCTRL4K-ReadOnlyBench/1.0'})
                with opener.open(request, timeout=4) as response:
                    raw = response.read(32769)
                    if len(raw) > 32768:
                        raise ValueError('Oversized controller response')
                    body = json.loads(raw)
                entry = {'sample': index + 1, 'receivedAt': datetime.datetime.now(datetime.timezone.utc).isoformat(),
                         'url': url, 'latencyMs': round((time.perf_counter() - start) * 1000, 3),
                         'raw': body, 'decoded': decode(body, args.expected_firmware, args.extended)}
                stream.write(json.dumps(entry) + '\n'); stream.flush(); samples.append(entry)
                active = [p['port'] for p in entry['decoded']['ledPorts'] if p['webIndicator'] is True]
                print(json.dumps({'sample': index + 1, 'latencyMs': entry['latencyMs'],
                                  'mode': entry['decoded']['displayMode'], 'activeWebPorts': active}), flush=True)
            except Exception as exc:
                failure = {'sample': index + 1, 'url': url, 'type': type(exc).__name__, 'message': str(exc), 'raw': body}
                (args.output / 'failure.json').write_text(json.dumps(failure, indent=2), encoding='utf-8')
                break
            if index + 1 < args.samples:
                time.sleep(max(0, args.interval_seconds - (time.perf_counter() - start)))
    report = summarize(samples, failure)
    (args.output / 'summary.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(report), flush=True)
    return 1 if failure else 0


if __name__ == '__main__':
    raise SystemExit(main())

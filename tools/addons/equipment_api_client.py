"""Exercise an isolated AVE equipment HTTP/MCP endpoint without exposing its token.

Reads endpoint.json written by EquipmentApiHarness. Parameters and responses can
stay in an ignored test directory; this helper does not select equipment or answer
questions on the engineer's behalf.
"""
import argparse
import json
from pathlib import Path
import time
from urllib.parse import urlparse
from urllib.request import Request, urlopen
from urllib.error import HTTPError


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--endpoint-file', required=True, type=Path)
    parser.add_argument('--output', type=Path)
    sub = parser.add_subparsers(dest='command', required=True)
    sub.add_parser('capabilities')
    sub.add_parser('mcp-tools')
    call = sub.add_parser('call')
    call.add_argument('operation')
    call.add_argument('--params-file', type=Path)
    call.add_argument('--mcp', action='store_true', help='Invoke the matching MCP tool instead of the HTTP operation')
    args = parser.parse_args()
    endpoint = json.loads(args.endpoint_file.read_text(encoding='utf-8'))
    base = endpoint['url']
    parsed = urlparse(base)
    if parsed.scheme != 'http' or parsed.hostname not in ('127.0.0.1', 'localhost', '::1'):
        parser.error('The equipment test endpoint must be loopback HTTP')
    token = Path(endpoint['tokenFile']).read_text(encoding='utf-8').strip()
    body = None
    if args.command == 'capabilities':
        url = base + 'capabilities'
    elif args.command == 'mcp-tools':
        url = base + 'mcp'
        body = {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/list', 'params': {}}
    else:
        if not args.operation.startswith('equipment.'):
            parser.error('This helper only invokes equipment.* operations')
        url = base + 'ops/' + args.operation
        params = json.loads(args.params_file.read_text(encoding='utf-8')) if args.params_file else {}
        body = {'params': params}
        if args.mcp:
            url = base + 'mcp'
            body = {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call',
                    'params': {'name': args.operation.replace('.', '_'), 'arguments': params}}
    request = Request(url, data=None if body is None else json.dumps(body, ensure_ascii=False).encode('utf-8'),
                      headers={'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json'})
    started = time.perf_counter()
    status = 200
    try:
        with urlopen(request, timeout=120) as response:
            status = response.status
            result = json.load(response)
    except HTTPError as error:
        status = error.code
        result = json.loads(error.read().decode('utf-8'))
    elapsed = round((time.perf_counter() - started) * 1000, 1)
    record = {'httpStatus': status, 'elapsedMs': elapsed, 'response': result}
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(record, ensure_ascii=False, indent=2), encoding='utf-8')
        print(json.dumps({'httpStatus': status, 'elapsedMs': elapsed, 'output': str(args.output)}, ensure_ascii=False))
    else:
        print(json.dumps(record, ensure_ascii=False, indent=2))
    operation_failed = result.get('ok') is False or bool(result.get('error'))
    if isinstance(result.get('result'), dict):
        operation_failed = operation_failed or result['result'].get('isError') is True
    return 0 if 200 <= status < 300 and not operation_failed else 1


if __name__ == '__main__':
    raise SystemExit(main())

"""Owned loopback Schannel acceptance. Secrets stay in private fixture files, never logs."""
import argparse
import hashlib
import json
from pathlib import Path
import queue
import socket
import ssl
import subprocess
import threading
import time

p = argparse.ArgumentParser()
p.add_argument('--exe', type=Path, required=True)
p.add_argument('--identity', type=Path, required=True)
p.add_argument('--output', type=Path, required=True)
args = p.parse_args()
args.output.mkdir(parents=True, exist_ok=False)
exe = str(args.exe.resolve())
identity = str(args.identity.resolve())
token = (args.identity/'client.token').read_text().strip()
certificate = (args.identity/'agent.cer').read_bytes()
pin = hashlib.sha256(certificate).digest()
checks = []


def check(name, condition):
    if not condition:
        raise AssertionError(name)
    checks.append(name)


def run(*options):
    return subprocess.run([exe, *options], capture_output=True, creationflags=subprocess.CREATE_NO_WINDOW, timeout=8)


def start(name, peer='127.0.0.1', port=0):
    process = subprocess.Popen([exe, '--serve', '--id', name, '--listen', '127.0.0.1', '--port', str(port),
                                '--allow', peer, '--identity', identity, '--pid', 'self', '--displays'],
                               stdout=subprocess.PIPE, stderr=subprocess.PIPE, creationflags=subprocess.CREATE_NO_WINDOW)
    answer = queue.Queue()
    threading.Thread(target=lambda: answer.put(process.stdout.readline()), daemon=True).start()
    try:
        line = answer.get(timeout=8)
        if not line:
            raise RuntimeError(process.stderr.read().decode(errors='replace'))
        data = json.loads(line)
        check('explicit-listener', data['listening'] is True and data['port'] > 0)
        return process, data['port']
    except BaseException:
        if process.poll() is None:
            process.kill()
        process.wait(timeout=5)
        raise


def stop(process, name):
    result = run('--stop', '--id', name)
    check('explicit-stop-command', result.returncode == 0)
    try:
        check('graceful-native-exit', process.wait(timeout=6) == 0)
    finally:
        if process.poll() is None:
            process.kill()
            process.wait(timeout=5)


def client(port, trusted=True):
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.check_hostname = False
    if trusted:
        ctx.load_verify_locations(cadata=ssl.DER_cert_to_PEM_cert(certificate))
    else:
        ctx.load_default_certs()
    raw = socket.create_connection(('127.0.0.1', port), timeout=3)
    try:
        connection = ctx.wrap_socket(raw, server_hostname='ave-agent')
        check('pin-before-secret', hashlib.sha256(connection.getpeercert(binary_form=True)).digest() == pin)
        return connection
    except BaseException:
        raw.close()
        raise


def read_line(connection, limit=512*1024):
    line = bytearray()
    while True:
        b = connection.recv(1)
        if not b:
            raise EOFError('Closed without response')
        if b == b'\n':
            return bytes(line)
        line.extend(b)
        if len(line) > limit:
            raise AssertionError('Oversized frame')


def rejected(connection, payload):
    try:
        connection.sendall(payload)
        return connection.recv(1024) == b''
    except (ssl.SSLError, ConnectionError, EOFError):
        return True


for name, options in [
    ('no-implicit-server', ['--id', 'bad', '--listen', '127.0.0.1']),
    ('no-wildcard-bind', ['--serve','--id','bad','--listen','0.0.0.0','--port','0','--allow','127.0.0.1','--identity',identity]),
    ('no-implicit-peers', ['--serve','--id','bad','--listen','127.0.0.1','--port','0','--identity',identity]),
    ('no-serving-stream', ['--serve','--stream','--id','bad','--listen','127.0.0.1','--port','0','--allow','127.0.0.1','--identity',identity]),
]:
    result = run(*options)
    check(name, result.returncode == 2 and b'listening' not in result.stdout)

process, port = start('tls-acceptance')
try:
    with client(port) as connection:
        check('TLS12-or-newer', connection.version() in ('TLSv1.2','TLSv1.3'))
        # Fragment the application preface independently of TLS records.
        preface = ('AVE-AGENT/1 '+token+'\n').encode()
        connection.sendall(preface[:5]);connection.sendall(preface[5:])
        check('authenticated', read_line(connection) == b'OK')
        connection.sendall(b'SNAPSHOT\n')
        first = json.loads(read_line(connection))
        connection.sendall(b'SNAPSHOT\n')
        cached = json.loads(read_line(connection))
        check('same-cache-without-extra-collector', cached['sequence'] == first['sequence'] and cached['fields'] == first['fields'])
        check('cached-source-age-advances', cached['elapsedMs'] > first['elapsedMs'])
        time.sleep(1.2)
        connection.sendall(b'SNAPSHOT\n')
        fresh = json.loads(read_line(connection))
        check('next-sample', fresh['sequence'] > first['sequence'] and fresh['runId'] == first['runId'])
        check('actual-native-memory', fresh['fields']['system.ram.totalBytes']['value'] > 0)
        check('read-only-allowlist', rejected(connection, b'RESTART\n'))
    with client(port) as connection:
        check('wrong-token', rejected(connection, ('AVE-AGENT/1 '+'0'*64+'\n').encode()))
    with client(port) as connection:
        check('oversize-auth', rejected(connection, b'x'*300+b'\n'))
    with socket.create_connection(('127.0.0.1',port),timeout=3) as raw:
        check('plaintext-rejected', rejected(raw, b'GET / HTTP/1.1\r\n\r\n'))
    try:
        with client(port, trusted=False):
            raise AssertionError('Untrusted certificate accepted')
    except ssl.SSLError:
        check('untrusted-cert-rejected', True)
    with client(port) as connection:
        connection.sendall(('AVE-AGENT/1 '+token+'\n').encode())
        check('reconnect-after-rejection', read_line(connection) == b'OK')
        stop(process, 'tls-acceptance')
        check('stop-closes-active-client', connection.recv(1024) == b'')
finally:
    if process.poll() is None:
        stop(process, 'tls-acceptance')

denied, deny_port = start('tls-denied', peer='127.0.0.2')
try:
    try:
        with client(deny_port):
            raise AssertionError('Peer allowlist bypassed')
    except (ssl.SSLError, ConnectionError):
        check('management-peer-allowlist', True)
finally:
    stop(denied, 'tls-denied')

report={'checks':checks,'failures':0,'tls':'Schannel native server / Python TLS client',
        'loopbackOnly':True,'trustStoreChanged':False,'credentialStore':'CurrentUser/AVE_ServerAgent (explicit fixture provisioning)',
        'serviceInstalled':False,'nativeWindows':0,
        'agentBytes':args.exe.stat().st_size,'agentSha256':hashlib.sha256(args.exe.read_bytes()).hexdigest()}
(args.output/'verification.json').write_text(json.dumps(report,indent=2),encoding='utf-8')
print(json.dumps(report))

import assert from 'node:assert/strict';
import { execFile, spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { createServer as tcpServer } from 'node:net';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';
import { setTimeout as delay } from 'node:timers/promises';

const exec = promisify(execFile);
const temp = await mkdtemp(join(tmpdir(), 'netevolve-native-r2-'));
const native = resolve(dirname(fileURLToPath(import.meta.url)), '../app/src/main/cpp/byedpi');
const binary = join(temp, 'ciadpi');
const workers = [];
const server = createServer((_request, reply) => reply.end('NetEvolve local control'));
const sourceFiles = ['packets', 'main', 'conev', 'proxy', 'desync', 'mpool', 'extend'];

function listen(socket, address) {
    return new Promise((ok, reject) => {
        socket.once('error', reject);
        socket.listen(0, address, () => {
            socket.off('error', reject);
            ok(socket.address().port);
        });
    });
}

async function freePort() {
    const reservation = tcpServer();
    const port = await listen(reservation, '127.0.0.1');
    await new Promise(resolve => reservation.close(resolve));
    return port;
}

async function request(proxyPort, endpointPort, resolveAtProxy = false) {
    const { stdout } = await exec('curl', [
        '--silent', '--show-error', '--fail', '--noproxy', '', '--max-time', '2',
        resolveAtProxy ? '--socks5-hostname' : '--socks5', '127.0.0.1:' + proxyPort,
        'http://' + (resolveAtProxy ? 'localhost' : '127.0.0.1') + ':' + endpointPort,
    ]);
    assert.equal(stdout, 'NetEvolve local control');
}

async function start(port, endpoint, flags) {
    const child = spawn(binary, ['--ip', '127.0.0.1', '--port', String(port), ...flags], { stdio: 'ignore' });
    workers.push(child);
    for (let attempt = 0; attempt < 30; attempt++) {
        assert.equal(child.exitCode, null, 'worker exited during startup: ' + flags.join(' '));
        try {
            await request(port, endpoint);
            return child;
        } catch {
            await delay(50);
        }
    }
    assert.fail('worker did not forward control request');
}

async function stop(worker, signal) {
    if (worker.exitCode !== null || worker.signalCode !== null) return;
    const exited = new Promise(resolve => worker.once('exit', resolve));
    worker.kill(signal);
    await exited;
}

try {
    await exec(process.env.CC || 'cc', [
        '-D_DEFAULT_SOURCE', '-std=c99', '-O2', '-I' + native,
        ...sourceFiles.map(name => join(native, name + '.c')), '-o', binary,
    ]);
    const endpoint = await listen(server, '::');
    const working = await freePort();
    await start(working, endpoint, []);
    const candidate = await freePort();
    const relative = ['-d1', '-s6+s', '-s15+s', '-s20+s', '-s30+s'];
    const first = await start(candidate, endpoint, relative);
    await request(candidate, endpoint, true);
    await stop(first, 'SIGKILL');
    await assert.rejects(request(candidate, endpoint));
    await request(working, endpoint, true);

    // Denying SOCKS hostname resolution changes an observable behavior at the same endpoint.
    const next = await start(candidate, endpoint, [...relative, '--no-domain']);
    await request(candidate, endpoint);
    await assert.rejects(request(candidate, endpoint, true));
    await request(working, endpoint, true);
    await stop(next, 'SIGTERM');
    console.log('PASS relative arguments, SOCKS routing, changed candidate, endpoint reuse, worker isolation');
} finally {
    await Promise.all(workers.map(worker => stop(worker, 'SIGKILL')));
    server.close();
    await rm(temp, { recursive: true, force: true });
}

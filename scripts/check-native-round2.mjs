import assert from 'node:assert/strict';
import { execFile, spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { createConnection, createServer as tcpServer } from 'node:net';
import { once } from 'node:events';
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
const server = createServer((request, reply) => {
    const marker = /^\/workers\/\d+\/\d+\/(before|after|restart)$/.test(request.url) ? request.url : '';
    reply.end('NetEvolve local control' + marker);
});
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

async function request(proxyPort, endpointPort, resolveAtProxy = false, path = '') {
    const { stdout } = await exec('curl', [
        '--silent', '--show-error', '--fail', '--noproxy', '', '--max-time', '2',
        resolveAtProxy ? '--socks5-hostname' : '--socks5', '127.0.0.1:' + proxyPort,
        'http://' + (resolveAtProxy ? 'localhost' : '127.0.0.1') + ':' + endpointPort + path,
    ]);
    assert.equal(stdout, 'NetEvolve local control' + path);
}

async function checkConnectFraming(proxyPort, endpointPort, split) {
    const client = createConnection(proxyPort, '127.0.0.1');
    const data = client[Symbol.asyncIterator]();
    client.setTimeout(3000, () => client.destroy(new Error('SOCKS framing control timed out')));
    try {
        await once(client, 'connect');
        client.write(Buffer.from([5, 1, 0]));
        const greeting = await data.next();
        assert.deepEqual(greeting.value, Buffer.from([5, 0]));
        const hostname = Buffer.from('localhost');
        const address = Buffer.from([endpointPort >> 8, endpointPort & 255]);
        const header = Buffer.from([5, 1, 0, 3, hostname.length]);
        client.write(split ? header : Buffer.concat([header, hostname, address]));
        const reply = await data.next();
        if (split) {
            assert.ok(reply.done || (reply.value?.[0] === 5 && reply.value?.[1] === 1),
                'Pinned parser accepted a partial CONNECT frame');
        } else {
            assert.equal(reply.value?.[0], 5);
            assert.equal(reply.value?.[1], 0);
            client.write('GET / HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n');
            const chunks = [];
            for await (const chunk of client) chunks.push(chunk);
            assert.match(Buffer.concat(chunks).toString(), /NetEvolve local control/);
        }
    } finally {
        client.destroy();
    }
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

async function confirmWorkerLevel(level, endpoint, flags) {
    const reservations = Array.from({ length: level }, () => tcpServer());
    const ports = await Promise.all(reservations.map(reservation => listen(reservation, '127.0.0.1')));
    await Promise.all(reservations.map(reservation => new Promise(resolve => reservation.close(resolve))));
    assert.equal(new Set(ports).size, level);
    const localWorkers = await Promise.all(ports.map((port, index) =>
        start(port, endpoint, index % 2 === 0 ? flags : [...flags, '--no-domain'])));
    assert.equal(new Set(localWorkers.map(worker => worker.pid)).size, level);
    await Promise.all(ports.map(async (port, index) => {
        await request(port, endpoint, false, '/workers/' + level + '/' + index + '/before');
        if (index % 2 === 0) await request(port, endpoint, true);
        else await assert.rejects(request(port, endpoint, true));
    }));
    await Promise.all([
        stop(localWorkers[0], 'SIGKILL'),
        ...ports.slice(1).map((port, index) => request(port, endpoint, false, '/workers/' + level + '/' + (index + 1) + '/after')),
    ]);
    await assert.rejects(request(ports[0], endpoint));
    const replacement = await start(ports[0], endpoint, [...flags, '--no-domain']);
    assert.notEqual(replacement.pid, localWorkers[0].pid);
    await request(ports[0], endpoint, false, '/workers/' + level + '/0/restart');
    await assert.rejects(request(ports[0], endpoint, true));
    await Promise.all([replacement, ...localWorkers.slice(1)].map(worker => stop(worker, 'SIGTERM')));
    await Promise.all(ports.map(port => assert.rejects(request(port, endpoint))));
    console.log(JSON.stringify({ scope: 'linux-loopback', level, workerPids: localWorkers.map(worker => worker.pid),
        ports, replacementPid: replacement.pid, independentOptions: true, remainingWorkersAvailable: level > 1 ? true : null,
        cleanupVerified: true }));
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
    await checkConnectFraming(candidate, endpoint, true);
    await checkConnectFraming(candidate, endpoint, false);
    await stop(first, 'SIGKILL');
    await assert.rejects(request(candidate, endpoint));
    await request(working, endpoint, true);

    // Denying SOCKS hostname resolution changes an observable behavior at the same endpoint.
    const next = await start(candidate, endpoint, [...relative, '--no-domain']);
    await request(candidate, endpoint);
    await assert.rejects(request(candidate, endpoint, true));
    await request(working, endpoint, true);
    await stop(next, 'SIGTERM');
    console.log('PASS relative arguments, SOCKS routing and CONNECT framing, changed candidate, endpoint reuse, worker isolation');
    if (process.argv.includes('--worker-isolation')) {
        for (const level of [1, 2, 4, 8]) await confirmWorkerLevel(level, endpoint, relative);
    }
} finally {
    await Promise.all(workers.map(worker => stop(worker, 'SIGKILL')));
    server.close();
    await rm(temp, { recursive: true, force: true });
}

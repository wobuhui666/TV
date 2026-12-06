'use strict'

const { test } = require('node:test')
const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs/promises')
const os = require('node:os')
const path = require('node:path')
const { spawn } = require('node:child_process')

test('bootstrap keeps callback identities separate across concurrent async requests', { timeout: 10000 }, async () => {
    const root = await fs.mkdtemp(path.join(os.tmpdir(), 'catvod-bootstrap-'))
    const callbacks = []
    let resolveAddress
    const started = new Promise(resolve => { resolveAddress = resolve })
    const bridge = http.createServer(async (req, res) => {
        const chunks = []
        for await (const chunk of req) chunks.push(chunk)
        const message = JSON.parse(Buffer.concat(chunks).toString())
        assert.equal(req.headers['x-catvod-token'], 'test-token')
        if (message.action === 'serverStarted') resolveAddress(message.opt.address)
        else callbacks.push({ label: message.opt.label, id: req.headers['x-catvod-request'] })
        res.end('{"success":true}')
    })
    await new Promise(resolve => bridge.listen(0, '127.0.0.1', resolve))
    const config = path.join(root, 'index.config.js')
    const index = path.join(root, 'index.js')
    await fs.writeFile(config, 'module.exports = {};')
    await fs.writeFile(index, `
        const http = require('http');
        module.exports = { start() {
            global.catServerFactory(async (req, res) => {
                req.resume();
                await new Promise(resolve => setTimeout(resolve, req.url === '/first' ? 60 : 5));
                const body = JSON.stringify({ action: 'openInternalWebview', opt: { label: req.url } });
                const target = 'http://127.0.0.1:' + global.catDartServerPort() + '/msg';
                await new Promise((resolve, reject) => {
                    const options = { method: 'POST', headers: { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(body) } };
                    const callback = response => { response.resume(); response.on('end', resolve); };
                    const outgoing = req.url === '/first'
                        ? http.request(target, options, callback)
                        : http.request({ ...options, hostname: '127.0.0.1', port: global.catDartServerPort(), path: '/msg' }, callback);
                    outgoing.on('error', reject);
                    outgoing.end(body);
                });
                res.end('ok');
            }).listen(0);
        }};
    `)
    const bootstrap = path.resolve(__dirname, '../../main/assets/nodejs/bootstrap.js')
    const child = spawn(process.execPath, [bootstrap, index, config, root, String(bridge.address().port), 'test-token', 'test-lib'], { stdio: 'ignore' })
    try {
        const address = await Promise.race([started, new Promise((_, reject) => setTimeout(() => reject(new Error('startup timeout')), 3000).unref())])
        async function request(route, id) {
            return new Promise((resolve, reject) => {
                const req = http.request(address + route, { method: 'POST', headers: { 'X-CatVod-Request': id } }, res => {
                    res.resume()
                    res.on('end', resolve)
                })
                req.on('error', reject)
                req.end('{}')
            })
        }
        await Promise.all([request('/first', 'request-a'), request('/second', 'request-b')])
        await request('/unscoped', '')
        callbacks.sort((a, b) => a.label.localeCompare(b.label))
        assert.deepEqual(callbacks, [
            { label: '/first', id: 'request-a' },
            { label: '/second', id: 'request-b' },
            { label: '/unscoped', id: '' },
        ])
    } finally {
        child.kill()
        await new Promise(resolve => child.once('exit', resolve))
        await new Promise(resolve => bridge.close(resolve))
        await fs.rm(root, { recursive: true, force: true })
    }
})

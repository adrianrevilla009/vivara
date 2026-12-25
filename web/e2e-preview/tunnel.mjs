// Stand-in for the port forwarding of Codespaces: HTTPS outside, an address per port, and the program
// behind it is called by its local name, also in the Origin header.
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { request } from 'node:http'
import { createServer } from 'node:https'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

const dir = mkdtempSync(join(tmpdir(), 'tunnel-'))
const [keyFile, certFile] = [join(dir, 'key.pem'), join(dir, 'cert.pem')]
execFileSync(
  'openssl',
  // prettier-ignore
  ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '2', '-subj', '/CN=tunnel',
    '-addext', 'subjectAltName=DNS:*.app.github.test', '-keyout', keyFile, '-out', certFile],
  { stdio: 'ignore' },
)
const tls = { key: readFileSync(keyFile), cert: readFileSync(certFile) }
rmSync(dir, { recursive: true })

createServer(tls, (incoming, answer) => {
  const outside = incoming.headers.host ?? ''
  const port = /-(\d+)\.app\.github\.test$/.exec(outside)?.[1]
  if (!port) return void answer.writeHead(404).end()
  const local = `localhost:${port}`
  const headers = { ...incoming.headers, host: local, 'x-forwarded-host': outside }
  if (headers.origin === `https://${outside}`) headers.origin = `http://${local}`
  const passed = request(
    { host: '127.0.0.1', port, path: incoming.url, method: incoming.method, headers },
    (reply) => {
      answer.writeHead(reply.statusCode ?? 502, reply.headers)
      reply.pipe(answer)
    },
  )
  passed.on('error', () => answer.writeHead(502).end())
  answer.on('close', () => passed.destroy())
  incoming.pipe(passed)
}).listen(8443, '127.0.0.1')

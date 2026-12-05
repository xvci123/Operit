import { createServer } from 'node:http';

export const name = 'hermes-stream-relay';
export const using = [];
export const Config = null;

let server = null;

function send(res, payload) {
  if (res.writableEnded) return;
  try {
    res.write(JSON.stringify(payload) + '\n');
  } catch (_) {}
}

export function apply(ctx, config) {
  const port = Number(config?.port || process.env.HERMES_STREAM_PORT || 8789);
  server = createServer((req, res) => {
    const url = new URL(req.url, 'http://127.0.0.1');
    if (url.pathname !== '/stream') {
      res.writeHead(404).end();
      return;
    }
    const sessionId = url.searchParams.get('session') || '';
    res.writeHead(200, {
      'Content-Type': 'application/x-ndjson',
      'Cache-Control': 'no-cache',
      Connection: 'keep-alive'
    });
    res.write('');

    let closed = false;
    const onFrame = ({ agent, frame }) => {
      if (closed) return;
      if (sessionId && String(agent.session.id) !== sessionId) return;
      const chunk = frame.chunk;
      if (frame.type === 'chunk' && chunk && (chunk.type === 'text-delta' || chunk.type === 'reasoning-delta')) {
        send(res, { kind: chunk.type === 'text-delta' ? 'text' : 'reasoning', text: chunk.text });
      } else if (frame.type === 'start') {
        send(res, { kind: 'start', attemptId: frame.attemptId });
      } else if (frame.type === 'end') {
        send(res, { kind: 'end', attemptId: frame.attemptId });
      }
    };

    const dispose = ctx.on('agent/assistant-stream', onFrame);
    const stop = () => {
      if (closed) return;
      closed = true;
      try { dispose(); } catch (_) {}
      try { res.end(); } catch (_) {}
    };
    req.on('close', stop);
    req.on('error', stop);
    res.on('error', stop);
  });

  server.listen(port, '127.0.0.1', () => {
    process.stderr.write('### HERMES stream relay on ' + port + '\n');
  });

  ctx.on('dispose', () => {
    try { server?.close(); } catch (_) {}
    server = null;
  });
}

export default { name, using, Config, apply };

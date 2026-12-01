import { createServer } from 'node:http';
import { access } from 'node:fs/promises';
import { verifyPlayPurchase } from './play-publisher.mjs';

// Fail before accepting traffic if the read-only credential mount is missing.
await access(process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON_PATH);

const server = createServer({ requestTimeout: 10_000 }, async (request, response) => {
  function reply(status, body) {
    response.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
    response.end(JSON.stringify(body));
  }
  if (request.method === 'GET' && request.url === '/health') return reply(200, { ok: true });
  if (request.method !== 'POST' || request.url !== '/brasspawn/v1/play-purchase') {
    return reply(404, { error: 'not_found' });
  }
  let payload;
  try {
    const chunks = [];
    let size = 0;
    for await (const chunk of request) {
      size += chunk.length;
      if (size > 4096) return reply(413, { error: 'payload_too_large' });
      chunks.push(chunk);
    }
    payload = JSON.parse(Buffer.concat(chunks).toString('utf8'));
  } catch {
    return reply(400, { error: 'invalid_request' });
  }
  try {
    const purchase = await verifyPlayPurchase(payload?.product, payload?.token);
    return purchase.isPro ? reply(200, purchase) : reply(403, { error: 'purchase_required' });
  } catch {
    return reply(503, { error: 'purchase_verification_unavailable' });
  }
});

server.listen(8080, '0.0.0.0');

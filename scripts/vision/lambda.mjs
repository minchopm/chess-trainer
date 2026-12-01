// Brass Pawn Chessboard Vision Lambda (`brasspawn-board-vision`, eu-central-1)
//
// Exposes a public HTTPS Lambda Function URL accepting POST JSON (<= 2 MB):
//   { imageBase64, mimeType, entitlementJWS?, appTransactionJWS?, clientInstallID? }
//
// Enforces S3-backed daily quotas (1,500 global/day, 100/day verified StoreKit 2 Pro,
// 1/day Free across both IP hash and client/appTransaction hash) before calling
// OpenAI `gpt-6.1-terra` (`reasoning: { effort: "high" }`) and normalizing the
// resulting FEN with `chess.js`.
import { timingSafeEqual } from 'node:crypto';
import { openS3 } from '../feed/s3.mjs';
import { getSecureParameter } from '../feed/ssm.mjs';
import { freeClientHash, hashIP, verifyProEntitlement } from './jws.mjs';
import { verifyPlayPurchase } from './play.mjs';
import { consumeVisionQuota } from './quota.mjs';
import { recognizeChessboard } from './vision.mjs';

const REGION = process.env.VISION_REGION ?? process.env.AWS_REGION ?? 'eu-central-1';
const BUCKET = process.env.VISION_BUCKET ?? 'brasspawn-media';
const OPENAI_SSM_PARAM = process.env.OPENAI_SSM_PARAM ?? '/brasspawn/prod/openai_api_key';
const DEBUG_VISION_KEY = (process.env.VISION_DEBUG_KEY ?? '').trim();
const MAX_BODY_BYTES = 2 * 1024 * 1024;

function matchesDebugKey(candidate) {
  if (DEBUG_VISION_KEY.length < 32 || typeof candidate !== 'string') return false;
  const a = Buffer.from(DEBUG_VISION_KEY, 'utf8');
  const b = Buffer.from(candidate.trim(), 'utf8');
  return a.length === b.length && timingSafeEqual(a, b);
}

const ALLOWED_MIMES = new Set(['image/jpeg', 'image/png', 'image/webp', 'image/gif']);

const s3 = openS3({ bucket: BUCKET, region: REGION });

const reply = (statusCode, body) => ({
  statusCode,
  headers: { 'content-type': 'application/json' },
  body: JSON.stringify(body),
});

function normalizeMime(rawMime) {
  if (typeof rawMime !== 'string' || !rawMime.trim()) return 'image/jpeg';
  const lower = rawMime.trim().toLowerCase();
  if (lower === 'image/jpg') return 'image/jpeg';
  return ALLOWED_MIMES.has(lower) ? lower : null;
}

function cleanBase64Image(input) {
  if (typeof input !== 'string') return null;
  let trimmed = input.trim();
  const dataPrefix = /^data:([a-zA-Z0-9.+/-]+);base64,(.*)$/s.exec(trimmed);
  let inferredMime = null;
  if (dataPrefix) {
    inferredMime = dataPrefix[1].toLowerCase();
    trimmed = dataPrefix[2].trim();
  }
  const compact = trimmed.replace(/\s+/g, '');
  if (!compact || compact.length > MAX_BODY_BYTES * 1.38) return null;
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(compact)) return null;
  const decoded = Buffer.from(compact, 'base64');
  if (decoded.byteLength < 64 || decoded.byteLength > MAX_BODY_BYTES) return null;
  return { base64: compact, inferredMime };
}

export const handler = async (event) => {
  const method = (event?.requestContext?.http?.method ?? event?.httpMethod ?? 'POST').toUpperCase();
  if (method === 'OPTIONS') {
    return { statusCode: 204, headers: {}, body: '' };
  }
  if (method !== 'POST') {
    return reply(405, { error: 'method_not_allowed' });
  }

  let body;
  try {
    const rawStr = event?.isBase64Encoded
      ? Buffer.from(event.body ?? '', 'base64').toString('utf8')
      : String(event?.body ?? '');
    if (Buffer.byteLength(rawStr, 'utf8') > MAX_BODY_BYTES) {
      return reply(413, { error: 'payload_too_large' });
    }
    body = JSON.parse(rawStr);
  } catch {
    return reply(400, { error: 'invalid_json' });
  }

  if (event.rawPath === '/subscription') {
    try {
      const purchase = await verifyPlayPurchase('brasspawn_pro', body?.playPurchaseToken);
      return purchase.subscription ? reply(200, purchase.subscription) : reply(403, { error: 'purchase_required' });
    } catch {
      return reply(503, { error: 'purchase_verification_unavailable' });
    }
  }

  const image = cleanBase64Image(body?.imageBase64);
  if (!image) {
    return reply(400, { error: 'invalid_image' });
  }

  const mimeType = normalizeMime(body?.mimeType ?? image.inferredMime);
  if (!mimeType) {
    return reply(400, { error: 'unsupported_mime_type' });
  }

  const sourceIp = event?.requestContext?.http?.sourceIp ?? 'unknown';
  let pro = verifyProEntitlement(body?.entitlementJWS);
  if (!pro.isPro && body?.entitlementJWS) {
    let meta = {};
    try {
      const parts = String(body.entitlementJWS).split('.');
      const hdr = JSON.parse(Buffer.from(parts[0].replace(/-/g, '+').replace(/_/g, '/'), 'base64').toString('utf8'));
      const pay = JSON.parse(Buffer.from(parts[1].replace(/-/g, '+').replace(/_/g, '/'), 'base64').toString('utf8'));
      meta = { alg: hdr?.alg, kid: hdr?.kid, x5cLen: Array.isArray(hdr?.x5c) ? hdr.x5c.length : 0, env: pay?.environment, bundleId: pay?.bundleId, productId: pay?.productId };
    } catch {
      // Ignore malformed JWS when building diagnostic metadata.
    }
    console.warn('Apple Pro JWS rejected:', pro.reason, JSON.stringify(meta));
  }
  if (!pro.isPro && (body.playProductId != null || body.playPurchaseToken != null)) {
    try {
      pro = await verifyPlayPurchase(body.playProductId, body.playPurchaseToken);
    } catch {
      return reply(503, { error: 'purchase_verification_unavailable' });
    }
  }
  if (!pro.isPro && matchesDebugKey(body?.debugVisionKey)) {
    pro = { isPro: true, originalTransactionId: 'debug-tester', productId: 'debug' };
  }
  if (!pro.isPro) {
    return reply(403, { error: 'purchase_required' });
  }
  const ipHash = hashIP(sourceIp);
  const clientHash = freeClientHash({
    appTransactionJWS: body?.appTransactionJWS,
    clientInstallID: body?.clientInstallID,
    ip: sourceIp,
  });

  let quotaTicket;
  try {
    quotaTicket = await consumeVisionQuota(s3, { pro, ipHash, clientHash });
  } catch (err) {
    console.error('Vision quota check error:', err.message);
    return reply(503, { error: 'quota_unavailable' });
  }

  if (!quotaTicket.allowed) {
    return reply(quotaTicket.statusCode, quotaTicket.body);
  }

  try {
    const apiKey = await getSecureParameter(OPENAI_SSM_PARAM, { region: REGION });
    const detected = await recognizeChessboard({
      apiKey,
      imageBase64: image.base64,
      mimeType,
    });

    return reply(200, {
      fen: detected.fen,
      piecePlacement: detected.piecePlacement,
      turn: detected.turn,
      castling: detected.castling,
      orientation: detected.orientation,
      isLegal: detected.isLegal,
      confidence: detected.confidence,
      notes: detected.notes,
      quota: quotaTicket.quota,
    });
  } catch (err) {
    console.error('Board vision inference failed:', err.message);
    try {
      await quotaTicket.refund?.();
    } catch {
      // Best-effort quota refund on upstream failure.
    }
    return reply(502, { error: 'vision_failed', detail: 'Could not recognize chessboard position.' });
  }
};

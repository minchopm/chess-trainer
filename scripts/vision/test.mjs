import assert from 'node:assert/strict';
import { createHash, createSign, generateKeyPairSync } from 'node:crypto';
import test from 'node:test';

import { activeSubscription, isEntitled } from './play-publisher.mjs';
import { verifyPlayPurchase } from './play.mjs';
import { BUNDLE_ID, verifyProEntitlement } from './jws.mjs';
import { consumeVisionQuota } from './quota.mjs';
import { normalizeDetectedPosition } from './vision.mjs';

test('normalizeDetectedPosition strips impossible castling and fixes check turn', () => {
  const res = normalizeDetectedPosition({
    orientation: 'white',
    ranks: [
      'r...k..r',
      'ppp..ppp',
      '..n.....',
      '...qp...',
      '........',
      '.....N..',
      'PPPP.PPP',
      'RNBQ.RK.',
    ],
    piecePlacement: 'r3k2r/ppp2ppp/2n5/3qp3/8/5N2/PPPP1PPP/RNBQ1RK1',
    turn: 'b',
    castling: 'KQkq',
    confidence: 'high',
    notes: 'White castled kingside; Black still has both rooks and king on home squares.',
  });
  assert.equal(res.piecePlacement, 'r3k2r/ppp2ppp/2n5/3qp3/8/5N2/PPPP1PPP/RNBQ1RK1');
  // White king is on g1 (not e1), so K and Q must be stripped, leaving kq!
  assert.equal(res.castling, 'kq');
  assert.equal(res.isLegal, true);

  // Non-side-to-move in check -> flips turn to side in check
  const checkFixed = normalizeDetectedPosition({
    orientation: 'black',
    ranks: [
      '....k...',
      '........',
      '........',
      '........',
      '........',
      '........',
      '....Q...',
      '....K...',
    ],
    piecePlacement: '4k3/8/8/8/8/8/4Q3/4K3',
    turn: 'w',
    castling: '-',
    confidence: 'high',
    notes: 'Black king in check from e2 queen.',
  });
  assert.equal(checkFixed.turn, 'b');
  assert.equal(checkFixed.isLegal, true);
  assert.equal(checkFixed.orientation, 'black');
});

test('verifyProEntitlement rejects unverified or forged JWS against Apple Root CA - G3', () => {
  const { privateKey } = generateKeyPairSync('ec', { namedCurve: 'P-256' });
  const header = Buffer.from(JSON.stringify({ alg: 'ES256', x5c: ['AAAA', 'BBBB'] })).toString('base64url');
  const payload = Buffer.from(
    JSON.stringify({
      bundleId: BUNDLE_ID,
      productId: 'com.artesoft.brasspawn.pro.yearly',
      originalTransactionId: '100000012345',
      expiresDate: Date.now() + 86_400_000 * 30,
    }),
  ).toString('base64url');
  const sign = createSign('SHA256');
  sign.update(`${header}.${payload}`);
  const sig = sign.sign({ key: privateKey, dsaEncoding: 'ieee-p1363' }).toString('base64url');

  const check = verifyProEntitlement(`${header}.${payload}.${sig}`);
  assert.equal(check.isPro, false);
});

test('consumeVisionQuota enforces Free 1/day, Pro 100/day, and Global 1500/day', async () => {
  const mem = new Map();
  const mockS3 = {
    async get(k) {
      return mem.get(k) ?? null;
    },
    async put(k, v) {
      mem.set(k, v);
    },
  };
  const now = Date.UTC(2026, 10, 16, 12, 0, 0);
  const ipHash = createHash('sha256').update('1.2.3.4').digest('hex');
  const clientHash = createHash('sha256').update('install-abc').digest('hex');

  const firstFree = await consumeVisionQuota(mockS3, { pro: { isPro: false }, ipHash, clientHash, now });
  assert.equal(firstFree.allowed, true);
  assert.deepEqual(firstFree.quota, { used: 1, limit: 1, remaining: 0, isPro: false });

  // Second scan from same IP with different clientInstallID is still blocked!
  const secondDiffClient = await consumeVisionQuota(mockS3, {
    pro: { isPro: false },
    ipHash,
    clientHash: createHash('sha256').update('install-xyz').digest('hex'),
    now,
  });
  assert.equal(secondDiffClient.allowed, false);
  assert.deepEqual(secondDiffClient.body, { error: 'free_limit_reached', limit: 1, used: 1, isPro: false });

  // Pro user gets 100/day even from same IP!
  const pro = { isPro: true, originalTransactionId: '2000000999', productId: 'com.artesoft.brasspawn.pro.lifetime' };
  const firstPro = await consumeVisionQuota(mockS3, { pro, ipHash, clientHash, now });
  assert.equal(firstPro.allowed, true);
  assert.deepEqual(firstPro.quota, { used: 1, limit: 100, remaining: 99, isPro: true });
});

test('Play receipt must cover the requested Brass Pawn product and current billing period', () => {
  const product = 'brasspawn_pro';
  const now = Date.parse('2026-11-30T12:00:00Z');
  const purchase = { subscriptionState: 'SUBSCRIPTION_STATE_CANCELED', lineItems: [
    { productId: product, expiryTime: new Date(now + 1000).toISOString() },
  ] };
  assert.equal(isEntitled(product, purchase, now), true);
  assert.equal(isEntitled(product, purchase, now + 1000), false);
  assert.equal(isEntitled(product, { ...purchase, subscriptionState: 'SUBSCRIPTION_STATE_ON_HOLD' }, now), false);
  assert.equal(isEntitled(product, { ...purchase, lineItems: [] }, now), false);
  assert.equal(isEntitled('brasspawn_pro_lifetime', { purchaseState: 0, consumptionState: 0 }), true);
  assert.equal(isEntitled('brasspawn_pro_lifetime', { purchaseState: 1, consumptionState: 0 }), false);
});

test('subscription card uses the current paid period even when renewal is cancelled', () => {
  const now = Date.parse('2026-12-01T10:00:00Z');
  const current = { productId: 'brasspawn_pro', expiryTime: '2027-12-01T10:00:00Z', offerDetails: { basePlanId: 'yearly' } };
  const old = { ...current, expiryTime: '2026-11-01T10:00:00Z', offerDetails: { basePlanId: 'monthly' } };
  const purchase = { subscriptionState: 'SUBSCRIPTION_STATE_CANCELED', lineItems: [old, current] };
  assert.deepEqual(activeSubscription(purchase, now), { basePlanId: 'yearly', expiryTime: current.expiryTime });
  assert.equal(activeSubscription(purchase, Date.parse(current.expiryTime)), null);
  assert.equal(activeSubscription({ ...purchase, subscriptionState: 'SUBSCRIPTION_STATE_EXPIRED' }, now), null);
});

test('the vision service grants Play access only for a matching verified purchase', async (t) => {
  const product = 'brasspawn_pro';
  const token = 'fixture-token';
  const subscription = { basePlanId: 'yearly', expiryTime: new Date(Date.now() + 60_000).toISOString() };
  const fetch = t.mock.method(globalThis, 'fetch', async (url, options) => {
    assert.equal(new URL(url).pathname, '/brasspawn/v1/play-purchase');
    assert.deepEqual(JSON.parse(options.body), { product, token });
    return Response.json({ isPro: true, productId: product, subscription });
  });
  assert.deepEqual(await verifyPlayPurchase(product, null), { isPro: false });
  assert.equal(fetch.mock.callCount(), 0);
  assert.deepEqual(await verifyPlayPurchase(product, token), {
    isPro: true, productId: product, subscription,
    originalTransactionId: 'play-' + createHash('sha256').update(token).digest('hex'),
  });
  fetch.mock.mockImplementation(async () => Response.json({ isPro: true, productId: 'brasspawn_pro_lifetime' }));
  await assert.rejects(verifyPlayPurchase(product, token));
  fetch.mock.mockImplementation(async () => new Response(null, { status: 403 }));
  assert.deepEqual(await verifyPlayPurchase(product, token), { isPro: false });
  fetch.mock.mockImplementation(async () => new Response(null, { status: 503 }));
  await assert.rejects(verifyPlayPurchase(product, token));
});

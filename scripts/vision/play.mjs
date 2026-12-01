import { createHash } from 'node:crypto';

// Only the purchase verifier on the application server has Google credentials.
const verifierURL = 'https://api.arte-soft.com/brasspawn/v1/play-purchase';

export async function verifyPlayPurchase(product, token) {
  if (!['brasspawn_pro', 'brasspawn_pro_lifetime'].includes(product) ||
      typeof token !== 'string' || !/^[A-Za-z0-9_.:=-]{1,2048}$/.test(token)) {
    return { isPro: false };
  }
  const response = await fetch(verifierURL, {
    method: 'POST', redirect: 'error', signal: AbortSignal.timeout(12_000),
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ product, token }),
  });
  if (response.status === 403) return { isPro: false };
  if (!response.ok) throw new Error('Play purchase verification unavailable');
  const result = await response.json();
  if (result.isPro !== true || result.productId !== product ||
      (product === 'brasspawn_pro' && !(Date.parse(result.subscription?.expiryTime) > Date.now()))) {
    throw new Error('Invalid response from Play purchase verifier');
  }
  return {
    isPro: true, productId: product, subscription: result.subscription ?? null,
    originalTransactionId: 'play-' + createHash('sha256').update(token).digest('hex'),
  };
}

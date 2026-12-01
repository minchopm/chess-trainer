import { createSign } from 'node:crypto';
import { readFile } from 'node:fs/promises';

const PACKAGE = 'com.artesoft.brasspawn';
const PRO = 'brasspawn_pro';
const LIFETIME = 'brasspawn_pro_lifetime';
const OAUTH = 'https://oauth2.googleapis.com/token';
let access;

async function accessToken() {
  if (access?.expires > Date.now() + 60_000) return access.token;
  const credential = JSON.parse(await readFile(process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON_PATH, 'utf8'));
  const now = Math.floor(Date.now() / 1000);
  const encode = (v) => Buffer.from(JSON.stringify(v)).toString('base64url');
  const header = encode({ alg: 'RS256', typ: 'JWT' });
  const body = encode({ iss: credential.client_email, scope: 'https://www.googleapis.com/auth/androidpublisher',
    aud: OAUTH, iat: now, exp: now + 3600 });
  const unsigned = header + '.' + body;
  const signature = createSign('RSA-SHA256').update(unsigned).sign(credential.private_key, 'base64url');
  const result = await fetch(OAUTH, { method: 'POST', signal: AbortSignal.timeout(8000), body: new URLSearchParams({
    grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: unsigned + '.' + signature,
  }) });
  if (!result.ok) throw new Error('Play authorization unavailable');
  const json = await result.json();
  if (!json.access_token) throw new Error('Play authorization unavailable');
  access = { token: json.access_token, expires: Date.now() + Number(json.expires_in) * 1000 };
  return access.token;
}

export function activeSubscription(purchase, now = Date.now()) {
  const states = ['SUBSCRIPTION_STATE_ACTIVE', 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD', 'SUBSCRIPTION_STATE_CANCELED'];
  if (!states.includes(purchase.subscriptionState)) return null;
  const item = purchase.lineItems?.find(line => line.productId === PRO && Date.parse(line.expiryTime) > now);
  if (!item) return null;
  return { basePlanId: item.offerDetails?.basePlanId ?? null, expiryTime: item.expiryTime };
}

export function isEntitled(product, purchase, now = Date.now()) {
  if (product === LIFETIME) return purchase.purchaseState === 0 && purchase.consumptionState === 0;
  return product === PRO && activeSubscription(purchase, now) !== null;
}

export async function verifyPlayPurchase(product, token) {
  if (![LIFETIME, PRO].includes(product) || typeof token !== 'string' || !/^[A-Za-z0-9_.:=-]{1,2048}$/.test(token)) {
    return { isPro: false };
  }
  const path = product === LIFETIME ? 'products/' + LIFETIME : 'subscriptionsv2';
  const response = await fetch('https://androidpublisher.googleapis.com/androidpublisher/v3/applications/' +
    PACKAGE + '/purchases/' + path + '/tokens/' + encodeURIComponent(token), {
    signal: AbortSignal.timeout(8000), headers: { Authorization: 'Bearer ' + await accessToken() },
  });
  if ([400, 404, 410].includes(response.status)) return { isPro: false };
  if (!response.ok) throw new Error('Play purchase verification unavailable');
  const purchase = await response.json();
  if (!isEntitled(product, purchase)) return { isPro: false };
  return { isPro: true, productId: product, subscription: product === PRO ? activeSubscription(purchase) : null };
}

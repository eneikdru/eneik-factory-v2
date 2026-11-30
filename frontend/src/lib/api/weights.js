/**
 * Fetch the tier hierarchy with computed effective weights.
 *
 * @param {object} [options]
 * @param {string} [options.tier] optional tier filter (T1|T2|T3)
 * @param {AbortSignal} [options.signal]
 * @returns {Promise<{tiers: Array<{id: string, label: string, ceiling: number, entities: Array<{id: string, label: string, baseWeight: number, effectiveWeight: number}>}>}>}
 */
export async function fetchWeights(options = {}) {
  const params = new URLSearchParams();
  if (options.tier) params.set('tier', options.tier);
  const qs = params.toString();
  const url = `/api/weights${qs ? '?' + qs : ''}`;

  const response = await fetch(url, {
    method: 'GET',
    headers: { Accept: 'application/json' },
    signal: options.signal
  });

  if (!response.ok) {
    throw new Error(`Request failed with status ${response.status}`);
  }

  const data = await response.json();
  if (!data || !Array.isArray(data.tiers)) {
    throw new Error('Malformed response: missing tiers array');
  }
  return data;
}

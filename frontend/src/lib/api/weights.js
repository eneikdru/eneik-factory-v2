/**
 * Fetches the tier hierarchy with computed effective weights.
 *
 * @param {{ signal?: AbortSignal, fetchImpl?: typeof fetch }} [options]
 * @returns {Promise<{ tiers: Array<{ id: string, label: string, ceiling: number, entities: Array<{ id: string, label: string, baseWeight: number, effectiveWeight: number }> }> }>}
 */
export async function fetchWeights(options = {}) {
  const fetchImpl = options.fetchImpl || fetch;
  const response = await fetchImpl('/api/weights', {
    method: 'GET',
    headers: { Accept: 'application/json' },
    signal: options.signal
  });

  if (!response.ok) {
    throw new Error(`Weight request failed with status ${response.status}`);
  }

  const payload = await response.json();
  if (!payload || !Array.isArray(payload.tiers)) {
    throw new Error('Weight response is malformed');
  }

  return payload;
}

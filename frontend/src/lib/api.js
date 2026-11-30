const BASE = '/api';

/**
 * Fetch the tier hierarchy with per-tier ceilings and per-entity effective weights.
 * @param {string} tierFilter - optional tier filter (e.g. 'T3'); empty string means all.
 * @param {AbortSignal} [signal]
 * @returns {Promise<{tiers: Array<{id: string, ceiling: number, entities: Array<{id: string, effectiveWeight: number}>}>}>}
 */
export async function fetchTierHierarchy(tierFilter, signal) {
  const params = new URLSearchParams();
  if (tierFilter) {
    params.set('tier', tierFilter);
  }
  const query = params.toString();
  const url = `${BASE}/weights/tiers${query ? `?${query}` : ''}`;
  const response = await fetch(url, { signal, headers: { Accept: 'application/json' } });
  if (!response.ok) {
    throw new Error(`Request failed with status ${response.status}`);
  }
  return response.json();
}

/**
 * API client for the weight inspector.
 *
 * Contract (assumed; documented in PR summary):
 *   GET /api/weights?tier=<all|T1|T2|T3>
 *   -> {
 *        tiers: [
 *          { id: 'T3', ceiling: 8.0, baseWeight: 5.0 },
 *          { id: 'T2', ceiling: 4.0, baseWeight: 2.5 },
 *          { id: 'T1', ceiling: 1.5, baseWeight: 1.0 }
 *        ],
 *        entities: [
 *          { id: 'ENT-001', tier: 'T3', effectiveWeight: 6.4 },
 *          ...
 *        ]
 *      }
 *
 * The client is intentionally tolerant: it normalizes numeric fields to
 * `Number` so downstream comparisons are type-safe (JSON has no canonical
 * numeric type).
 */

const DEFAULT_TIMEOUT_MS = 15000;

/**
 * @typedef {{ id: string, ceiling: number, baseWeight: number }} Tier
 * @typedef {{ id: string, tier: string, effectiveWeight: number }} Entity
 * @typedef {{ tiers: Tier[], entities: Entity[] }} InspectorData
 */

/**
 * @param {unknown} value
 * @returns {number}
 */
function toNumber(value) {
  const n = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(n) ? n : 0;
}

/**
 * @param {any} raw
 * @returns {InspectorData}
 */
export function normalizeInspectorData(raw) {
  const tiers = Array.isArray(raw?.tiers)
    ? raw.tiers.map((t) => ({
        id: String(t.id),
        ceiling: toNumber(t.ceiling),
        baseWeight: toNumber(t.baseWeight)
      }))
    : [];
  const entities = Array.isArray(raw?.entities)
    ? raw.entities.map((e) => ({
        id: String(e.id),
        tier: String(e.tier),
        effectiveWeight: toNumber(e.effectiveWeight)
      }))
    : [];
  return { tiers, entities };
}

/**
 * Fetch inspector data for the given tier filter.
 *
 * @param {{ tier?: string, signal?: AbortSignal, fetchImpl?: typeof fetch }} [opts]
 * @returns {Promise<InspectorData>}
 */
export async function fetchInspectorData(opts = {}) {
  const tier = opts.tier && opts.tier !== 'all' ? opts.tier : 'all';
  const fetchImpl = opts.fetchImpl || fetch;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), DEFAULT_TIMEOUT_MS);

  if (opts.signal) {
    if (opts.signal.aborted) controller.abort();
    else opts.signal.addEventListener('abort', () => controller.abort(), { once: true });
  }

  try {
    const res = await fetchImpl(`/api/weights?tier=${encodeURIComponent(tier)}`, {
      method: 'GET',
      headers: { Accept: 'application/json' },
      signal: controller.signal
    });
    if (!res.ok) {
      throw new Error(`Request failed with status ${res.status}`);
    }
    const raw = await res.json();
    return normalizeInspectorData(raw);
  } finally {
    clearTimeout(timeout);
  }
}

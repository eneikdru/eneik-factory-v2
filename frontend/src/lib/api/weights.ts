export type TierId = 'T3' | 'T2' | 'T1';

export interface Tier {
  id: TierId;
  label: string;
  baseWeight: number;
  ceiling: number;
}

export interface EntityWeight {
  id: string;
  tier: TierId;
  effectiveWeight: number;
}

export interface WeightInspectorResponse {
  tiers: Tier[];
  entities: EntityWeight[];
}

export interface FetchOptions {
  signal?: AbortSignal;
  fetchImpl?: typeof fetch;
}

const DEFAULT_ENDPOINT = '/api/weights/inspector';

export async function fetchWeightInspector(
  options: FetchOptions = {}
): Promise<WeightInspectorResponse> {
  const doFetch = options.fetchImpl ?? fetch;
  const response = await doFetch(DEFAULT_ENDPOINT, {
    method: 'GET',
    headers: { Accept: 'application/json' },
    signal: options.signal
  });

  if (!response.ok) {
    throw new Error(`Weight inspector request failed (HTTP ${response.status})`);
  }

  const payload = (await response.json()) as WeightInspectorResponse;
  if (!payload || !Array.isArray(payload.tiers) || !Array.isArray(payload.entities)) {
    throw new Error('Weight inspector response is malformed');
  }
  return payload;
}

export function groupEntitiesByTier(
  tiers: Tier[],
  entities: EntityWeight[]
): Array<{ tier: Tier; entities: EntityWeight[] }> {
  const order: TierId[] = ['T3', 'T2', 'T1'];
  const sortedTiers = [...tiers].sort(
    (a, b) => order.indexOf(a.id) - order.indexOf(b.id)
  );
  return sortedTiers.map((tier) => ({
    tier,
    entities: entities
      .filter((entity) => entity.tier === tier.id)
      .sort((a, b) => b.effectiveWeight - a.effectiveWeight)
  }));
}

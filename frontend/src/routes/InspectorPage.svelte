<script>
  import { onMount } from 'svelte';
  import { fetchInspectorData } from '../lib/api.js';

  /** @type {'all'|'T1'|'T2'|'T3'} */
  let tierFilter = 'all';
  /** @type {import('../lib/api.js').InspectorData | null} */
  let data = null;
  let loading = false;
  /** @type {string | null} */
  let error = null;
  /** @type {AbortController | null} */
  let inflight = null;

  const TIER_ORDER = ['T3', 'T2', 'T1'];

  async function load() {
    if (inflight) inflight.abort();
    inflight = new AbortController();
    loading = true;
    error = null;
    try {
      const result = await fetchInspectorData({
        tier: tierFilter,
        signal: inflight.signal
      });
      data = result;
    } catch (e) {
      if (e && e.name === 'AbortError') return;
      error = e instanceof Error ? e.message : 'Unknown error';
    } finally {
      loading = false;
    }
  }

  function onFilterChange(event) {
    tierFilter = /** @type {HTMLSelectElement} */ (event.currentTarget).value;
    load();
  }

  function retry() {
    load();
  }

  onMount(() => {
    load();
    return () => {
      if (inflight) inflight.abort();
    };
  });

  /**
   * @param {string} tierId
   * @returns {import('../lib/api.js').Entity[]}
   */
  function entitiesForTier(tierId) {
    if (!data) return [];
    return data.entities
      .filter((e) => e.tier === tierId)
      .sort((a, b) => b.effectiveWeight - a.effectiveWeight);
  }

  /**
   * @param {string} tierId
   * @returns {import('../lib/api.js').Tier | undefined}
   */
  function tierMeta(tierId) {
    return data?.tiers.find((t) => t.id === tierId);
  }

  /**
   * @param {number} value
   * @returns {string}
   */
  function fmt(value) {
    return Number.isFinite(value) ? value.toFixed(2) : '—';
  }
</script>

<svelte:head>
  <title>Weight Inspector</title>
</svelte:head>

<main class="inspector" aria-labelledby="inspector-title">
  <header class="inspector__header">
    <h1 id="inspector-title">Weight Inspector</h1>
    <p class="inspector__lede">
      Tier hierarchy and computed effective weights. T3 outranks T2, and T2 outranks T1.
    </p>
  </header>

  <form class="inspector__controls" on:submit|preventDefault={load}>
    <label class="field" for="tier-filter">Tier filter</label>
    <select
      id="tier-filter"
      name="tier"
      bind:value={tierFilter}
      on:change={onFilterChange}
      disabled={loading}
    >
      <option value="all">All tiers</option>
      <option value="T3">T3 only</option>
      <option value="T2">T2 only</option>
      <option value="T1">T1 only</option>
    </select>
    <button type="submit" class="btn" disabled={loading}>
      {loading ? 'Refreshing…' : 'Refresh'}
    </button>
  </form>

  {#if loading}
    <div class="status" role="status" aria-live="polite">
      <span class="spinner" aria-hidden="true"></span>
      <span>Loading weights…</span>
    </div>
  {/if}

  {#if error}
    <div class="error" role="alert">
      <p><strong>Could not load weights.</strong> {error}</p>
      <button type="button" class="btn btn--danger" on:click={retry}>Retry</button>
    </div>
  {/if}

  {#if data && !error}
    <section class="tiers" aria-label="Tier hierarchy">
      {#each TIER_ORDER as tierId (tierId)}
        {@const meta = tierMeta(tierId)}
        {@const items = entitiesForTier(tierId)}
        {#if meta && (tierFilter === 'all' || tierFilter === tierId)}
          <article class="tier tier--{tierId.toLowerCase()}" aria-labelledby="tier-{tierId}-title">
            <header class="tier__header">
              <h2 id="tier-{tierId}-title" class="tier__title">{tierId}</h2>
              <dl class="tier__meta">
                <div>
                  <dt>Base</dt>
                  <dd>{fmt(meta.baseWeight)}</dd>
                </div>
                <div>
                  <dt>Ceiling</dt>
                  <dd>{fmt(meta.ceiling)}</dd>
                </div>
                <div>
                  <dt>Entities</dt>
                  <dd>{items.length}</dd>
                </div>
              </dl>
            </header>

            {#if items.length === 0}
              <p class="tier__empty">No entities in this tier.</p>
            {:else}
              <table class="entities">
                <caption class="visually-hidden">{tierId} entities and effective weights</caption>
                <thead>
                  <tr>
                    <th scope="col">Entity</th>
                    <th scope="col" class="num">Effective weight</th>
                  </tr>
                </thead>
                <tbody>
                  {#each items as entity (entity.id)}
                    <tr>
                      <th scope="row">{entity.id}</th>
                      <td class="num">{fmt(entity.effectiveWeight)}</td>
                    </tr>
                  {/each}
                </tbody>
              </table>
            {/if}
          </article>
        {/if}
      {/each}
    </section>
  {/if}
</main>

<style>
  .inspector {
    max-width: 72rem;
    margin: 0 auto;
    padding: var(--space-5) var(--space-4);
  }

  .inspector__header {
    margin-bottom: var(--space-5);
  }

  .inspector__header h1 {
    font-size: var(--text-xl);
    margin: 0 0 var(--space-2);
  }

  .inspector__lede {
    margin: 0;
    color: var(--color-text-muted);
    font-size: var(--text-sm);
  }

  .inspector__controls {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--space-3);
    margin-bottom: var(--space-5);
    padding: var(--space-3);
    background: var(--color-surface);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-md);
  }

  .field {
    font-size: var(--text-sm);
    font-weight: 600;
  }

  select {
    font: inherit;
    padding: var(--space-2) var(--space-3);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-sm);
    background: var(--color-bg);
    color: var(--color-text);
    min-height: 2.5rem;
  }

  .btn {
    padding: var(--space-2) var(--space-4);
    border: 1px solid var(--color-accent);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    border-radius: var(--radius-sm);
    min-height: 2.5rem;
    font-weight: 600;
  }

  .btn:disabled {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .btn--danger {
    background: var(--color-danger);
    border-color: var(--color-danger);
  }

  .status {
    display: flex;
    align-items: center;
    gap: var(--space-2);
    padding: var(--space-3);
    color: var(--color-text-muted);
  }

  .spinner {
    width: 1rem;
    height: 1rem;
    border: 2px solid var(--color-border);
    border-top-color: var(--color-accent);
    border-radius: 50%;
    animation: spin 0.8s linear infinite;
  }

  @keyframes spin {
    to { transform: rotate(360deg); }
  }

  @media (prefers-reduced-motion: reduce) {
    .spinner { animation: none; }
  }

  .error {
    padding: var(--space-3);
    background: var(--color-danger-bg);
    border: 1px solid var(--color-danger);
    border-radius: var(--radius-md);
    color: var(--color-danger);
    margin-bottom: var(--space-4);
  }

  .error p { margin: 0 0 var(--space-2); }

  .tiers {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(18rem, 1fr));
    gap: var(--space-4);
  }

  .tier {
    background: var(--color-bg);
    border: 1px solid var(--color-border);
    border-top: 4px solid var(--color-border);
    border-radius: var(--radius-md);
    padding: var(--space-4);
    box-shadow: var(--shadow-sm);
    min-width: 0;
  }

  .tier--t3 { border-top-color: var(--tier-t3); }
  .tier--t2 { border-top-color: var(--tier-t2); }
  .tier--t1 { border-top-color: var(--tier-t1); }

  .tier__header {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    justify-content: space-between;
    gap: var(--space-2);
    margin-bottom: var(--space-3);
  }

  .tier__title {
    margin: 0;
    font-size: var(--text-lg);
  }

  .tier__meta {
    display: flex;
    gap: var(--space-3);
    margin: 0;
    font-size: var(--text-sm);
    color: var(--color-text-muted);
  }

  .tier__meta div { display: flex; gap: var(--space-1); }
  .tier__meta dt { margin: 0; }
  .tier__meta dd { margin: 0; font-family: var(--font-mono); color: var(--color-text); }

  .tier__empty {
    margin: 0;
    color: var(--color-text-muted);
    font-size: var(--text-sm);
  }

  .entities {
    width: 100%;
    border-collapse: collapse;
    font-size: var(--text-sm);
  }

  .entities th,
  .entities td {
    text-align: left;
    padding: var(--space-2) var(--space-1);
    border-bottom: 1px solid var(--color-border);
  }

  .entities thead th {
    font-weight: 600;
    color: var(--color-text-muted);
  }

  .entities tbody th {
    font-weight: 500;
    font-family: var(--font-mono);
  }

  .entities .num {
    text-align: right;
    font-family: var(--font-mono);
    font-variant-numeric: tabular-nums;
  }

  .visually-hidden {
    position: absolute;
    width: 1px;
    height: 1px;
    padding: 0;
    margin: -1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
    border: 0;
  }

  @media (max-width: 480px) {
    .inspector { padding: var(--space-4) var(--space-3); }
    .tiers { grid-template-columns: 1fr; }
    .inspector__controls { flex-direction: column; align-items: stretch; }
    .tier__header { flex-direction: column; align-items: flex-start; }
    .tier__meta { flex-wrap: wrap; }
    .entities th,
    .entities td { padding: var(--space-2) var(--space-1); }
  }
</style>

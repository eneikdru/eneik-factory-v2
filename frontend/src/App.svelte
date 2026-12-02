<script>
  import { onMount } from 'svelte';

  /** @typedef {{ id: string, label: string, effectiveWeight: number }} Entity */
  /** @typedef {{ tier: string, ceiling: number, entities: Entity[] }} TierGroup */

  /** @type {TierGroup[]} */
  let tiers = [];
  let loading = true;
  /** @type {string | null} */
  let error = null;
  let lastRequestedFilter = 'all';
  let activeFilter = 'all';

  const filters = [
    { id: 'all', label: 'All tiers' },
    { id: 'T3', label: 'T3 only' },
    { id: 'T2', label: 'T2 only' },
    { id: 'T1', label: 'T1 only' }
  ];

  /**
   * Fetch tier groups from the read-only inspector endpoint.
   * @param {string} filter
   */
  async function loadTiers(filter) {
    lastRequestedFilter = filter;
    loading = true;
    error = null;

    try {
      const response = await fetch(`/api/inspector/tiers?tier=${encodeURIComponent(filter)}`, {
        headers: { Accept: 'application/json' }
      });

      if (!response.ok) {
        throw new Error(`Request failed with status ${response.status}`);
      }

      const payload = await response.json();
      tiers = Array.isArray(payload.tiers) ? payload.tiers : [];
      activeFilter = filter;
    } catch (cause) {
      error = cause instanceof Error ? cause.message : 'Unknown error while loading tiers';
      tiers = [];
    } finally {
      loading = false;
    }
  }

  /** @param {Event} event */
  function onFilterChange(event) {
    const target = /** @type {HTMLSelectElement} */ (event.currentTarget);
    loadTiers(target.value);
  }

  function retry() {
    loadTiers(lastRequestedFilter);
  }

  onMount(() => {
    loadTiers(lastRequestedFilter);
  });
</script>

<header class="page-header">
  <h1>Weight Inspector</h1>
  <p class="lede">
    Tier hierarchy with declared ceilings and computed effective weights. T3 outranks T2,
    and T2 outranks T1.
  </p>
</header>

<main>
  <section class="controls" aria-label="Inspector filters">
    <label for="tier-filter">Filter by tier</label>
    <select id="tier-filter" value={activeFilter} on:change={onFilterChange} disabled={loading}>
      {#each filters as filter (filter.id)}
        <option value={filter.id}>{filter.label}</option>
      {/each}
    </select>
  </section>

  {#if loading}
    <div class="status" role="status" aria-live="polite">
      <span class="spinner" aria-hidden="true"></span>
      <span>Loading tier weights…</span>
    </div>
  {:else if error}
    <div class="status status-error" role="alert" aria-live="assertive">
      <p>Could not load tier weights: {error}</p>
      <button type="button" on:click={retry}>Retry</button>
    </div>
  {:else if tiers.length === 0}
    <p class="status" role="status">No tiers match the current filter.</p>
  {:else}
    <div class="tier-list">
      {#each tiers as tier (tier.tier)}
        <section class="tier-group" aria-labelledby={`tier-${tier.tier}-heading`}>
          <h2 id={`tier-${tier.tier}-heading`}>
            {tier.tier}
            <span class="ceiling">ceiling {tier.ceiling.toFixed(1)}</span>
          </h2>

          <table>
            <caption class="visually-hidden">
              Entities in tier {tier.tier} with their computed effective weights
            </caption>
            <thead>
              <tr>
                <th scope="col">Entity</th>
                <th scope="col">Effective weight</th>
              </tr>
            </thead>
            <tbody>
              {#each tier.entities as entity (entity.id)}
                <tr>
                  <th scope="row">{entity.label}</th>
                  <td>{entity.effectiveWeight.toFixed(2)}</td>
                </tr>
              {/each}
            </tbody>
          </table>
        </section>
      {/each}
    </div>
  {/if}
</main>

<style>
  header.page-header {
    padding: var(--space-4) var(--space-3) var(--space-2);
    border-bottom: 1px solid var(--color-border);
  }

  h1 {
    margin: 0 0 var(--space-2);
    font-size: var(--font-size-xl);
    line-height: var(--line-height-base);
  }

  .lede {
    margin: 0;
    color: var(--color-text-muted);
    font-size: var(--font-size-sm);
    max-width: 60ch;
  }

  main {
    padding: var(--space-3);
    max-width: 60rem;
    margin: 0 auto;
  }

  .controls {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--space-2);
    margin-bottom: var(--space-4);
  }

  .controls label {
    font-size: var(--font-size-sm);
    color: var(--color-text-muted);
  }

  .controls select {
    min-height: 2.75rem;
    padding: var(--space-1) var(--space-2);
    font-family: inherit;
    font-size: var(--font-size-base);
    color: var(--color-text);
    background: var(--color-surface);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-sm);
  }

  .controls select:focus-visible,
  .status-error button:focus-visible {
    outline: 0.1875rem solid var(--color-accent);
    outline-offset: 0.125rem;
  }

  .status {
    display: flex;
    align-items: center;
    gap: var(--space-2);
    padding: var(--space-3);
    background: var(--color-surface-muted);
    border-radius: var(--radius-sm);
  }

  .status-error {
    flex-direction: column;
    align-items: flex-start;
    color: var(--color-danger);
  }

  .status-error button {
    min-height: 2.75rem;
    padding: var(--space-1) var(--space-3);
    font-family: inherit;
    font-size: var(--font-size-base);
    color: var(--color-surface);
    background: var(--color-accent);
    border: none;
    border-radius: var(--radius-sm);
    cursor: pointer;
  }

  .status-error p {
    margin: 0;
  }

  .spinner {
    width: 1rem;
    height: 1rem;
    border: 0.125rem solid var(--color-border);
    border-top-color: var(--color-accent);
    border-radius: 50%;
    animation: spin 0.8s linear infinite;
  }

  @keyframes spin {
    to {
      transform: rotate(360deg);
    }
  }

  .tier-list {
    display: flex;
    flex-direction: column;
    gap: var(--space-4);
  }

  .tier-group {
    background: var(--color-surface-muted);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-sm);
    padding: var(--space-3);
  }

  .tier-group h2 {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    gap: var(--space-2);
    margin: 0 0 var(--space-2);
    font-size: var(--font-size-lg);
    line-height: var(--line-height-base);
  }

  .ceiling {
    font-size: var(--font-size-sm);
    font-weight: 400;
    color: var(--color-text-muted);
  }

  table {
    width: 100%;
    border-collapse: collapse;
    background: var(--color-surface);
    table-layout: fixed;
  }

  th,
  td {
    text-align: left;
    padding: var(--space-2);
    border-bottom: 1px solid var(--color-border);
    font-size: var(--font-size-base);
    overflow-wrap: anywhere;
  }

  td {
    font-variant-numeric: tabular-nums;
  }

  tbody tr:last-child th,
  tbody tr:last-child td {
    border-bottom: none;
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

  @media (max-width: 48rem) {
    main {
      padding: var(--space-2);
    }

    .tier-group {
      padding: var(--space-2);
    }

    table,
    thead,
    tbody,
    tr,
    th,
    td {
      display: block;
      width: 100%;
    }

    table {
      table-layout: auto;
    }

    thead {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
    }

    tbody tr {
      border-bottom: 1px solid var(--color-border);
      padding: var(--space-2) 0;
    }

    tbody tr:last-child {
      border-bottom: none;
    }

    th,
    td {
      border-bottom: none;
      padding: var(--space-1) 0;
      overflow-wrap: anywhere;
    }

    td::before {
      content: "Effective weight: ";
      color: var(--color-text-muted);
      font-size: var(--font-size-sm);
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .spinner {
      animation: none;
    }
  }
</style>

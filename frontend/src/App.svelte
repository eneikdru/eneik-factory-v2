<script>
  import { onMount } from 'svelte';
  import Board from './components/Board.svelte';

  /** @typedef {{ id: string, label: string, effectiveWeight: number }} Entity */
  /** @typedef {{ tier: string, ceiling: number, entities: Entity[] }} TierGroup */

  /** @type {TierGroup[]} */
  let tiers = [];
  let loading = true;
  /** @type {string | null} */
  let error = null;
  let lastRequestedFilter = 'all';
  let activeRequestId = 0;

  const filters = [
    { id: 'all', label: 'All tiers' },
    { id: 'T3', label: 'T3 only' },
    { id: 'T2', label: 'T2 only' },
    { id: 'T1', label: 'T1 only' }
  ];

  /**
   * Fetch tier groups from the read-only inspector endpoint.
   * Preserves lastRequestedFilter across failures for retry.
   * @param {string} filter
   */
  async function loadTiers(filter) {
    const requestId = ++activeRequestId;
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
      if (requestId !== activeRequestId) {
        return;
      }
      tiers = Array.isArray(payload.tiers) ? payload.tiers : [];
    } catch (cause) {
      if (requestId !== activeRequestId) {
        return;
      }
      error = cause instanceof Error ? cause.message : 'Unknown error while loading tiers';
      tiers = [];
    } finally {
      if (requestId === activeRequestId) {
        loading = false;
      }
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
    <select
      id="tier-filter"
      value={lastRequestedFilter}
      on:change={onFilterChange}
      disabled={loading}
    >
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
    <Board {tiers} />
  {/if}
</main>

<style>
  header.page-header {
    padding: var(--space-4) var(--space-3) var(--space-2);
    border-bottom: 1px solid var(--color-border);
    box-sizing: border-box;
    max-width: 100%;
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
    width: 100%;
    box-sizing: border-box;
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
    max-width: 100%;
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
    box-sizing: border-box;
  }

  .status-error {
    flex-direction: column;
    align-items: flex-start;
    color: var(--color-danger);
  }

  .status-error p {
    margin: 0;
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

  .spinner {
    width: 1rem;
    height: 1rem;
    flex-shrink: 0;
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

  @media (max-width: 48rem) {
    header.page-header {
      padding: var(--space-3) var(--space-2) var(--space-2);
    }

    main {
      padding: var(--space-2);
    }
  }
</style>

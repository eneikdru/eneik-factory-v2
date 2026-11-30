<script>
  import { onMount } from 'svelte';
  import { fetchTierHierarchy } from '../lib/api.js';

  const TIER_ORDER = ['T3', 'T2', 'T1'];

  let tierFilter = '';
  let tiers = [];
  let loading = false;
  let error = null;
  let controller = null;

  async function load() {
    if (controller) {
      controller.abort();
    }
    controller = new AbortController();
    loading = true;
    error = null;
    try {
      const data = await fetchTierHierarchy(tierFilter, controller.signal);
      tiers = sortTiers(data.tiers || []);
    } catch (err) {
      if (err.name !== 'AbortError') {
        error = err.message || 'Failed to load tier hierarchy.';
      }
    } finally {
      loading = false;
    }
  }

  function sortTiers(list) {
    return [...list].sort((a, b) => {
      const ai = TIER_ORDER.indexOf(a.id);
      const bi = TIER_ORDER.indexOf(b.id);
      return (ai === -1 ? 99 : ai) - (bi === -1 ? 99 : bi);
    });
  }

  function onFilterChange(event) {
    tierFilter = event.target.value;
    load();
  }

  function retry() {
    load();
  }

  onMount(load);
</script>

<section aria-labelledby="inspector-heading">
  <header class="inspector-header">
    <h1 id="inspector-heading">Weight Inspector</h1>
    <p class="subtitle">Tier hierarchy and computed effective weights.</p>
  </header>

  <div class="controls">
    <label for="tier-filter">Filter by tier</label>
    <select id="tier-filter" value={tierFilter} on:change={onFilterChange}>
      <option value="">All tiers</option>
      <option value="T3">T3</option>
      <option value="T2">T2</option>
      <option value="T1">T1</option>
    </select>
  </div>

  {#if loading}
    <div class="status" role="status" aria-live="polite">
      <span class="spinner" aria-hidden="true"></span>
      Loading tier hierarchy…
    </div>
  {/if}

  {#if error}
    <div class="error" role="alert">
      <p>{error}</p>
      <button type="button" on:click={retry}>Retry</button>
    </div>
  {/if}

  {#if !loading && !error}
    {#if tiers.length === 0}
      <p class="empty">No tiers match the current filter.</p>
    {:else}
      <div class="tier-list">
        {#each tiers as tier (tier.id)}
          <article class="tier" aria-labelledby={`tier-${tier.id}-heading`}>
            <header class="tier-header">
              <h2 id={`tier-${tier.id}-heading`}>
                <span class={`tier-badge tier-${tier.id.toLowerCase()}`}>{tier.id}</span>
              </h2>
              <p class="ceiling">Ceiling: <strong>{tier.ceiling.toFixed(1)}</strong></p>
            </header>
            <ul class="entity-list">
              {#each tier.entities as entity (entity.id)}
                <li class="entity">
                  <span class="entity-id">{entity.id}</span>
                  <span class="entity-weight">
                    Effective weight: <strong>{entity.effectiveWeight.toFixed(2)}</strong>
                  </span>
                </li>
              {/each}
            </ul>
          </article>
        {/each}
      </div>
    {/if}
  {/if}
</section>

<style>
  section {
    display: flex;
    flex-direction: column;
    gap: var(--space-4);
  }

  .inspector-header h1 {
    font-size: var(--font-size-xl);
    margin: 0 0 var(--space-1) 0;
  }

  .subtitle {
    color: var(--color-text-muted);
    font-size: var(--font-size-sm);
    margin: 0;
  }

  .controls {
    display: flex;
    flex-direction: column;
    gap: var(--space-1);
    max-width: 20rem;
  }

  .controls label {
    font-size: var(--font-size-sm);
    color: var(--color-text-muted);
  }

  .controls select {
    font-size: var(--font-size-base);
    padding: var(--space-2);
    border: 1px solid var(--color-border);
    border-radius: 0.25rem;
    background: var(--color-bg);
    color: var(--color-text);
  }

  .status {
    display: flex;
    align-items: center;
    gap: var(--space-2);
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
    to {
      transform: rotate(360deg);
    }
  }

  .error {
    border: 1px solid var(--color-danger);
    color: var(--color-danger);
    padding: var(--space-3);
    border-radius: 0.25rem;
  }

  .error button {
    margin-top: var(--space-2);
    font-size: var(--font-size-base);
    padding: var(--space-2) var(--space-3);
    border: 1px solid var(--color-danger);
    background: var(--color-bg);
    color: var(--color-danger);
    border-radius: 0.25rem;
    cursor: pointer;
  }

  .empty {
    color: var(--color-text-muted);
  }

  .tier-list {
    display: flex;
    flex-direction: column;
    gap: var(--space-3);
  }

  .tier {
    background: var(--color-surface);
    border: 1px solid var(--color-border);
    border-radius: 0.5rem;
    padding: var(--space-3);
  }

  .tier-header {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    justify-content: space-between;
    gap: var(--space-2);
    margin-bottom: var(--space-2);
  }

  .tier-header h2 {
    margin: 0;
    font-size: var(--font-size-lg);
  }

  .tier-badge {
    display: inline-block;
    padding: var(--space-1) var(--space-2);
    border-radius: 0.25rem;
    color: var(--color-bg);
    font-size: var(--font-size-sm);
  }

  .tier-t3 {
    background: var(--color-tier-t3);
  }

  .tier-t2 {
    background: var(--color-tier-t2);
  }

  .tier-t1 {
    background: var(--color-tier-t1);
  }

  .ceiling {
    margin: 0;
    font-size: var(--font-size-sm);
    color: var(--color-text-muted);
  }

  .entity-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: var(--space-1);
  }

  .entity {
    display: flex;
    flex-wrap: wrap;
    justify-content: space-between;
    gap: var(--space-2);
    padding: var(--space-2);
    background: var(--color-bg);
    border: 1px solid var(--color-border);
    border-radius: 0.25rem;
  }

  .entity-id {
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    font-size: var(--font-size-sm);
  }

  .entity-weight {
    font-size: var(--font-size-sm);
    color: var(--color-text-muted);
  }

  @media (min-width: 48rem) {
    .tier-list {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(18rem, 1fr));
    }
  }
</style>

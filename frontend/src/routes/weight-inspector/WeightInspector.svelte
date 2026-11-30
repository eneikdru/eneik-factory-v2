<script>
  import { onMount } from 'svelte';
  import { fetchWeights } from '../../lib/api/weights.js';
  import TierGroup from '../../lib/components/TierGroup.svelte';
  import LoadingIndicator from '../../lib/components/LoadingIndicator.svelte';
  import ErrorRetry from '../../lib/components/ErrorRetry.svelte';

  /** @type {'idle' | 'loading' | 'ready' | 'error'} */
  let status = 'idle';
  /** @type {Array<any>} */
  let tiers = [];
  let errorMessage = '';
  let filter = '';
  let lastRequestedFilter = '';
  let controller = null;

  async function load() {
    if (controller) {
      controller.abort();
    }
    controller = new AbortController();
    status = 'loading';
    errorMessage = '';
    lastRequestedFilter = filter;
    try {
      const payload = await fetchWeights({ signal: controller.signal });
      tiers = payload.tiers;
      status = 'ready';
    } catch (err) {
      if (err && err.name === 'AbortError') {
        return;
      }
      errorMessage = err instanceof Error ? err.message : 'Unknown error';
      status = 'error';
    }
  }

  function retry() {
    filter = lastRequestedFilter;
    load();
  }

  onMount(load);

  $: visibleTiers = tiers
    .map((tier) => ({
      ...tier,
      entities: tier.entities.filter((entity) =>
        filter.trim() === ''
          ? true
          : entity.label.toLowerCase().includes(filter.trim().toLowerCase())
      )
    }))
    .filter((tier) => tier.entities.length > 0);
</script>

<div class="inspector">
  <header class="inspector-header">
    <h1>Weight Inspector</h1>
    <p class="subtitle">Tier hierarchy with computed effective weights.</p>
  </header>

  <div class="controls">
    <label for="entity-filter">Filter entities</label>
    <input
      id="entity-filter"
      type="search"
      bind:value={filter}
      placeholder="e.g. ENT-0"
      autocomplete="off"
    />
    <button type="button" class="refresh" on:click={load} disabled={status === 'loading'}>
      Refresh
    </button>
  </div>

  {#if status === 'loading'}
    <LoadingIndicator />
  {:else if status === 'error'}
    <ErrorRetry message={errorMessage} onRetry={retry} />
  {:else if status === 'ready'}
    {#if visibleTiers.length === 0}
      <p class="empty" role="status">No entities match the current filter.</p>
    {:else}
      <div class="tier-list">
        {#each visibleTiers as tier (tier.id)}
          <TierGroup {tier} />
        {/each}
      </div>
    {/if}
  {/if}
</div>

<style>
  .inspector {
    display: flex;
    flex-direction: column;
    gap: var(--space-4);
  }

  .inspector-header h1 {
    margin: 0 0 var(--space-1) 0;
    font-size: var(--font-size-xl);
  }

  .subtitle {
    margin: 0;
    color: var(--color-text-muted);
  }

  .controls {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--space-2);
  }

  .controls label {
    font-size: var(--font-size-sm);
    color: var(--color-text-muted);
  }

  .controls input {
    font: inherit;
    padding: var(--space-2) var(--space-3);
    border: var(--border-width) solid var(--color-border);
    border-radius: var(--radius-sm);
    min-width: 12rem;
  }

  .refresh {
    font: inherit;
    padding: var(--space-2) var(--space-4);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    border: none;
    border-radius: var(--radius-sm);
    cursor: pointer;
  }

  .refresh:disabled {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .tier-list {
    display: flex;
    flex-direction: column;
    gap: var(--space-4);
  }

  .empty {
    color: var(--color-text-muted);
  }

  @media (max-width: 375px) {
    .controls input {
      min-width: 0;
      width: 100%;
    }
  }
</style>

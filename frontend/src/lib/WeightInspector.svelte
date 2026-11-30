<script>
  import { onMount } from 'svelte';
  import { fetchWeights } from './api/weights.js';

  /** @type {'idle'|'loading'|'success'|'error'} */
  let status = 'idle';
  /** @type {Array<{id: string, label: string, ceiling: number, entities: Array<{id: string, label: string, baseWeight: number, effectiveWeight: number}>}>} */
  let tiers = [];
  /** @type {string} */
  let errorMessage = '';
  /** @type {string} */
  let activeTier = '';

  /** @type {AbortController|null} */
  let controller = null;

  async function load() {
    if (controller) controller.abort();
    controller = new AbortController();
    status = 'loading';
    errorMessage = '';
    try {
      const data = await fetchWeights({ tier: activeTier || undefined, signal: controller.signal });
      tiers = data.tiers;
      status = 'success';
    } catch (err) {
      if (err && err.name === 'AbortError') return;
      errorMessage = err && err.message ? err.message : 'Unknown error';
      status = 'error';
    }
  }

  function retry() {
    load();
  }

  function onFilterChange(event) {
    activeTier = event.currentTarget.value;
    load();
  }

  onMount(() => {
    load();
    return () => {
      if (controller) controller.abort();
    };
  });
</script>

<section aria-labelledby="inspector-heading">
  <header class="inspector-header">
    <h1 id="inspector-heading">Weight Inspector</h1>
    <p class="subtitle">Tier hierarchy with computed effective weights. T3 outranks T2, T2 outranks T1.</p>
  </header>

  <div class="controls">
    <label for="tier-filter">Filter by tier</label>
    <select id="tier-filter" value={activeTier} on:change={onFilterChange}>
      <option value="">All tiers</option>
      <option value="T3">T3</option>
      <option value="T2">T2</option>
      <option value="T1">T1</option>
    </select>
    <button type="button" class="refresh" on:click={retry} disabled={status === 'loading'}>
      Refresh
    </button>
  </div>

  {#if status === 'loading'}
    <div class="progress" role="status" aria-live="polite">
      <span class="spinner" aria-hidden="true"></span>
      <span>Loading weights…</span>
    </div>
  {/if}

  {#if status === 'error'}
    <div class="error" role="alert">
      <p>Could not load weights: {errorMessage}</p>
      <button type="button" on:click={retry}>Retry</button>
    </div>
  {/if}

  {#if status === 'success'}
    <div class="tiers">
      {#each tiers as tier (tier.id)}
        <article class="tier" aria-labelledby={`tier-${tier.id}`}>
          <header class="tier-header">
            <h2 id={`tier-${tier.id}`}>{tier.label}</h2>
            <span class="ceiling">Ceiling: {tier.ceiling.toFixed(1)}</span>
          </header>
          <ul class="entities">
            {#each tier.entities as entity (entity.id)}
              <li class="entity">
                <span class="entity-label">{entity.label}</span>
                <span class="entity-weights">
                  <span class="base">base {entity.baseWeight.toFixed(1)}</span>
                  <span class="effective">effective {entity.effectiveWeight.toFixed(2)}</span>
                </span>
              </li>
            {/each}
          </ul>
        </article>
      {/each}
    </div>
  {/if}
</section>

<style>
  section {
    display: flex;
    flex-direction: column;
    gap: var(--space-4);
  }

  .inspector-header h1 {
    margin: 0 0 var(--space-2) 0;
    font-size: var(--font-size-lg);
  }

  .subtitle {
    margin: 0;
    color: var(--color-muted);
    font-size: var(--font-size-sm);
  }

  .controls {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--space-2);
  }

  .controls label {
    font-size: var(--font-size-sm);
    color: var(--color-muted);
  }

  select,
  button {
    font: inherit;
    padding: var(--space-1) var(--space-2);
    border: 1px solid var(--color-border);
    border-radius: var(--radius);
    background: var(--color-bg);
    color: var(--color-fg);
  }

  button.refresh {
    background: var(--color-accent);
    color: var(--color-accent-fg);
    border-color: var(--color-accent);
    cursor: pointer;
  }

  button.refresh:disabled {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .progress {
    display: flex;
    align-items: center;
    gap: var(--space-2);
    color: var(--color-muted);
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
    background: var(--color-error-bg);
    color: var(--color-error-fg);
    padding: var(--space-3);
    border-radius: var(--radius);
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--space-2);
  }

  .error p {
    margin: 0;
  }

  .tiers {
    display: flex;
    flex-direction: column;
    gap: var(--space-3);
  }

  .tier {
    border: 1px solid var(--color-border);
    border-radius: var(--radius);
    padding: var(--space-3);
  }

  .tier-header {
    display: flex;
    flex-wrap: wrap;
    justify-content: space-between;
    align-items: baseline;
    gap: var(--space-2);
    margin-bottom: var(--space-2);
  }

  .tier-header h2 {
    margin: 0;
    font-size: var(--font-size-base);
  }

  .ceiling {
    font-family: var(--font-mono);
    font-size: var(--font-size-sm);
    color: var(--color-muted);
  }

  .entities {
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
    padding: var(--space-1) 0;
    border-bottom: 1px solid var(--color-border);
  }

  .entity:last-child {
    border-bottom: none;
  }

  .entity-weights {
    display: flex;
    gap: var(--space-2);
    font-family: var(--font-mono);
    font-size: var(--font-size-sm);
  }

  .base {
    color: var(--color-muted);
  }

  .effective {
    color: var(--color-fg);
    font-weight: 600;
  }

  @media (max-width: 480px) {
    .entity {
      flex-direction: column;
      align-items: flex-start;
    }
  }
</style>

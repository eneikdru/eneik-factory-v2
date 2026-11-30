<script lang="ts">
  import { onMount } from 'svelte';
  import {
    fetchWeightInspector,
    groupEntitiesByTier,
    type WeightInspectorResponse
  } from '../lib/api/weights';

  type Status = 'idle' | 'loading' | 'ready' | 'error';

  let status: Status = 'idle';
  let data: WeightInspectorResponse | null = null;
  let errorMessage = '';
  let lastFilter = '';
  let filterInput = '';
  let controller: AbortController | null = null;

  async function load(): Promise<void> {
    controller?.abort();
    controller = new AbortController();
    status = 'loading';
    errorMessage = '';
    try {
      const result = await fetchWeightInspector({ signal: controller.signal });
      data = result;
      status = 'ready';
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') {
        return;
      }
      errorMessage = err instanceof Error ? err.message : 'Unknown error';
      status = 'error';
    }
  }

  function applyFilter(): void {
    lastFilter = filterInput.trim();
  }

  function retry(): void {
    filterInput = lastFilter;
    void load();
  }

  onMount(() => {
    void load();
    return () => controller?.abort();
  });

  $: groups = data ? groupEntitiesByTier(data.tiers, data.entities) : [];
  $: visibleGroups = lastFilter
    ? groups.map((group) => ({
        tier: group.tier,
        entities: group.entities.filter((entity) =>
          entity.id.toLowerCase().includes(lastFilter.toLowerCase())
        )
      }))
    : groups;
</script>

<section class="inspector" aria-labelledby="inspector-title">
  <header class="inspector__header">
    <h1 id="inspector-title" class="inspector__title">Weight Inspector</h1>
    <p class="inspector__subtitle">
      Tier hierarchy and computed effective weights. T3 outranks T2, T2 outranks T1.
    </p>
  </header>

  <form
    class="inspector__filter"
    on:submit|preventDefault={applyFilter}
    aria-label="Filter entities"
  >
    <label class="inspector__label" for="entity-filter">Filter by entity ID</label>
    <div class="inspector__filter-row">
      <input
        id="entity-filter"
        class="inspector__input"
        type="text"
        bind:value={filterInput}
        placeholder="e.g. ENT-0"
        autocomplete="off"
      />
      <button class="inspector__button" type="submit">Apply</button>
    </div>
  </form>

  {#if status === 'loading'}
    <div class="inspector__status" role="status" aria-live="polite">
      <span class="inspector__spinner" aria-hidden="true"></span>
      <span>Loading weights…</span>
    </div>
  {:else if status === 'error'}
    <div class="inspector__error" role="alert">
      <p class="inspector__error-text">{errorMessage}</p>
      <button class="inspector__button" type="button" on:click={retry}>Retry</button>
    </div>
  {:else if status === 'ready'}
    <div class="inspector__tiers">
      {#each visibleGroups as group (group.tier.id)}
        <article
          class="tier"
          aria-labelledby={`tier-${group.tier.id}-title`}
          data-tier={group.tier.id}
        >
          <header class="tier__header">
            <h2 id={`tier-${group.tier.id}-title`} class="tier__title">
              {group.tier.label}
            </h2>
            <dl class="tier__meta">
              <div class="tier__meta-item">
                <dt>Base</dt>
                <dd>{group.tier.baseWeight.toFixed(1)}</dd>
              </div>
              <div class="tier__meta-item">
                <dt>Ceiling</dt>
                <dd>{group.tier.ceiling.toFixed(1)}</dd>
              </div>
            </dl>
          </header>
          {#if group.entities.length === 0}
            <p class="tier__empty">No entities in this tier.</p>
          {:else}
            <ul class="tier__entities">
              {#each group.entities as entity (entity.id)}
                <li class="entity">
                  <span class="entity__id">{entity.id}</span>
                  <span class="entity__weight" aria-label={`Effective weight ${entity.effectiveWeight.toFixed(2)}`}>
                    {entity.effectiveWeight.toFixed(2)}
                  </span>
                </li>
              {/each}
            </ul>
          {/if}
        </article>
      {/each}
    </div>
  {/if}
</section>

<style>
  .inspector {
    max-width: 72rem;
    margin: 0 auto;
    display: flex;
    flex-direction: column;
    gap: var(--space-5);
  }

  .inspector__title {
    font-size: var(--font-size-xl);
    line-height: var(--line-height-base);
    margin: 0 0 var(--space-2) 0;
    color: var(--color-text);
  }

  .inspector__subtitle {
    margin: 0;
    font-size: var(--font-size-base);
    color: var(--color-text-muted);
  }

  .inspector__filter {
    display: flex;
    flex-direction: column;
    gap: var(--space-2);
  }

  .inspector__label {
    font-size: var(--font-size-sm);
    color: var(--color-text-muted);
  }

  .inspector__filter-row {
    display: flex;
    gap: var(--space-2);
    flex-wrap: wrap;
  }

  .inspector__input {
    flex: 1 1 12rem;
    min-width: 0;
    padding: var(--space-2) var(--space-3);
    font-size: var(--font-size-base);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-sm);
    background: var(--color-surface);
    color: var(--color-text);
  }

  .inspector__button {
    padding: var(--space-2) var(--space-4);
    font-size: var(--font-size-base);
    border: 1px solid var(--color-accent);
    border-radius: var(--radius-sm);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    cursor: pointer;
    transition: background var(--motion-fast);
  }

  .inspector__button:hover {
    background: var(--color-tier-t3);
  }

  .inspector__status {
    display: flex;
    align-items: center;
    gap: var(--space-2);
    padding: var(--space-4);
    background: var(--color-surface);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-md);
    color: var(--color-text-muted);
  }

  .inspector__spinner {
    width: 1rem;
    height: 1rem;
    border: 2px solid var(--color-border);
    border-top-color: var(--color-accent);
    border-radius: 50%;
    animation: spin 700ms linear infinite;
  }

  @keyframes spin {
    to {
      transform: rotate(360deg);
    }
  }

  .inspector__error {
    display: flex;
    flex-direction: column;
    gap: var(--space-3);
    padding: var(--space-4);
    background: var(--color-error-bg);
    border: 1px solid var(--color-error-text);
    border-radius: var(--radius-md);
  }

  .inspector__error-text {
    margin: 0;
    color: var(--color-error-text);
    font-size: var(--font-size-base);
  }

  .inspector__tiers {
    display: flex;
    flex-direction: column;
    gap: var(--space-4);
  }

  .tier {
    background: var(--color-surface);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-md);
    box-shadow: var(--shadow-card);
    padding: var(--space-4);
    border-left: 4px solid var(--color-border);
  }

  .tier[data-tier='T3'] {
    border-left-color: var(--color-tier-t3);
  }

  .tier[data-tier='T2'] {
    border-left-color: var(--color-tier-t2);
  }

  .tier[data-tier='T1'] {
    border-left-color: var(--color-tier-t1);
  }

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
    font-size: var(--font-size-lg);
    color: var(--color-text);
  }

  .tier__meta {
    display: flex;
    gap: var(--space-4);
    margin: 0;
  }

  .tier__meta-item {
    display: flex;
    flex-direction: column;
    align-items: flex-end;
  }

  .tier__meta-item dt {
    font-size: var(--font-size-sm);
    color: var(--color-text-muted);
  }

  .tier__meta-item dd {
    margin: 0;
    font-family: var(--font-mono);
    font-size: var(--font-size-base);
    color: var(--color-text);
  }

  .tier__empty {
    margin: 0;
    color: var(--color-text-muted);
    font-size: var(--font-size-sm);
  }

  .tier__entities {
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: var(--space-1);
  }

  .entity {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: var(--space-2);
    padding: var(--space-2) var(--space-3);
    border-radius: var(--radius-sm);
    background: var(--color-bg);
  }

  .entity__id {
    font-family: var(--font-mono);
    font-size: var(--font-size-sm);
    color: var(--color-text);
    overflow-wrap: anywhere;
  }

  .entity__weight {
    font-family: var(--font-mono);
    font-size: var(--font-size-sm);
    color: var(--color-accent);
    white-space: nowrap;
  }

  @media (min-width: 768px) {
    .inspector__tiers {
      display: grid;
      grid-template-columns: repeat(3, minmax(0, 1fr));
      align-items: start;
    }
  }
</style>

<script>
  import { onMount } from 'svelte';

  export let endpoint = '/api/operator/board';
  export let fetcher = (...args) => fetch(...args);

  const FILTERS = [
    { id: 'all', label: 'All workers' },
    { id: 'healthy', label: 'Healthy' },
    { id: 'drained', label: 'Drained' },
    { id: 'failed', label: 'Failed' }
  ];

  const STATUS_LABEL = {
    healthy: 'Healthy',
    drained: 'Drained',
    failed: 'Failed'
  };

  let view = null;
  let loadState = 'loading';
  let errorMessage = '';
  let workerFilter = 'all';
  let requestSeq = 0;

  async function load() {
    const seq = ++requestSeq;
    loadState = 'loading';
    errorMessage = '';
    try {
      const response = await fetcher(endpoint, { headers: { Accept: 'application/json' } });
      if (!response || !response.ok) {
        throw new Error('Request failed with status ' + (response ? response.status : 'unknown'));
      }
      const payload = await response.json();
      if (seq !== requestSeq) return;
      view = payload || {};
      loadState = 'ready';
    } catch (caught) {
      if (seq !== requestSeq) return;
      view = null;
      loadState = 'error';
      errorMessage = caught && caught.message ? String(caught.message) : 'Unknown network error';
    }
  }

  onMount(load);

  $: workers = view && view.pool && Array.isArray(view.pool.workers) ? view.pool.workers : [];
  $: visibleWorkers =
    workerFilter === 'all' ? workers : workers.filter((worker) => worker.status === workerFilter);
  $: counts = workers.reduce((acc, worker) => {
    const key = worker.status || 'unknown';
    acc[key] = (acc[key] || 0) + 1;
    return acc;
  }, {});
  $: abOutcomes = view && Array.isArray(view.abOutcomes) ? view.abOutcomes : [];
  $: metrics = view && Array.isArray(view.metrics) ? view.metrics : [];
  $: calibration = (view && view.calibration) || null;

  function formatScore(value) {
    const numeric = typeof value === 'number' ? value : Number(value);
    return Number.isFinite(numeric) ? numeric.toFixed(2) : 'not reported';
  }

  function statusLabel(status) {
    return STATUS_LABEL[status] || 'Unknown';
  }

  function selectFilter(id) {
    workerFilter = id;
  }
</script>

<section class="board" aria-labelledby="board-title" data-testid="operator-board">
  <header class="board__header">
    <h2 id="board-title" class="board__title">Output quality board</h2>
    <p class="board__lead">Pool health, A/B outcomes and calibration versions with the metrics that answer whether quality is improving.</p>
  </header>

  {#if loadState === 'loading'}
    <p class="board__status" role="status" aria-live="polite">Loading operator view…</p>
  {/if}

  {#if loadState === 'error'}
    <div class="board__error" role="alert" data-testid="board-error">
      <p class="board__error-text">Could not load the operator view. {errorMessage}.</p>
      <button type="button" class="board__button" on:click={load} data-testid="board-retry">Retry</button>
    </div>
  {/if}

  {#if view}
    <section class="card" aria-labelledby="pool-title">
      <h3 id="pool-title" class="card__title">Worker pool</h3>
      <p class="card__summary" data-testid="pool-summary">
        Healthy {counts.healthy || 0} · Drained {counts.drained || 0} · Failed {counts.failed || 0}
      </p>

      <div class="filters" role="group" aria-label="Filter workers by status">
        {#each FILTERS as filter (filter.id)}
          <button
            type="button"
            class="filters__button"
            aria-pressed={workerFilter === filter.id}
            on:click={() => selectFilter(filter.id)}
          >{filter.label}</button>
        {/each}
      </div>

      {#if visibleWorkers.length === 0}
        <p class="card__empty">No workers match the selected filter.</p>
      {:else}
        <ul class="workers" data-testid="worker-list">
          {#each visibleWorkers as worker (worker.id)}
            <li class="workers__item">
              <span class="workers__id">{worker.id}</span>
              <span class="pill pill--{worker.status || 'unknown'}">{statusLabel(worker.status)}</span>
              <span class="workers__meta">Score {formatScore(worker.score)}</span>
              <span class="workers__meta">Last seen {worker.lastSeen || 'not reported'}</span>
            </li>
          {/each}
        </ul>
      {/if}
    </section>

    <section class="card" aria-labelledby="ab-title">
      <h3 id="ab-title" class="card__title">Recent A/B outcomes</h3>
      {#if abOutcomes.length === 0}
        <p class="card__empty">No A/B outcomes recorded yet.</p>
      {:else}
        <ul class="outcomes" data-testid="ab-outcomes">
          {#each abOutcomes as outcome (outcome.id)}
            <li class="outcomes__item">
              <p class="outcomes__label">{outcome.label || outcome.id}</p>
              <div class="arms">
                <div class="arms__arm">
                  <span class="arms__name">{outcome.armA && outcome.armA.name ? outcome.armA.name : 'Arm A'}</span>
                  <span class="arms__score">Score {formatScore(outcome.armA && outcome.armA.score)}</span>
                </div>
                <div class="arms__arm">
                  <span class="arms__name">{outcome.armB && outcome.armB.name ? outcome.armB.name : 'Arm B'}</span>
                  <span class="arms__score">Score {formatScore(outcome.armB && outcome.armB.score)}</span>
                </div>
              </div>
              {#if outcome.winner}<p class="outcomes__winner">Winner: {outcome.winner}</p>{/if}
            </li>
          {/each}
        </ul>
      {/if}
    </section>

    <section class="card" aria-labelledby="calibration-title">
      <h3 id="calibration-title" class="card__title">Calibration</h3>
      {#if calibration}
        <p class="card__summary" data-testid="calibration-version">
          Version {calibration.version || 'not reported'} · Updated {calibration.updatedAt || 'not reported'}
        </p>
      {:else}
        <p class="card__empty">No calibration version recorded yet.</p>
      {/if}
    </section>

    <section class="card" aria-labelledby="metrics-title">
      <h3 id="metrics-title" class="card__title">Quality metrics</h3>
      {#if metrics.length === 0}
        <p class="card__empty">No metrics reported for the current goal.</p>
      {:else}
        <dl class="metrics" data-testid="metrics">
          {#each metrics as metric (metric.id)}
            <div class="metrics__row">
              <dt class="metrics__label">{metric.label || metric.id}</dt>
              <dd class="metrics__body">
                <span class="metrics__value">{metric.value}{metric.unit ? ' ' + metric.unit : ''}</span>
                <span class="metrics__question">Answers: {metric.question}</span>
              </dd>
            </div>
          {/each}
        </dl>
      {/if}
    </section>
  {/if}
</section>

<style>
  .board {
    display: grid;
    gap: var(--space-4, 1rem);
    color: var(--color-text, #16181d);
    background: var(--color-bg, #f7f8fa);
    padding: var(--space-4, 1rem);
    box-sizing: border-box;
    overflow-wrap: anywhere;
  }

  .board__header {
    display: grid;
    gap: var(--space-1, 0.25rem);
  }

  .board__title,
  .card__title {
    margin: 0;
    font-size: var(--font-size-lg, 1.125rem);
    line-height: 1.3;
    letter-spacing: 0.01em;
  }

  .board__lead,
  .card__summary,
  .card__empty {
    margin: 0;
    color: var(--color-text-muted, #4a5058);
    font-size: var(--font-size-sm, 0.9375rem);
    line-height: 1.5;
  }

  .board__status {
    margin: 0;
    color: var(--color-text-muted, #4a5058);
  }

  .board__error {
    display: grid;
    gap: var(--space-2, 0.5rem);
    justify-items: start;
    padding: var(--space-3, 0.75rem);
    border: 1px solid var(--color-danger, #a4262c);
    border-left-width: 4px;
    border-radius: var(--radius-md, 6px);
    background: var(--color-danger-surface, #fdeaea);
    color: var(--color-danger-text, #7a1c21);
  }

  .board__error-text {
    margin: 0;
    font-size: var(--font-size-sm, 0.9375rem);
  }

  .board__button,
  .filters__button {
    min-height: var(--control-height, 2.5rem);
    padding: 0 var(--space-3, 0.75rem);
    border: 1px solid var(--color-border-strong, #6b7280);
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #16181d);
    font: inherit;
    font-size: var(--font-size-sm, 0.9375rem);
    cursor: pointer;
  }

  .board__button:hover,
  .filters__button:hover {
    background: var(--color-surface-hover, #eceef2);
  }

  .board__button:focus-visible,
  .filters__button:focus-visible {
    outline: var(--focus-width, 3px) solid var(--color-focus, #0b5cad);
    outline-offset: 2px;
  }

  .card {
    display: grid;
    gap: var(--space-2, 0.5rem);
    padding: var(--space-3, 0.75rem);
    border: 1px solid var(--color-border, #d4d8de);
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
  }

  .filters {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-2, 0.5rem);
  }

  .filters__button[aria-pressed='true'] {
    border-color: var(--color-focus, #0b5cad);
    box-shadow: inset 0 0 0 1px var(--color-focus, #0b5cad);
  }

  .workers,
  .outcomes,
  .metrics {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    gap: var(--space-2, 0.5rem);
  }

  .workers__item {
    display: grid;
    grid-template-columns: minmax(6rem, auto) auto;
    align-items: center;
    gap: var(--space-2, 0.5rem);
    padding: var(--space-2, 0.5rem);
    border: 1px solid var(--color-border, #d4d8de);
    border-radius: var(--radius-sm, 4px);
  }

  .workers__id {
    font-weight: var(--font-weight-bold, 600);
  }

  .workers__meta {
    grid-column: 1 / -1;
    color: var(--color-text-muted, #4a5058);
    font-size: var(--font-size-sm, 0.9375rem);
  }

  .pill {
    justify-self: start;
    padding: 0 var(--space-2, 0.5rem);
    border-radius: var(--radius-pill, 999px);
    border: 1px solid currentColor;
    font-size: var(--font-size-xs, 0.8125rem);
    font-weight: var(--font-weight-bold, 600);
    line-height: 1.8;
  }

  .pill--healthy {
    color: var(--color-success-text, #1b5e20);
    background: var(--color-success-surface, #e6f4e7);
  }

  .pill--drained {
    color: var(--color-warning-text, #6b4a00);
    background: var(--color-warning-surface, #fdf3dc);
  }

  .pill--failed {
    color: var(--color-danger-text, #7a1c21);
    background: var(--color-danger-surface, #fdeaea);
  }

  .pill--unknown {
    color: var(--color-text-muted, #4a5058);
    background: var(--color-surface-hover, #eceef2);
  }

  .outcomes__item {
    display: grid;
    gap: var(--space-2, 0.5rem);
    padding: var(--space-2, 0.5rem);
    border: 1px solid var(--color-border, #d4d8de);
    border-radius: var(--radius-sm, 4px);
  }

  .outcomes__label,
  .outcomes__winner {
    margin: 0;
    font-size: var(--font-size-sm, 0.9375rem);
  }

  .outcomes__winner {
    color: var(--color-text-muted, #4a5058);
  }

  .arms {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(min(100%, 9rem), 1fr));
    gap: var(--space-2, 0.5rem);
  }

  .arms__arm {
    display: grid;
    gap: var(--space-1, 0.25rem);
    padding: var(--space-2, 0.5rem);
    border: 1px solid var(--color-border, #d4d8de);
    border-radius: var(--radius-sm, 4px);
    background: var(--color-surface-alt, #f7f8fa);
  }

  .arms__name {
    font-weight: var(--font-weight-bold, 600);
    font-size: var(--font-size-sm, 0.9375rem);
  }

  .arms__score {
    color: var(--color-text-muted, #4a5058);
    font-size: var(--font-size-sm, 0.9375rem);
  }

  .metrics__row {
    display: grid;
    gap: var(--space-1, 0.25rem);
    padding: var(--space-2, 0.5rem);
    border: 1px solid var(--color-border, #d4d8de);
    border-radius: var(--radius-sm, 4px);
  }

  .metrics__label {
    font-weight: var(--font-weight-bold, 600);
    font-size: var(--font-size-sm, 0.9375rem);
  }

  .metrics__body {
    margin: 0;
    display: grid;
    gap: var(--space-1, 0.25rem);
  }

  .metrics__value {
    font-variant-numeric: tabular-nums;
    font-size: var(--font-size-md, 1rem);
  }

  .metrics__question {
    color: var(--color-text-muted, #4a5058);
    font-size: var(--font-size-sm, 0.9375rem);
  }

  @media (max-width: 40rem) {
    .board {
      padding: var(--space-3, 0.75rem);
    }

    .workers__item {
      grid-template-columns: 1fr;
    }

    .workers__meta,
    .pill {
      grid-column: 1 / -1;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .board *,
    .board *::before,
    .board *::after {
      transition: none !important;
      animation: none !important;
    }
  }
</style>

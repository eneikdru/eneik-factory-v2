<script>
  import { onMount } from 'svelte';
  import { fetchRuns, retryRun, formatElapsed } from './runStatusApi.js';

  /** @type {{ base?: string, fetchImpl?: typeof fetch, now?: () => number }} */
  export let base = undefined;
  export let fetchImpl = undefined;
  export let now = () => Date.now();

  /** @type {import('./runStatusApi.js').RunSummary[]} */
  let runs = [];
  let loading = true;
  let loadError = '';

  /** @type {string|null} */
  let pendingRetryId = null;
  /** @type {string|null} */
  let retryingId = null;
  /** @type {{ id: string, ok: boolean, message: string }|null} */
  let retryOutcome = null;

  let confirmDialog = null;
  let confirmButton;
  let triggerButton = null;

  async function load() {
    loading = true;
    loadError = '';
    try {
      runs = await fetchRuns({ base, fetchImpl });
    } catch (err) {
      loadError = err instanceof Error ? err.message : 'Failed to load runs';
      runs = [];
    } finally {
      loading = false;
    }
  }

  onMount(load);

  function requestRetry(run, event) {
    triggerButton = event?.currentTarget ?? null;
    pendingRetryId = run.id;
    retryOutcome = null;
    confirmDialog = run;
  }

  function cancelRetry() {
    confirmDialog = null;
    pendingRetryId = null;
    if (triggerButton && typeof triggerButton.focus === 'function') {
      triggerButton.focus();
    }
  }

  async function confirmRetry() {
    const run = confirmDialog;
    if (!run) return;
    confirmDialog = null;
    retryingId = run.id;
    retryOutcome = null;
    try {
      const result = await retryRun(run.id, { base, fetchImpl });
      retryOutcome = {
        id: run.id,
        ok: true,
        message: `Retry accepted — run is now ${result?.status ?? 'queued'}.`
      };
      await load();
    } catch (err) {
      retryOutcome = {
        id: run.id,
        ok: false,
        message: err instanceof Error ? err.message : 'Retry failed'
      };
    } finally {
      retryingId = null;
      pendingRetryId = null;
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelRetry();
    }
  }

  function isFailed(run) {
    return String(run.status).toUpperCase() === 'FAILED';
  }
</script>

<section class="run-panel" aria-labelledby="run-panel-title">
  <header class="run-panel__header">
    <h2 id="run-panel-title">Pipeline runs</h2>
    <button type="button" class="btn btn--ghost" on:click={load} disabled={loading}>
      {loading ? 'Refreshing…' : 'Refresh'}
    </button>
  </header>

  {#if loadError}
    <p class="alert alert--error" role="alert">{loadError}</p>
  {/if}

  {#if retryOutcome}
    <p
      class:alert--error={!retryOutcome.ok}
      class:alert--success={retryOutcome.ok}
      class="alert"
      role="status"
      aria-live="polite"
    >
      {retryOutcome.message}
    </p>
  {/if}

  {#if loading && runs.length === 0}
    <p class="run-panel__empty" aria-live="polite">Loading runs…</p>
  {:else if runs.length === 0}
    <p class="run-panel__empty">No runs to show.</p>
  {:else}
    <ul class="run-list" aria-label="Pipeline runs">
      {#each runs as run (run.id)}
        <li class="run-card" class:run-card--failed={isFailed(run)}>
          <div class="run-card__main">
            <p class="run-card__id">{run.id}</p>
            <p class="run-card__status">
              <span class="badge" class:badge--failed={isFailed(run)}>{run.status}</span>
            </p>
            <dl class="run-card__meta">
              <div>
                <dt>Current stage</dt>
                <dd>{run.currentStage ?? '—'}</dd>
              </div>
              <div>
                <dt>Last completed</dt>
                <dd>{run.lastCompletedStage ?? '—'}</dd>
              </div>
              <div>
                <dt>Elapsed</dt>
                <dd>{formatElapsed(run.startedAt, run.finishedAt, now())}</dd>
              </div>
            </dl>
          </div>
          <div class="run-card__actions">
            {#if isFailed(run)}
              <button
                type="button"
                class="btn btn--danger"
                on:click={(event) => requestRetry(run, event)}
                disabled={retryingId === run.id}
                aria-busy={retryingId === run.id}
              >
                {retryingId === run.id ? 'Retrying…' : 'Retry'}
              </button>
            {/if}
          </div>
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if confirmDialog}
  <div class="dialog-backdrop" role="presentation" on:click|capture|cancelRetry on:keydown={onDialogKeydown}>
    <div
      class="dialog"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="retry-dialog-title"
      aria-describedby="retry-dialog-desc"
      tabindex="-1"
      bind:this={confirmButton}
    >
      <h3 id="retry-dialog-title">Retry run {confirmDialog.id}?</h3>
      <p id="retry-dialog-desc">
        This will re-queue the failed run. The current attempt will be superseded.
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn btn--ghost" on:click={cancelRetry}>Cancel</button>
        <button type="button" class="btn btn--danger" on:click={confirmRetry}>Confirm retry</button>
      </div>
    </div>
  </div>
{/if}

<style>
  .run-panel {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    padding: var(--space-4, 1rem);
    color: var(--color-text, #1a1a1a);
    background: var(--color-surface, #ffffff);
  }

  .run-panel__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-3, 0.75rem);
    flex-wrap: wrap;
  }

  .run-panel__header h2 {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
  }

  .run-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
  }

  .run-card {
    display: flex;
    flex-wrap: wrap;
    align-items: flex-start;
    justify-content: space-between;
    gap: var(--space-3, 0.75rem);
    padding: var(--space-3, 0.75rem);
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
  }

  .run-card--failed {
    border-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf2f2);
  }

  .run-card__main {
    flex: 1 1 16rem;
    min-width: 0;
  }

  .run-card__id {
    margin: 0 0 var(--space-1, 0.25rem);
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: var(--font-size-sm, 0.875rem);
    overflow-wrap: anywhere;
  }

  .run-card__status {
    margin: 0 0 var(--space-2, 0.5rem);
  }

  .run-card__meta {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-3, 0.75rem);
    margin: 0;
  }

  .run-card__meta div {
    display: flex;
    flex-direction: column;
    gap: var(--space-1, 0.25rem);
  }

  .run-card__meta dt {
    font-size: var(--font-size-xs, 0.75rem);
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-card__meta dd {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
  }

  .run-card__actions {
    display: flex;
    align-items: center;
    gap: var(--space-2, 0.5rem);
  }

  .badge {
    display: inline-block;
    padding: 0 var(--space-2, 0.5rem);
    border-radius: var(--radius-pill, 999px);
    font-size: var(--font-size-xs, 0.75rem);
    line-height: 1.6;
    background: var(--color-neutral-surface, #eef0f2);
    color: var(--color-text, #1a1a1a);
  }

  .badge--failed {
    background: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .btn {
    font: inherit;
    font-size: var(--font-size-sm, 0.875rem);
    padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
    border-radius: var(--radius-md, 6px);
    border: 1px solid var(--color-border, #d0d0d0);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    cursor: pointer;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #0b5fff);
    outline-offset: 2px;
  }

  .btn:disabled {
    cursor: progress;
    opacity: 0.7;
  }

  .btn--danger {
    border-color: var(--color-danger, #b3261e);
    background: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .alert {
    margin: 0;
    padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
    border-radius: var(--radius-md, 6px);
    font-size: var(--font-size-sm, 0.875rem);
  }

  .alert--error {
    background: var(--color-danger-surface, #fdf2f2);
    color: var(--color-danger, #b3261e);
    border: 1px solid var(--color-danger, #b3261e);
  }

  .alert--success {
    background: var(--color-success-surface, #eef7ee);
    color: var(--color-success, #1e6b2e);
    border: 1px solid var(--color-success, #1e6b2e);
  }

  .run-panel__empty {
    margin: 0;
    color: var(--color-text-muted, #4a4a4a);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    background: rgba(0, 0, 0, 0.45);
    z-index: 1000;
  }

  .dialog {
    width: min(28rem, 100%);
    padding: var(--space-4, 1rem);
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    box-shadow: 0 8px 24px rgba(0, 0, 0, 0.2);
  }

  .dialog h3 {
    margin: 0 0 var(--space-2, 0.5rem);
    font-size: var(--font-size-lg, 1.25rem);
  }

  .dialog p {
    margin: 0 0 var(--space-3, 0.75rem);
    font-size: var(--font-size-sm, 0.875rem);
  }

  .dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  @media (max-width: 480px) {
    .run-card {
      flex-direction: column;
      align-items: stretch;
    }

    .run-card__actions {
      justify-content: stretch;
    }

    .run-card__actions .btn {
      width: 100%;
    }

    .dialog__actions {
      flex-direction: column-reverse;
    }

    .dialog__actions .btn {
      width: 100%;
    }
  }
</style>

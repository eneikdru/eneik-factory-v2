<script>
  import { onMount } from 'svelte';

  /**
   * Operator run-status and control surface.
   *
   * Renders running and failed pipeline runs with their current stage, last
   * completed stage and elapsed time. Failed runs are visually distinct and
   * expose a retry action that requires explicit confirmation, shows progress
   * while in flight, and reports the outcome back to the operator.
   *
   * Data is loaded from the run-status API; the component degrades to an
   * inline error message when the API is unreachable.
   */

  export let apiBase = '/api';
  export let pollIntervalMs = 5000;

  /** @typedef {{ id: string, status: string, currentStage: string|null, lastCompletedStage: string|null, startedAt: string|null, finishedAt: string|null, failureReason?: string|null }} Run */

  /** @type {Run[]} */
  let runs = [];
  let loading = true;
  let loadError = '';

  /** @type {Run|null} */
  let pendingRetry = null;
  let retrying = false;
  /** @type {{ kind: 'success'|'error', message: string }|null} */
  let retryOutcome = null;

  let confirmDialogEl;
  let retryTriggerEl;

  const TERMINAL = new Set(['SUCCEEDED', 'FAILED', 'CANCELLED']);

  function isFailed(run) {
    return run.status === 'FAILED';
  }

  function isRunning(run) {
    return !TERMINAL.has(run.status);
  }

  function elapsedLabel(run) {
    if (!run.startedAt) return 'not started';
    const start = new Date(run.startedAt).getTime();
    if (Number.isNaN(start)) return 'unknown';
    const end = run.finishedAt ? new Date(run.finishedAt).getTime() : Date.now();
    if (Number.isNaN(end)) return 'unknown';
    const totalSeconds = Math.max(0, Math.floor((end - start) / 1000));
    const hours = Math.floor(totalSeconds / 3600);
    const minutes = Math.floor((totalSeconds % 3600) / 60);
    const seconds = totalSeconds % 60;
    if (hours > 0) return `${hours}h ${minutes}m ${seconds}s`;
    if (minutes > 0) return `${minutes}m ${seconds}s`;
    return `${seconds}s`;
  }

  async function loadRuns() {
    try {
      const response = await fetch(`${apiBase}/runs?status=running,failed`, {
        headers: { Accept: 'application/json' }
      });
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const payload = await response.json();
      runs = Array.isArray(payload) ? payload : Array.isArray(payload.runs) ? payload.runs : [];
      loadError = '';
    } catch (error) {
      loadError = `Could not load runs: ${error instanceof Error ? error.message : String(error)}`;
    } finally {
      loading = false;
    }
  }

  function requestRetry(run, event) {
    retryTriggerEl = event?.currentTarget ?? null;
    pendingRetry = run;
    retryOutcome = null;
    queueMicrotask(() => {
      if (confirmDialogEl) confirmDialogEl.focus();
    });
  }

  function cancelRetry() {
    pendingRetry = null;
    if (retryTriggerEl && typeof retryTriggerEl.focus === 'function') {
      retryTriggerEl.focus();
    }
  }

  async function confirmRetry() {
    if (!pendingRetry) return;
    const target = pendingRetry;
    retrying = true;
    retryOutcome = null;
    try {
      const response = await fetch(`${apiBase}/runs/${encodeURIComponent(target.id)}/retry`, {
        method: 'POST',
        headers: { Accept: 'application/json' }
      });
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      retryOutcome = { kind: 'success', message: `Retry accepted for run ${target.id}.` };
      pendingRetry = null;
      await loadRuns();
    } catch (error) {
      retryOutcome = {
        kind: 'error',
        message: `Retry failed for run ${target.id}: ${error instanceof Error ? error.message : String(error)}`
      };
    } finally {
      retrying = false;
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelRetry();
    }
  }

  onMount(() => {
    loadRuns();
    const timer = setInterval(loadRuns, pollIntervalMs);
    return () => clearInterval(timer);
  });
</script>

<section class="run-status" aria-labelledby="run-status-heading">
  <header class="run-status__header">
    <h2 id="run-status-heading">Pipeline runs</h2>
    <button type="button" class="run-status__refresh" on:click={loadRuns} disabled={loading}>
      {loading ? 'Loading…' : 'Refresh'}
    </button>
  </header>

  {#if loadError}
    <p class="run-status__error" role="alert">{loadError}</p>
  {/if}

  {#if retryOutcome}
    <p
      class:run-status__outcome--error={retryOutcome.kind === 'error'}
      class:run-status__outcome--success={retryOutcome.kind === 'success'}
      class="run-status__outcome"
      role={retryOutcome.kind === 'error' ? 'alert' : 'status'}
    >
      {retryOutcome.message}
    </p>
  {/if}

  {#if !loading && runs.length === 0 && !loadError}
    <p class="run-status__empty">No running or failed runs.</p>
  {/if}

  <ul class="run-status__list" aria-label="Running and failed pipeline runs">
    {#each runs as run (run.id)}
      <li
        class="run-status__item"
        class:run-status__item--failed={isFailed(run)}
        class:run-status__item--running={isRunning(run)}
      >
        <div class="run-status__row">
          <span class="run-status__id">{run.id}</span>
          <span
            class="run-status__badge"
            class:run-status__badge--failed={isFailed(run)}
          >
            {run.status}
          </span>
        </div>
        <dl class="run-status__meta">
          <div class="run-status__meta-pair">
            <dt>Current stage</dt>
            <dd>{run.currentStage ?? '—'}</dd>
          </div>
          <div class="run-status__meta-pair">
            <dt>Last completed</dt>
            <dd>{run.lastCompletedStage ?? '—'}</dd>
          </div>
          <div class="run-status__meta-pair">
            <dt>Elapsed</dt>
            <dd>{elapsedLabel(run)}</dd>
          </div>
        </dl>
        {#if isFailed(run)}
          <div class="run-status__actions">
            <button
              type="button"
              class="run-status__retry"
              on:click={(event) => requestRetry(run, event)}
              aria-haspopup="dialog"
            >
              Retry run
            </button>
          </div>
        {/if}
      </li>
    {/each}
  </ul>
</section>

{#if pendingRetry}
  <div class="run-status__overlay" role="presentation">
    <div
      class="run-status__dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="retry-dialog-title"
      aria-describedby="retry-dialog-desc"
      tabindex="-1"
      bind:this={confirmDialogEl}
      on:keydown={onDialogKeydown}
    >
      <h3 id="retry-dialog-title">Confirm retry</h3>
      <p id="retry-dialog-desc">
        Retry run <strong>{pendingRetry.id}</strong>? This will re-dispatch the failed stage.
      </p>
      <div class="run-status__dialog-actions">
        <button type="button" class="run-status__cancel" on:click={cancelRetry} disabled={retrying}>
          Cancel
        </button>
        <button type="button" class="run-status__confirm" on:click={confirmRetry} disabled={retrying}>
          {retrying ? 'Retrying…' : 'Confirm retry'}
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  .run-status {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    font-size: 1rem;
    color: var(--color-text, #1a1a1a);
  }

  .run-status__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-3, 0.75rem);
    flex-wrap: wrap;
  }

  .run-status__header h2 {
    font-size: 1.25rem;
    margin: 0;
  }

  .run-status__refresh,
  .run-status__retry,
  .run-status__cancel,
  .run-status__confirm {
    font: inherit;
    padding: 0.5rem 0.875rem;
    border-radius: var(--radius-md, 6px);
    border: 1px solid var(--color-border, #c4c4c4);
    background: var(--color-surface, #ffffff);
    color: inherit;
    cursor: pointer;
  }

  .run-status__refresh:focus-visible,
  .run-status__retry:focus-visible,
  .run-status__cancel:focus-visible,
  .run-status__confirm:focus-visible {
    outline: 3px solid var(--color-focus, #0b5fff);
    outline-offset: 2px;
  }

  .run-status__refresh:disabled,
  .run-status__retry:disabled,
  .run-status__cancel:disabled,
  .run-status__confirm:disabled {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .run-status__list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
  }

  .run-status__item {
    border: 1px solid var(--color-border, #c4c4c4);
    border-radius: var(--radius-md, 6px);
    padding: var(--space-3, 0.75rem);
    background: var(--color-surface, #ffffff);
    display: flex;
    flex-direction: column;
    gap: var(--space-2, 0.5rem);
  }

  .run-status__item--failed {
    border-left: 4px solid var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf3f2);
  }

  .run-status__row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-status__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-weight: 600;
    word-break: break-all;
  }

  .run-status__badge {
    font-size: 0.875rem;
    padding: 0.125rem 0.5rem;
    border-radius: 999px;
    background: var(--color-neutral-surface, #eef0f3);
    color: var(--color-text, #1a1a1a);
  }

  .run-status__badge--failed {
    background: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .run-status__meta {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-status__meta-pair dt {
    font-size: 0.8125rem;
    color: var(--color-text-muted, #4a4a4a);
    margin: 0;
  }

  .run-status__meta-pair dd {
    margin: 0;
    font-variant-numeric: tabular-nums;
  }

  .run-status__actions {
    display: flex;
    justify-content: flex-end;
  }

  .run-status__retry {
    border-color: var(--color-danger, #b3261e);
    color: var(--color-danger, #b3261e);
  }

  .run-status__error,
  .run-status__outcome--error {
    color: var(--color-danger, #b3261e);
    margin: 0;
  }

  .run-status__outcome--success {
    color: var(--color-success, #1e6b3a);
    margin: 0;
  }

  .run-status__empty {
    color: var(--color-text-muted, #4a4a4a);
    margin: 0;
  }

  .run-status__overlay {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.45);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    z-index: 1000;
  }

  .run-status__dialog {
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    border-radius: var(--radius-lg, 10px);
    padding: var(--space-4, 1rem);
    max-width: 28rem;
    width: 100%;
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
  }

  .run-status__dialog:focus-visible {
    outline: 3px solid var(--color-focus, #0b5fff);
    outline-offset: 2px;
  }

  .run-status__dialog h3 {
    margin: 0;
    font-size: 1.125rem;
  }

  .run-status__dialog-actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-status__confirm {
    background: var(--color-danger, #b3261e);
    border-color: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  @media (max-width: 480px) {
    .run-status__meta {
      grid-template-columns: 1fr;
    }

    .run-status__actions {
      justify-content: stretch;
    }

    .run-status__retry {
      width: 100%;
    }

    .run-status__dialog-actions {
      flex-direction: column-reverse;
    }

    .run-status__cancel,
    .run-status__confirm {
      width: 100%;
    }
  }
</style>

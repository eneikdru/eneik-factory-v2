<script>
  import { onMount } from 'svelte';

  /**
   * Operator run-status and control surface.
   *
   * Renders running and failed pipeline runs with their current stage,
   * last completed stage and elapsed time. Failed runs are visually
   * distinct and expose retry / resume actions that require explicit
   * confirmation, show progress while in flight, and report the outcome
   * back to the operator.
   *
   * Data is loaded from the run-status API. The component is intentionally
   * self-contained so it can be mounted by any host view without touching
   * shared layout components.
   */

  export let apiBase = '/api';
  export let pollIntervalMs = 5000;

  /** @typedef {{ id: string, status: string, currentStage?: string, lastCompletedStage?: string, startedAt?: string, finishedAt?: string, failureReason?: string }} Run */

  /** @type {Run[]} */
  let runs = [];
  let loading = true;
  let loadError = '';
  let now = Date.now();

  /** @type {{ run: Run, action: 'retry' | 'resume' } | null} */
  let pendingAction = null;
  /** @type {string | null} */
  let inFlightRunId = null;
  /** @type {{ runId: string, kind: 'success' | 'error', message: string } | null} */
  let outcome = null;

  let dialogEl;
  let confirmButtonEl;
  let lastFocusedEl;

  const TERMINAL = new Set(['SUCCEEDED', 'FAILED', 'CANCELLED']);

  function isFailed(run) {
    return run.status === 'FAILED';
  }

  function isRunning(run) {
    return !TERMINAL.has(run.status);
  }

  function elapsedLabel(run) {
    const start = run.startedAt ? Date.parse(run.startedAt) : NaN;
    if (Number.isNaN(start)) return '—';
    const end = run.finishedAt ? Date.parse(run.finishedAt) : now;
    if (Number.isNaN(end)) return '—';
    const totalSeconds = Math.max(0, Math.floor((end - start) / 1000));
    const hours = Math.floor(totalSeconds / 3600);
    const minutes = Math.floor((totalSeconds % 3600) / 60);
    const seconds = totalSeconds % 60;
    if (hours > 0) return `${hours}h ${minutes}m`;
    if (minutes > 0) return `${minutes}m ${seconds}s`;
    return `${seconds}s`;
  }

  async function loadRuns() {
    try {
      const response = await fetch(`${apiBase}/runs`, {
        headers: { Accept: 'application/json' }
      });
      if (!response.ok) {
        throw new Error(`Request failed with status ${response.status}`);
      }
      const payload = await response.json();
      runs = Array.isArray(payload) ? payload : payload.runs ?? [];
      loadError = '';
    } catch (err) {
      loadError = err instanceof Error ? err.message : 'Unable to load runs';
    } finally {
      loading = false;
    }
  }

  function requestAction(run, action) {
    lastFocusedEl = document.activeElement;
    pendingAction = { run, action };
  }

  function cancelAction() {
    pendingAction = null;
    if (lastFocusedEl && typeof lastFocusedEl.focus === 'function') {
      lastFocusedEl.focus();
    }
  }

  async function confirmAction() {
    if (!pendingAction) return;
    const { run, action } = pendingAction;
    pendingAction = null;
    inFlightRunId = run.id;
    outcome = null;
    try {
      const response = await fetch(`${apiBase}/runs/${encodeURIComponent(run.id)}/${action}`, {
        method: 'POST',
        headers: { Accept: 'application/json' }
      });
      if (!response.ok) {
        throw new Error(`Action failed with status ${response.status}`);
      }
      outcome = {
        runId: run.id,
        kind: 'success',
        message: action === 'retry' ? 'Retry accepted.' : 'Resume accepted.'
      };
      await loadRuns();
    } catch (err) {
      outcome = {
        runId: run.id,
        kind: 'error',
        message: err instanceof Error ? err.message : 'Action failed'
      };
    } finally {
      inFlightRunId = null;
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelAction();
    }
  }

  onMount(() => {
    loadRuns();
    const tick = setInterval(() => {
      now = Date.now();
    }, 1000);
    const poll = setInterval(loadRuns, pollIntervalMs);
    return () => {
      clearInterval(tick);
      clearInterval(poll);
    };
  });

  $: if (pendingAction && confirmButtonEl) {
    confirmButtonEl.focus();
  }
</script>

<section class="run-surface" aria-labelledby="run-surface-title">
  <header class="run-surface__header">
    <h2 id="run-surface-title">Pipeline runs</h2>
    <button
      type="button"
      class="btn btn--ghost"
      on:click={loadRuns}
      disabled={loading}
    >
      Refresh
    </button>
  </header>

  {#if loadError}
    <p class="alert alert--error" role="alert">{loadError}</p>
  {/if}

  {#if loading && runs.length === 0}
    <p class="run-surface__empty" aria-live="polite">Loading runs…</p>
  {:else if runs.length === 0}
    <p class="run-surface__empty" aria-live="polite">No runs to display.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={isFailed(run)}
          class:run-card--running={isRunning(run)}
        >
          <div class="run-card__identity">
            <span class="run-card__id">{run.id}</span>
            <span
              class="badge"
              class:badge--failed={isFailed(run)}
              class:badge--running={isRunning(run)}
            >{run.status}</span>
          </div>

          <dl class="run-card__meta">
            <div class="run-card__meta-item">
              <dt>Current stage</dt>
              <dd>{run.currentStage ?? '—'}</dd>
            </div>
            <div class="run-card__meta-item">
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage ?? '—'}</dd>
            </div>
            <div class="run-card__meta-item">
              <dt>Elapsed</dt>
              <dd>{elapsedLabel(run)}</dd>
            </div>
          </dl>

          {#if isFailed(run) && run.failureReason}
            <p class="run-card__failure">{run.failureReason}</p>
          {/if}

          {#if outcome && outcome.runId === run.id}
            <p
              class="alert"
              class:alert--error={outcome.kind === 'error'}
              class:alert--success={outcome.kind === 'success'}
              role="status"
            >{outcome.message}</p>
          {/if}

          <div class="run-card__actions">
            {#if inFlightRunId === run.id}
              <span class="run-card__progress" role="status" aria-live="polite">
                Working…
              </span>
            {:else if isFailed(run)}
              <button
                type="button"
                class="btn btn--primary"
                on:click={() => requestAction(run, 'retry')}
              >Retry</button>
              <button
                type="button"
                class="btn btn--secondary"
                on:click={() => requestAction(run, 'resume')}
              >Resume</button>
            {/if}
          </div>
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if pendingAction}
  <div
    class="dialog-backdrop"
    role="presentation"
    on:click|self={cancelAction}
  >
    <div
      class="dialog"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-body"
      bind:this={dialogEl}
      on:keydown={onDialogKeydown}
      tabindex="-1"
    >
      <h3 id="confirm-title">
        {pendingAction.action === 'retry' ? 'Retry run?' : 'Resume run?'}
      </h3>
      <p id="confirm-body">
        This will {pendingAction.action} run <strong>{pendingAction.run.id}</strong>.
        The action cannot be undone once accepted.
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn btn--ghost" on:click={cancelAction}>Cancel</button>
        <button
          type="button"
          class="btn btn--primary"
          bind:this={confirmButtonEl}
          on:click={confirmAction}
        >
          Confirm {pendingAction.action}
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  .run-surface {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    padding: var(--space-4, 1rem);
    color: var(--color-text, #1a1a1a);
    background: var(--color-surface, #ffffff);
    font-size: var(--font-size-base, 1rem);
  }

  .run-surface__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-3, 0.75rem);
    flex-wrap: wrap;
  }

  .run-surface__header h2 {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
  }

  .run-surface__empty {
    margin: 0;
    color: var(--color-text-muted, #555555);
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
    flex-direction: column;
    gap: var(--space-2, 0.5rem);
    padding: var(--space-3, 0.75rem);
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 0.5rem);
    background: var(--color-surface, #ffffff);
  }

  .run-card--failed {
    border-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf2f2);
  }

  .run-card--running {
    border-color: var(--color-accent, #1f5fbf);
  }

  .run-card__identity {
    display: flex;
    align-items: center;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__id {
    font-family: var(--font-mono, monospace);
    font-weight: 600;
    word-break: break-all;
  }

  .badge {
    display: inline-block;
    padding: 0.125rem 0.5rem;
    border-radius: var(--radius-sm, 0.25rem);
    font-size: var(--font-size-sm, 0.875rem);
    background: var(--color-neutral-surface, #eeeeee);
    color: var(--color-text, #1a1a1a);
  }

  .badge--failed {
    background: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .badge--running {
    background: var(--color-accent, #1f5fbf);
    color: var(--color-on-accent, #ffffff);
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(8rem, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__meta-item dt {
    font-size: var(--font-size-sm, 0.875rem);
    color: var(--color-text-muted, #555555);
  }

  .run-card__meta-item dd {
    margin: 0;
    font-weight: 500;
  }

  .run-card__failure {
    margin: 0;
    color: var(--color-danger, #b3261e);
  }

  .run-card__actions {
    display: flex;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__progress {
    color: var(--color-text-muted, #555555);
  }

  .btn {
    font: inherit;
    padding: 0.5rem 1rem;
    border-radius: var(--radius-sm, 0.25rem);
    border: 1px solid transparent;
    cursor: pointer;
    min-height: 2.75rem;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #1f5fbf);
    outline-offset: 2px;
  }

  .btn:disabled {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .btn--primary {
    background: var(--color-accent, #1f5fbf);
    color: var(--color-on-accent, #ffffff);
  }

  .btn--secondary {
    background: var(--color-neutral-surface, #eeeeee);
    color: var(--color-text, #1a1a1a);
    border-color: var(--color-border, #d0d0d0);
  }

  .btn--ghost {
    background: transparent;
    color: var(--color-text, #1a1a1a);
    border-color: var(--color-border, #d0d0d0);
  }

  .alert {
    margin: 0;
    padding: var(--space-2, 0.5rem);
    border-radius: var(--radius-sm, 0.25rem);
  }

  .alert--error {
    background: var(--color-danger-surface, #fdf2f2);
    color: var(--color-danger, #b3261e);
  }

  .alert--success {
    background: var(--color-success-surface, #eef7ee);
    color: var(--color-success, #1e6b2e);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.5);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    z-index: 1000;
  }

  .dialog {
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    border-radius: var(--radius-md, 0.5rem);
    padding: var(--space-4, 1rem);
    max-width: 32rem;
    width: 100%;
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
  }

  .dialog h3 {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
  }

  .dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  @media (max-width: 375px) {
    .run-surface {
      padding: var(--space-2, 0.5rem);
    }

    .run-card__meta {
      grid-template-columns: 1fr;
    }

    .run-card__actions {
      flex-direction: column;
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

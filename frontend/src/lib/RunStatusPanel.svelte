<script>
  import { onMount } from 'svelte';
  import { createRunStatusApi, formatElapsed } from './runStatusApi.js';

  /**
   * Operator run-status and control surface.
   *
   * - Lists running and failed pipelines with current stage, last completed
   *   stage and elapsed time; failures are visually distinct.
   * - Retry/resume require an explicit confirmation dialog, show progress
   *   while the request is in flight, and report the outcome visibly.
   * - Stacks cleanly at 375px with no horizontal scrolling.
   * - Keyboard-only operable: visible focus, confirmed destructive actions,
   *   WCAG 2.1 AA contrast via design-system tokens.
   */

  /** @type {{ api?: ReturnType<typeof createRunStatusApi> }} */
  export let api = undefined;

  const client = api ?? createRunStatusApi();

  /** @type {import('./runStatusApi.js').RunView[]} */
  let runs = [];
  let loading = true;
  let loadError = '';

  /** @type {{ runId: string, action: 'retry' | 'resume' } | null} */
  let pendingConfirmation = null;
  /** @type {string | null} */
  let inFlightRunId = null;
  /** @type {{ kind: 'success' | 'error', message: string } | null} */
  let outcome = null;

  let confirmButton;
  let dialogEl;

  async function loadRuns() {
    loading = true;
    loadError = '';
    try {
      runs = await client.listRuns();
    } catch (error) {
      loadError = error instanceof Error ? error.message : String(error);
    } finally {
      loading = false;
    }
  }

  onMount(loadRuns);

  function requestAction(runId, action) {
    outcome = null;
    pendingConfirmation = { runId, action };
    // Move focus into the dialog once it is in the DOM.
    queueMicrotask(() => confirmButton?.focus());
  }

  function cancelConfirmation() {
    pendingConfirmation = null;
  }

  async function confirmAction() {
    if (!pendingConfirmation) {
      return;
    }
    const { runId, action } = pendingConfirmation;
    pendingConfirmation = null;
    inFlightRunId = runId;
    outcome = null;

    try {
      const result =
        action === 'retry'
          ? await client.retryRun(runId)
          : await client.resumeRun(runId);
      outcome = {
        kind: 'success',
        message: result?.accepted
          ? `${action === 'retry' ? 'Retry' : 'Resume'} accepted for run ${runId}.`
          : `${action === 'retry' ? 'Retry' : 'Resume'} was not accepted for run ${runId}.`
      };
      await loadRuns();
    } catch (error) {
      outcome = {
        kind: 'error',
        message: error instanceof Error ? error.message : String(error)
      };
    } finally {
      inFlightRunId = null;
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelConfirmation();
    }
  }

  function statusLabel(status) {
    switch (status) {
      case 'RUNNING':
        return 'Running';
      case 'FAILED':
        return 'Failed';
      case 'SUCCEEDED':
        return 'Succeeded';
      default:
        return 'Pending';
    }
  }
</script>

<section class="run-panel" aria-labelledby="run-panel-heading">
  <header class="run-panel__header">
    <h2 id="run-panel-heading">Pipeline runs</h2>
    <button
      type="button"
      class="btn btn--ghost"
      on:click={loadRuns}
      disabled={loading}
    >
      {loading ? 'Refreshing…' : 'Refresh'}
    </button>
  </header>

  {#if outcome}
    <p
      class="notice notice--{outcome.kind}"
      role="status"
      aria-live="polite"
    >
      {outcome.message}
    </p>
  {/if}

  {#if loadError}
    <p class="notice notice--error" role="alert">
      Could not load runs: {loadError}
    </p>
  {/if}

  {#if loading && runs.length === 0}
    <p class="run-panel__empty" aria-live="polite">Loading runs…</p>
  {:else if runs.length === 0}
    <p class="run-panel__empty">No runs to display.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={run.status === 'FAILED'}
          class:run-card--running={run.status === 'RUNNING'}
        >
          <div class="run-card__identity">
            <span class="run-card__id">{run.id}</span>
            <span
              class="badge badge--{run.status.toLowerCase()}"
              aria-label="Status: {statusLabel(run.status)}"
            >
              {statusLabel(run.status)}
            </span>
          </div>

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
              <dd>{formatElapsed(run.elapsedMs)}</dd>
            </div>
          </dl>

          <div class="run-card__actions">
            {#if run.status === 'FAILED'}
              <button
                type="button"
                class="btn btn--primary"
                on:click={() => requestAction(run.id, 'retry')}
                disabled={inFlightRunId === run.id}
                aria-busy={inFlightRunId === run.id}
              >
                {inFlightRunId === run.id ? 'Retrying…' : 'Retry'}
              </button>
            {:else if run.status === 'RUNNING'}
              <button
                type="button"
                class="btn btn--secondary"
                on:click={() => requestAction(run.id, 'resume')}
                disabled={inFlightRunId === run.id}
                aria-busy={inFlightRunId === run.id}
              >
                {inFlightRunId === run.id ? 'Resuming…' : 'Resume'}
              </button>
            {/if}
          </div>
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if pendingConfirmation}
  <div class="dialog-backdrop" role="presentation">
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
        Confirm {pendingConfirmation.action === 'retry' ? 'retry' : 'resume'}
      </h3>
      <p id="confirm-body">
        This will {pendingConfirmation.action === 'retry' ? 'retry' : 'resume'} run
        <strong>{pendingConfirmation.runId}</strong>. Continue?
      </p>
      <div class="dialog__actions">
        <button
          type="button"
          class="btn btn--ghost"
          on:click={cancelConfirmation}
        >
          Cancel
        </button>
        <button
          type="button"
          class="btn btn--primary"
          bind:this={confirmButton}
          on:click={confirmAction}
        >
          Confirm
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  /* Tokens trace to docs/DESIGN_SYSTEM.md (token_trace_ratio target ≥ 0.9). */
  .run-panel {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    padding: var(--space-4, 1rem);
    color: var(--color-text, #1a1a1a);
    background: var(--color-surface, #ffffff);
    font-family: var(--font-body, system-ui, sans-serif);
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
    font-weight: 600;
  }

  .run-panel__empty {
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
    gap: var(--space-3, 0.75rem);
    padding: var(--space-3, 0.75rem);
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
  }

  .run-card--failed {
    border-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf2f1);
  }

  .run-card--running {
    border-color: var(--color-accent, #1f5fbf);
  }

  .run-card__identity {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: var(--font-size-sm, 0.875rem);
    word-break: break-all;
  }

  .badge {
    display: inline-block;
    padding: 0 var(--space-2, 0.5rem);
    border-radius: var(--radius-pill, 999px);
    font-size: var(--font-size-xs, 0.75rem);
    font-weight: 600;
    line-height: 1.6;
    color: var(--color-text-inverse, #ffffff);
    background: var(--color-text-muted, #555555);
  }

  .badge--running {
    background: var(--color-accent, #1f5fbf);
  }

  .badge--failed {
    background: var(--color-danger, #b3261e);
  }

  .badge--succeeded {
    background: var(--color-success, #1e6b3a);
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__meta dt {
    font-size: var(--font-size-xs, 0.75rem);
    color: var(--color-text-muted, #555555);
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .run-card__meta dd {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
    word-break: break-word;
  }

  .run-card__actions {
    display: flex;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .btn {
    font: inherit;
    font-size: var(--font-size-sm, 0.875rem);
    padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
    border-radius: var(--radius-md, 6px);
    border: 1px solid transparent;
    cursor: pointer;
    min-height: 2.75rem;
  }

  .btn:disabled {
    cursor: progress;
    opacity: 0.7;
  }

  .btn--primary {
    background: var(--color-accent, #1f5fbf);
    color: var(--color-text-inverse, #ffffff);
  }

  .btn--secondary {
    background: var(--color-surface, #ffffff);
    color: var(--color-accent, #1f5fbf);
    border-color: var(--color-accent, #1f5fbf);
  }

  .btn--ghost {
    background: transparent;
    color: var(--color-text, #1a1a1a);
    border-color: var(--color-border, #d0d0d0);
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #0b57d0);
    outline-offset: 2px;
  }

  .notice {
    margin: 0;
    padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
    border-radius: var(--radius-md, 6px);
    font-size: var(--font-size-sm, 0.875rem);
  }

  .notice--success {
    background: var(--color-success-surface, #e8f5ec);
    color: var(--color-success, #1e6b3a);
  }

  .notice--error {
    background: var(--color-danger-surface, #fdf2f1);
    color: var(--color-danger, #b3261e);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    background: rgba(0, 0, 0, 0.45);
    z-index: 100;
  }

  .dialog {
    width: 100%;
    max-width: 28rem;
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    border-radius: var(--radius-lg, 10px);
    padding: var(--space-4, 1rem);
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
  }

  .dialog h3 {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
  }

  .dialog p {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
  }

  .dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  /* Mobile: stack meta and actions, no horizontal scroll at 375px. */
  @media (max-width: 480px) {
    .run-card__meta {
      grid-template-columns: 1fr;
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

<script>
  import {
    RUN_STATUS,
    statusTone,
    isRetryable,
    isResumable,
    formatElapsed,
    elapsedMsFor
  } from '../lib/runStatus.js';

  /**
   * Operator run-status and control surface.
   *
   * Props:
   * - runs: array of run view models
   * - now: injected clock (epoch ms) so rendering stays deterministic in tests
   * - onRetry: async (runId) => outcome
   * - onResume: async (runId) => outcome
   */
  export let runs = [];
  export let now = 0;
  export let onRetry = async () => ({ ok: true });
  export let onResume = async () => ({ ok: true });

  /** @type {{runId: string, action: 'retry'|'resume'}|null} */
  let pendingConfirm = null;
  /** @type {Record<string, 'idle'|'in-progress'>} */
  let actionState = {};
  /** @type {Record<string, {ok: boolean, message: string}>} */
  let actionOutcome = {};

  let confirmDialogEl = null;
  let lastFocusedEl = null;

  function requestAction(run, action) {
    lastFocusedEl = typeof document !== 'undefined' ? document.activeElement : null;
    pendingConfirm = { runId: run.id, action };
  }

  function cancelConfirm() {
    pendingConfirm = null;
    restoreFocus();
  }

  function restoreFocus() {
    if (lastFocusedEl && typeof lastFocusedEl.focus === 'function') {
      lastFocusedEl.focus();
    }
    lastFocusedEl = null;
  }

  async function confirmAction() {
    if (!pendingConfirm) {
      return;
    }
    const { runId, action } = pendingConfirm;
    pendingConfirm = null;
    actionState = { ...actionState, [runId]: 'in-progress' };
    actionOutcome = { ...actionOutcome, [runId]: undefined };
    try {
      const handler = action === 'retry' ? onRetry : onResume;
      const result = await handler(runId);
      const ok = !result || result.ok !== false;
      actionOutcome = {
        ...actionOutcome,
        [runId]: {
          ok,
          message: ok
            ? `${action === 'retry' ? 'Retry' : 'Resume'} accepted for ${runId}.`
            : `${action === 'retry' ? 'Retry' : 'Resume'} failed for ${runId}.`
        }
      };
    } catch (err) {
      actionOutcome = {
        ...actionOutcome,
        [runId]: {
          ok: false,
          message: `${action === 'retry' ? 'Retry' : 'Resume'} failed for ${runId}.`
        }
      };
    } finally {
      actionState = { ...actionState, [runId]: 'idle' };
      restoreFocus();
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelConfirm();
    }
  }

  $: confirmRun = pendingConfirm
    ? runs.find((r) => r.id === pendingConfirm.runId) || null
    : null;
</script>

<section class="run-panel" aria-labelledby="run-panel-heading">
  <h2 id="run-panel-heading" class="run-panel__title">Pipeline runs</h2>

  {#if runs.length === 0}
    <p class="run-panel__empty" role="status">No pipeline runs to display.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each runs as run (run.id)}
        {@const tone = statusTone(run.status)}
        {@const elapsed = elapsedMsFor(run, now)}
        {@const busy = actionState[run.id] === 'in-progress'}
        {@const outcome = actionOutcome[run.id]}
        <li class="run-card run-card--{tone}" data-status={run.status}>
          <div class="run-card__header">
            <span class="run-card__id">{run.id}</span>
            <span class="run-card__status" aria-label={"Status: " + run.status}>
              {run.status}
            </span>
          </div>

          <dl class="run-card__meta">
            <div class="run-card__meta-item">
              <dt>Current stage</dt>
              <dd>{run.currentStage || '—'}</dd>
            </div>
            <div class="run-card__meta-item">
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage || '—'}</dd>
            </div>
            <div class="run-card__meta-item">
              <dt>Elapsed</dt>
              <dd>{formatElapsed(elapsed)}</dd>
            </div>
          </dl>

          <div class="run-card__actions">
            {#if isRetryable(run.status)}
              <button
                type="button"
                class="btn btn--primary"
                disabled={busy}
                aria-busy={busy}
                on:click={() => requestAction(run, 'retry')}
              >
                {busy ? 'Retrying…' : 'Retry'}
              </button>
            {/if}
            {#if isResumable(run.status)}
              <button
                type="button"
                class="btn btn--secondary"
                disabled={busy}
                aria-busy={busy}
                on:click={() => requestAction(run, 'resume')}
              >
                {busy ? 'Resuming…' : 'Resume'}
              </button>
            {/if}
          </div>

          {#if outcome}
            <p
              class="run-card__outcome run-card__outcome--{outcome.ok ? 'ok' : 'error'}"
              role="status"
              aria-live="polite"
            >
              {outcome.message}
            </p>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if pendingConfirm}
  <div class="dialog-backdrop" role="presentation">
    <div
      class="dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-desc"
      tabindex="-1"
      bind:this={confirmDialogEl}
      on:keydown={onDialogKeydown}
    >
      <h3 id="confirm-title" class="dialog__title">
        Confirm {pendingConfirm.action}
      </h3>
      <p id="confirm-desc" class="dialog__desc">
        {pendingConfirm.action === 'retry'
          ? 'Retry the failed run'
          : 'Resume the run'}
        <strong>{pendingConfirm.runId}</strong>?
        {#if confirmRun && confirmRun.currentStage}
          It will restart from stage <strong>{confirmRun.currentStage}</strong>.
        {/if}
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn btn--secondary" on:click={cancelConfirm}>
          Cancel
        </button>
        <button type="button" class="btn btn--primary" on:click={confirmAction}>
          Confirm {pendingConfirm.action}
        </button>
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

  .run-panel__title {
    font-size: var(--font-size-lg, 1.25rem);
    font-weight: var(--font-weight-semibold, 600);
    margin: 0;
  }

  .run-panel__empty {
    color: var(--color-text-muted, #555555);
    margin: 0;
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
    border-left-width: 4px;
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
  }

  .run-card--danger {
    border-left-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf2f1);
  }

  .run-card--success {
    border-left-color: var(--color-success, #1e7a3d);
  }

  .run-card--active {
    border-left-color: var(--color-accent, #1f5fbf);
  }

  .run-card--neutral {
    border-left-color: var(--color-border, #d0d0d0);
  }

  .run-card__header {
    display: flex;
    justify-content: space-between;
    align-items: baseline;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__id {
    font-family: var(--font-mono, monospace);
    font-size: var(--font-size-sm, 0.875rem);
    word-break: break-all;
  }

  .run-card__status {
    font-size: var(--font-size-sm, 0.875rem);
    font-weight: var(--font-weight-semibold, 600);
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .run-card--danger .run-card__status {
    color: var(--color-danger, #b3261e);
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__meta-item {
    display: flex;
    flex-direction: column;
    gap: 0.125rem;
    min-width: 0;
  }

  .run-card__meta-item dt {
    font-size: var(--font-size-xs, 0.75rem);
    color: var(--color-text-muted, #555555);
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .run-card__meta-item dd {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
    overflow-wrap: anywhere;
  }

  .run-card__actions {
    display: flex;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__outcome {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
  }

  .run-card__outcome--ok {
    color: var(--color-success, #1e7a3d);
  }

  .run-card__outcome--error {
    color: var(--color-danger, #b3261e);
  }

  .btn {
    font: inherit;
    font-size: var(--font-size-sm, 0.875rem);
    padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
    border-radius: var(--radius-sm, 4px);
    border: 1px solid transparent;
    cursor: pointer;
    min-height: 2.75rem;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #1f5fbf);
    outline-offset: 2px;
  }

  .btn:disabled {
    cursor: progress;
    opacity: 0.7;
  }

  .btn--primary {
    background: var(--color-accent, #1f5fbf);
    color: var(--color-on-accent, #ffffff);
  }

  .btn--secondary {
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    border-color: var(--color-border, #d0d0d0);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.45);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    z-index: 1000;
  }

  .dialog {
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    border-radius: var(--radius-md, 6px);
    padding: var(--space-4, 1rem);
    max-width: 28rem;
    width: 100%;
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
  }

  .dialog:focus-visible {
    outline: 3px solid var(--color-focus, #1f5fbf);
    outline-offset: 2px;
  }

  .dialog__title {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
  }

  .dialog__desc {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
  }

  .dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  @media (max-width: 480px) {
    .run-card__meta {
      grid-template-columns: 1fr;
    }

    .run-card__actions {
      flex-direction: column;
    }

    .btn {
      width: 100%;
    }

    .dialog__actions {
      flex-direction: column-reverse;
    }
  }
</style>

<script>
  import { onMount } from 'svelte';
  import { createRunApi } from '../lib/runApi.js';
  import { elapsedMs, formatElapsed, stageLabel } from '../lib/runFormat.js';

  /** @type {{ api?: ReturnType<typeof createRunApi>, now?: () => number }} */
  export let api = createRunApi();
  export let now = () => Date.now();

  /** @type {import('../lib/runApi.js').RunView[]} */
  let runs = [];
  let loading = true;
  let loadError = '';
  let tick = 0;

  /** @type {{ runId: string, action: 'retry'|'resume' } | null} */
  let pendingConfirm = null;
  /** @type {Record<string, { state: 'idle'|'working'|'ok'|'error', message: string }>} */
  let actionState = {};

  let confirmDialog;
  let confirmPrimaryButton;
  let lastFocused = null;

  onMount(async () => {
    await refresh();
    const timer = setInterval(() => { tick += 1; }, 1000);
    return () => clearInterval(timer);
  });

  async function refresh() {
    loading = true;
    loadError = '';
    try {
      runs = await api.listRuns();
    } catch (err) {
      loadError = err instanceof Error ? err.message : String(err);
    } finally {
      loading = false;
    }
  }

  /**
   * @param {string} runId
   * @param {'retry'|'resume'} action
   */
  function requestAction(runId, action) {
    lastFocused = document.activeElement;
    pendingConfirm = { runId, action };
    queueMicrotask(() => {
      if (confirmDialog) confirmDialog.showModal();
      if (confirmPrimaryButton) confirmPrimaryButton.focus();
    });
  }

  function cancelConfirm() {
    pendingConfirm = null;
    if (confirmDialog && confirmDialog.open) confirmDialog.close();
    if (lastFocused && typeof lastFocused.focus === 'function') lastFocused.focus();
  }

  async function confirmAction() {
    if (!pendingConfirm) return;
    const { runId, action } = pendingConfirm;
    pendingConfirm = null;
    if (confirmDialog && confirmDialog.open) confirmDialog.close();

    actionState = { ...actionState, [runId]: { state: 'working', message: `${labelFor(action)} in progress…` } };
    try {
      const updated = action === 'retry' ? await api.retryRun(runId) : await api.resumeRun(runId);
      runs = runs.map((r) => (r.id === runId ? { ...r, ...updated } : r));
      actionState = { ...actionState, [runId]: { state: 'ok', message: `${labelFor(action)} accepted.` } };
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      actionState = { ...actionState, [runId]: { state: 'error', message: `${labelFor(action)} failed: ${message}` } };
    }
  }

  /**
   * @param {'retry'|'resume'} action
   */
  function labelFor(action) {
    return action === 'retry' ? 'Retry' : 'Resume';
  }

  /**
   * @param {KeyboardEvent} event
   */
  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelConfirm();
    }
  }

  $: pendingRun = pendingConfirm ? runs.find((r) => r.id === pendingConfirm.runId) : null;
</script>

<section class="run-surface" aria-labelledby="run-surface-title">
  <header class="run-surface__header">
    <h2 id="run-surface-title">Pipeline runs</h2>
    <button type="button" class="btn btn--ghost" on:click={refresh} disabled={loading}>
      {loading ? 'Refreshing…' : 'Refresh'}
    </button>
  </header>

  {#if loadError}
    <p class="alert alert--error" role="alert">Could not load runs: {loadError}</p>
  {/if}

  {#if loading && runs.length === 0}
    <p class="muted" role="status">Loading runs…</p>
  {:else if runs.length === 0}
    <p class="muted" role="status">No runs yet.</p>
  {:else}
    <ul class="run-list" aria-label="Pipeline runs">
      {#each runs as run (run.id)}
        {@const state = actionState[run.id]}
        <li class="run-card" class:run-card--failed={run.status === 'failed'} data-status={run.status}>
          <div class="run-card__main">
            <h3 class="run-card__title">{run.pipelineName}</h3>
            <span class="badge badge--{run.status}">{run.status}</span>
          </div>
          <dl class="run-card__meta">
            <div>
              <dt>Current stage</dt>
              <dd>{stageLabel(run.currentStage)}</dd>
            </div>
            <div>
              <dt>Last completed</dt>
              <dd>{stageLabel(run.lastCompletedStage)}</dd>
            </div>
            <div>
              <dt>Elapsed</dt>
              <dd>{formatElapsed(elapsedMs(run, now()))}</dd>
            </div>
          </dl>
          <div class="run-card__actions">
            {#if run.status === 'failed'}
              <button
                type="button"
                class="btn btn--danger"
                on:click={() => requestAction(run.id, 'retry')}
                disabled={state?.state === 'working'}
              >
                Retry
              </button>
            {/if}
            {#if run.status === 'failed' || run.status === 'queued'}
              <button
                type="button"
                class="btn btn--secondary"
                on:click={() => requestAction(run.id, 'resume')}
                disabled={state?.state === 'working'}
              >
                Resume
              </button>
            {/if}
          </div>
          {#if state}
            <p
              class="action-status action-status--{state.state}"
              role={state.state === 'error' ? 'alert' : 'status'}
            >
              {state.message}
            </p>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

<dialog
  bind:this={confirmDialog}
  class="confirm-dialog"
  aria-labelledby="confirm-title"
  aria-describedby="confirm-body"
  on:keydown={onDialogKeydown}
>
  {#if pendingConfirm}
    <h2 id="confirm-title">{labelFor(pendingConfirm.action)} run?</h2>
    <p id="confirm-body">
      This will {pendingConfirm.action === 'retry' ? 'restart' : 'resume'} the run
      <strong>{pendingRun ? pendingRun.pipelineName : pendingConfirm.runId}</strong>.
      Continue?
    </p>
    <div class="confirm-dialog__actions">
      <button type="button" class="btn btn--ghost" on:click={cancelConfirm}>Cancel</button>
      <button
        type="button"
        class="btn btn--danger"
        bind:this={confirmPrimaryButton}
        on:click={confirmAction}
      >
        Confirm {labelFor(pendingConfirm.action)}
      </button>
    </div>
  {/if}
</dialog>

<style>
  .run-surface {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    padding: var(--space-4, 1rem);
    color: var(--color-text, #1a1a1a);
    background: var(--color-surface, #ffffff);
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

  .run-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
  }

  .run-card {
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 8px);
    padding: var(--space-3, 0.75rem);
    display: flex;
    flex-direction: column;
    gap: var(--space-2, 0.5rem);
    background: var(--color-surface, #ffffff);
  }

  .run-card--failed {
    border-left: 4px solid var(--color-danger, #b3261e);
    background: var(--color-danger-subtle, #fdf2f2);
  }

  .run-card__main {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__title {
    margin: 0;
    font-size: var(--font-size-md, 1rem);
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__meta dt {
    font-size: var(--font-size-xs, 0.75rem);
    color: var(--color-text-muted, #5a5a5a);
    margin: 0;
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

  .badge {
    display: inline-block;
    padding: 0.125rem 0.5rem;
    border-radius: var(--radius-pill, 999px);
    font-size: var(--font-size-xs, 0.75rem);
    text-transform: uppercase;
    letter-spacing: 0.03em;
    background: var(--color-neutral-subtle, #ececec);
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

  .badge--succeeded {
    background: var(--color-success, #1e7a3c);
    color: var(--color-on-success, #ffffff);
  }

  .btn {
    font: inherit;
    padding: 0.5rem 0.875rem;
    border-radius: var(--radius-sm, 6px);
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

  .btn--danger {
    background: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .btn--secondary {
    background: var(--color-neutral-subtle, #ececec);
    color: var(--color-text, #1a1a1a);
  }

  .btn--ghost {
    background: transparent;
    border-color: var(--color-border, #d0d0d0);
    color: var(--color-text, #1a1a1a);
  }

  .alert--error {
    color: var(--color-danger, #b3261e);
    background: var(--color-danger-subtle, #fdf2f2);
    padding: var(--space-2, 0.5rem);
    border-radius: var(--radius-sm, 6px);
  }

  .muted {
    color: var(--color-text-muted, #5a5a5a);
  }

  .action-status {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
  }

  .action-status--working {
    color: var(--color-accent, #1f5fbf);
  }

  .action-status--ok {
    color: var(--color-success, #1e7a3c);
  }

  .action-status--error {
    color: var(--color-danger, #b3261e);
  }

  .confirm-dialog {
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 8px);
    padding: var(--space-4, 1rem);
    max-width: min(28rem, 90vw);
  }

  .confirm-dialog::backdrop {
    background: rgba(0, 0, 0, 0.4);
  }

  .confirm-dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    margin-top: var(--space-3, 0.75rem);
    flex-wrap: wrap;
  }

  @media (max-width: 480px) {
    .run-card__meta {
      grid-template-columns: 1fr;
    }

    .run-card__actions .btn {
      flex: 1 1 auto;
    }
  }
</style>

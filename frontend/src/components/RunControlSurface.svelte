<script>
  import { onMount } from 'svelte';
  import { createRunApi, formatElapsed, RUN_STATUS } from '../lib/runApi.js';

  /** @type {{ api?: ReturnType<typeof createRunApi> }} */
  export let api = undefined;

  const client = api || createRunApi();

  /** @type {Array<ReturnType<typeof import('../lib/runApi.js').normalizeRun>>} */
  let runs = [];
  let loading = true;
  let loadError = '';

  /** @type {{ runId: string, action: 'retry' | 'resume' } | null} */
  let pendingConfirm = null;
  /** @type {string | null} */
  let inFlightRunId = null;
  /** @type {string} */
  let actionMessage = '';
  /** @type {string} */
  let actionError = '';

  let confirmDialog;
  let confirmButton;
  let lastFocused = null;

  onMount(loadRuns);

  async function loadRuns() {
    loading = true;
    loadError = '';
    try {
      runs = await client.listRuns();
    } catch (err) {
      loadError = err && err.message ? err.message : 'Unable to load runs.';
    } finally {
      loading = false;
    }
  }

  function isFailed(run) {
    return run.status === RUN_STATUS.FAILED;
  }

  function canRetry(run) {
    return isFailed(run);
  }

  function canResume(run) {
    return run.status === RUN_STATUS.PENDING;
  }

  function requestAction(run, action) {
    actionMessage = '';
    actionError = '';
    lastFocused = document.activeElement;
    pendingConfirm = { runId: run.id, action };
    queueMicrotask(() => {
      if (confirmDialog && confirmDialog.showModal) {
        confirmDialog.showModal();
      }
      if (confirmButton) confirmButton.focus();
    });
  }

  function cancelConfirm() {
    pendingConfirm = null;
    if (confirmDialog && confirmDialog.open) confirmDialog.close();
    if (lastFocused && lastFocused.focus) lastFocused.focus();
  }

  async function confirmAction() {
    if (!pendingConfirm) return;
    const { runId, action } = pendingConfirm;
    pendingConfirm = null;
    if (confirmDialog && confirmDialog.open) confirmDialog.close();

    inFlightRunId = runId;
    actionMessage = '';
    actionError = '';
    try {
      if (action === 'retry') {
        await client.retryRun(runId);
        actionMessage = 'Retry requested for run ' + runId + '.';
      } else {
        await client.resumeRun(runId);
        actionMessage = 'Resume requested for run ' + runId + '.';
      }
      await loadRuns();
    } catch (err) {
      actionError = err && err.message ? err.message : 'Action failed.';
    } finally {
      inFlightRunId = null;
    }
  }

  function confirmLabel() {
    if (!pendingConfirm) return '';
    return pendingConfirm.action === 'retry' ? 'Retry' : 'Resume';
  }
</script>

<section class="run-surface" aria-labelledby="run-surface-title">
  <header class="run-surface__header">
    <h2 id="run-surface-title">Pipeline runs</h2>
    <button type="button" class="btn btn--ghost" on:click={loadRuns} disabled={loading}>
      Refresh
    </button>
  </header>

  {#if loading}
    <p class="run-surface__status" role="status">Loading runs\u2026</p>
  {:else if loadError}
    <p class="run-surface__error" role="alert">{loadError}</p>
  {:else if runs.length === 0}
    <p class="run-surface__status" role="status">No runs yet.</p>
  {:else}
    <ul class="run-list" aria-label="Pipeline runs">
      {#each runs as run (run.id)}
        <li class="run-card" class:run-card--failed={isFailed(run)}>
          <div class="run-card__main">
            <span class="run-card__id">{run.id}</span>
            <span
              class="run-card__badge"
              class:run-card__badge--failed={isFailed(run)}
              aria-label={'Status: ' + run.status}
            >{run.status}</span>
          </div>
          <dl class="run-card__meta">
            <div>
              <dt>Current stage</dt>
              <dd>{run.currentStage || '\u2014'}</dd>
            </div>
            <div>
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage || '\u2014'}</dd>
            </div>
            <div>
              <dt>Elapsed</dt>
              <dd>{formatElapsed(run.elapsedMs)}</dd>
            </div>
          </dl>
          <div class="run-card__actions">
            {#if canRetry(run)}
              <button
                type="button"
                class="btn btn--danger"
                on:click={() => requestAction(run, 'retry')}
                disabled={inFlightRunId === run.id}
                aria-label={'Retry run ' + run.id}
              >
                {inFlightRunId === run.id ? 'Retrying\u2026' : 'Retry'}
              </button>
            {/if}
            {#if canResume(run)}
              <button
                type="button"
                class="btn"
                on:click={() => requestAction(run, 'resume')}
                disabled={inFlightRunId === run.id}
                aria-label={'Resume run ' + run.id}
              >
                {inFlightRunId === run.id ? 'Resuming\u2026' : 'Resume'}
              </button>
            {/if}
          </div>
        </li>
      {/each}
    </ul>
  {/if}

  {#if actionMessage}
    <p class="run-surface__notice" role="status">{actionMessage}</p>
  {/if}
  {#if actionError}
    <p class="run-surface__error" role="alert">{actionError}</p>
  {/if}
</section>

<dialog bind:this={confirmDialog} class="confirm-dialog" aria-labelledby="confirm-title">
  <h3 id="confirm-title">Confirm {confirmLabel().toLowerCase()}</h3>
  <p>
    {#if pendingConfirm}
      Are you sure you want to {confirmLabel().toLowerCase()} run <strong>{pendingConfirm.runId}</strong>?
    {/if}
  </p>
  <div class="confirm-dialog__actions">
    <button type="button" class="btn btn--ghost" on:click={cancelConfirm}>Cancel</button>
    <button type="button" class="btn btn--danger" bind:this={confirmButton} on:click={confirmAction}>
      {confirmLabel()}
    </button>
  </div>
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
  }

  .run-surface__header h2 {
    margin: 0;
    font-size: 1.25rem;
    line-height: 1.3;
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
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
  }

  .run-card--failed {
    border-color: var(--color-danger, #b3261e);
    border-left-width: 4px;
  }

  .run-card__main {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
  }

  .run-card__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: 0.95rem;
    word-break: break-all;
  }

  .run-card__badge {
    padding: 0.125rem 0.5rem;
    border-radius: var(--radius-sm, 4px);
    font-size: 0.75rem;
    font-weight: 600;
    letter-spacing: 0.02em;
    background: var(--color-neutral-100, #eeeeee);
    color: var(--color-text, #1a1a1a);
  }

  .run-card__badge--failed {
    background: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__meta dt {
    font-size: 0.75rem;
    color: var(--color-text-muted, #555555);
  }

  .run-card__meta dd {
    margin: 0;
    font-size: 0.9rem;
  }

  .run-card__actions {
    display: flex;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .btn {
    font: inherit;
    padding: 0.5rem 0.875rem;
    border-radius: var(--radius-sm, 4px);
    border: 1px solid var(--color-border, #d0d0d0);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    cursor: pointer;
  }

  .btn:disabled {
    opacity: 0.6;
    cursor: progress;
  }

  .btn--ghost {
    background: transparent;
  }

  .btn--danger {
    background: var(--color-danger, #b3261e);
    border-color: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #0b57d0);
    outline-offset: 2px;
  }

  .run-surface__status,
  .run-surface__notice {
    margin: 0;
    color: var(--color-text-muted, #555555);
  }

  .run-surface__error {
    margin: 0;
    color: var(--color-danger, #b3261e);
    font-weight: 600;
  }

  .confirm-dialog {
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 6px);
    padding: var(--space-4, 1rem);
    max-width: 28rem;
    width: calc(100% - 2rem);
  }

  .confirm-dialog::backdrop {
    background: rgba(0, 0, 0, 0.4);
  }

  .confirm-dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    margin-top: var(--space-3, 0.75rem);
  }

  @media (max-width: 480px) {
    .run-card__meta {
      grid-template-columns: 1fr;
    }

    .run-card__actions {
      flex-direction: column;
    }

    .run-card__actions .btn {
      width: 100%;
    }
  }
</style>

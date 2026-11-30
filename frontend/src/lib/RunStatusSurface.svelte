<script>
  import { onMount } from 'svelte';
  import {
    fetchRuns,
    retryRun,
    resumeRun,
    formatElapsed,
    normalizeRun
  } from './runStatusApi.js';

  /**
   * Operator run-status and control surface.
   *
   * Renders running and failed pipelines with their current stage, last
   * completed stage and elapsed time. Failed runs are visually distinct and
   * expose retry/resume actions behind a confirmation dialog.
   *
   * Props are injectable so tests can supply deterministic data and a stub
   * fetch implementation.
   */
  export let api = {
    fetchRuns,
    retryRun,
    resumeRun
  };
  export let initialRuns = null;
  export let pollIntervalMs = 0;

  let runs = [];
  let loading = false;
  let loadError = null;
  let pendingAction = null;
  let actionInFlight = false;
  let actionOutcome = null;
  let dialogRef = null;
  let triggerRef = null;

  function applyRuns(rawRuns) {
    runs = (rawRuns || []).map(normalizeRun);
  }

  async function load() {
    loading = true;
    loadError = null;
    try {
      const raw = await api.fetchRuns();
      applyRuns(raw);
    } catch (err) {
      loadError = err && err.message ? err.message : 'Unable to load runs.';
    } finally {
      loading = false;
    }
  }

  onMount(() => {
    if (initialRuns) {
      applyRuns(initialRuns);
    } else {
      load();
    }
    if (pollIntervalMs > 0) {
      const handle = setInterval(load, pollIntervalMs);
      return () => clearInterval(handle);
    }
    return undefined;
  });

  function openConfirm(run, action) {
    pendingAction = { run, action };
    actionOutcome = null;
    queueMicrotask(() => {
      if (dialogRef) {
        dialogRef.focus();
      }
    });
  }

  function closeConfirm() {
    if (actionInFlight) {
      return;
    }
    pendingAction = null;
    if (triggerRef) {
      triggerRef.focus();
    }
  }

  function handleDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      closeConfirm();
    }
  }

  async function confirmAction() {
    if (!pendingAction || actionInFlight) {
      return;
    }
    const { run, action } = pendingAction;
    actionInFlight = true;
    actionOutcome = null;
    try {
      if (action === 'retry') {
        await api.retryRun(run.id);
      } else {
        await api.resumeRun(run.id);
      }
      actionOutcome = {
        kind: 'success',
        message: `${action === 'retry' ? 'Retry' : 'Resume'} requested for run ${run.id}.`
      };
      pendingAction = null;
      await load();
    } catch (err) {
      actionOutcome = {
        kind: 'error',
        message: err && err.message ? err.message : 'Action failed.'
      };
    } finally {
      actionInFlight = false;
    }
  }

  function rememberTrigger(event) {
    triggerRef = event.currentTarget;
  }
</script>

<section class="run-surface" aria-labelledby="run-surface-heading">
  <header class="run-surface__header">
    <h2 id="run-surface-heading">Pipeline runs</h2>
    <button
      type="button"
      class="run-surface__refresh"
      on:click={load}
      disabled={loading}
    >
      {loading ? 'Refreshing…' : 'Refresh'}
    </button>
  </header>

  {#if loadError}
    <p class="run-surface__error" role="alert">{loadError}</p>
  {/if}

  {#if actionOutcome}
    <p
      class:run-surface__outcome--error={actionOutcome.kind === 'error'}
      class="run-surface__outcome"
      role="status"
    >
      {actionOutcome.message}
    </p>
  {/if}

  {#if runs.length === 0 && !loading}
    <p class="run-surface__empty">No runs to display.</p>
  {:else}
    <ul class="run-list" aria-label="Pipeline runs">
      {#each runs as run (run.id)}
        <li
          class:run-list__item--failed={run.isFailed}
          class:run-list__item--running={run.isRunning}
          class="run-list__item"
        >
          <div class="run-list__identity">
            <span class="run-list__id">Run {run.id}</span>
            <span class="run-list__status">{run.status}</span>
          </div>
          <dl class="run-list__meta">
            <div>
              <dt>Current stage</dt>
              <dd>{run.currentStage || '—'}</dd>
            </div>
            <div>
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage || '—'}</dd>
            </div>
            <div>
              <dt>Elapsed</dt>
              <dd>{formatElapsed(run.elapsedMs)}</dd>
            </div>
          </dl>
          {#if run.isFailed && run.failureReason}
            <p class="run-list__failure">{run.failureReason}</p>
          {/if}
          {#if run.isFailed}
            <div class="run-list__actions">
              <button
                type="button"
                class="run-list__action"
                on:click={(event) => { rememberTrigger(event); openConfirm(run, 'retry'); }}
              >
                Retry
              </button>
              <button
                type="button"
                class="run-list__action run-list__action--secondary"
                on:click={(event) => { rememberTrigger(event); openConfirm(run, 'resume'); }}
              >
                Resume
              </button>
            </div>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if pendingAction}
  <div class="confirm-backdrop" role="presentation">
    <div
      class="confirm-dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-body"
      tabindex="-1"
      bind:this={dialogRef}
      on:keydown={handleDialogKeydown}
    >
      <h3 id="confirm-title">
        {pendingAction.action === 'retry' ? 'Retry' : 'Resume'} run {pendingAction.run.id}?
      </h3>
      <p id="confirm-body">
        This will {pendingAction.action === 'retry' ? 'restart the failed run' : 'resume the run from its last completed stage'}.
      </p>
      <div class="confirm-dialog__actions">
        <button
          type="button"
          class="confirm-dialog__cancel"
          on:click={closeConfirm}
          disabled={actionInFlight}
        >
          Cancel
        </button>
        <button
          type="button"
          class="confirm-dialog__confirm"
          on:click={confirmAction}
          disabled={actionInFlight}
        >
          {actionInFlight ? 'Working…' : 'Confirm'}
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  .run-surface {
    --surface-bg: var(--color-surface, #ffffff);
    --surface-fg: var(--color-on-surface, #1a1a1a);
    --surface-muted: var(--color-on-surface-muted, #4a4a4a);
    --surface-border: var(--color-border, #d0d0d0);
    --surface-accent: var(--color-accent, #0b5fff);
    --surface-danger: var(--color-danger, #b3261e);
    --surface-danger-bg: var(--color-danger-surface, #fdecea);
    --surface-focus: var(--color-focus, #0b5fff);
    --surface-radius: var(--radius-md, 0.5rem);
    --surface-gap: var(--space-md, 1rem);

    background: var(--surface-bg);
    color: var(--surface-fg);
    padding: var(--surface-gap);
    border-radius: var(--surface-radius);
    font-size: 1rem;
    line-height: 1.5;
  }

  .run-surface__header {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 0.5rem;
    margin-bottom: var(--surface-gap);
  }

  .run-surface__header h2 {
    font-size: 1.25rem;
    margin: 0;
  }

  .run-surface__refresh,
  .run-list__action,
  .confirm-dialog__cancel,
  .confirm-dialog__confirm {
    font: inherit;
    padding: 0.5rem 0.875rem;
    border-radius: var(--surface-radius);
    border: 1px solid var(--surface-border);
    background: var(--surface-bg);
    color: var(--surface-fg);
    cursor: pointer;
    min-height: 2.75rem;
  }

  .run-surface__refresh:focus-visible,
  .run-list__action:focus-visible,
  .confirm-dialog__cancel:focus-visible,
  .confirm-dialog__confirm:focus-visible {
    outline: 3px solid var(--surface-focus);
    outline-offset: 2px;
  }

  .run-surface__refresh:disabled,
  .run-list__action:disabled,
  .confirm-dialog__cancel:disabled,
  .confirm-dialog__confirm:disabled {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .run-surface__error {
    color: var(--surface-danger);
    margin: 0 0 var(--surface-gap);
  }

  .run-surface__outcome {
    margin: 0 0 var(--surface-gap);
    color: var(--surface-fg);
  }

  .run-surface__outcome--error {
    color: var(--surface-danger);
  }

  .run-surface__empty {
    color: var(--surface-muted);
    margin: 0;
  }

  .run-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: 0.75rem;
  }

  .run-list__item {
    border: 1px solid var(--surface-border);
    border-radius: var(--surface-radius);
    padding: 0.75rem;
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
  }

  .run-list__item--failed {
    border-color: var(--surface-danger);
    background: var(--surface-danger-bg);
  }

  .run-list__identity {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    gap: 0.5rem;
  }

  .run-list__id {
    font-weight: 600;
  }

  .run-list__status {
    text-transform: uppercase;
    font-size: 0.75rem;
    letter-spacing: 0.05em;
    color: var(--surface-muted);
  }

  .run-list__item--failed .run-list__status {
    color: var(--surface-danger);
    font-weight: 700;
  }

  .run-list__meta {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(9rem, 1fr));
    gap: 0.5rem;
    margin: 0;
  }

  .run-list__meta dt {
    font-size: 0.75rem;
    text-transform: uppercase;
    letter-spacing: 0.05em;
    color: var(--surface-muted);
  }

  .run-list__meta dd {
    margin: 0;
    font-variant-numeric: tabular-nums;
  }

  .run-list__failure {
    margin: 0;
    color: var(--surface-danger);
  }

  .run-list__actions {
    display: flex;
    flex-wrap: wrap;
    gap: 0.5rem;
  }

  .run-list__action {
    background: var(--surface-accent);
    color: #ffffff;
    border-color: var(--surface-accent);
  }

  .run-list__action--secondary {
    background: var(--surface-bg);
    color: var(--surface-fg);
    border-color: var(--surface-border);
  }

  .confirm-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.5);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 1rem;
    z-index: 1000;
  }

  .confirm-dialog {
    background: var(--color-surface, #ffffff);
    color: var(--color-on-surface, #1a1a1a);
    border-radius: var(--radius-md, 0.5rem);
    padding: 1.25rem;
    max-width: 28rem;
    width: 100%;
    box-shadow: 0 10px 30px rgba(0, 0, 0, 0.25);
  }

  .confirm-dialog:focus-visible {
    outline: 3px solid var(--color-focus, #0b5fff);
    outline-offset: 2px;
  }

  .confirm-dialog h3 {
    margin: 0 0 0.5rem;
    font-size: 1.125rem;
  }

  .confirm-dialog p {
    margin: 0 0 1rem;
  }

  .confirm-dialog__actions {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 0.5rem;
  }

  .confirm-dialog__confirm {
    background: var(--color-danger, #b3261e);
    color: #ffffff;
    border-color: var(--color-danger, #b3261e);
  }

  @media (max-width: 480px) {
    .run-surface {
      padding: 0.75rem;
    }

    .run-list__meta {
      grid-template-columns: 1fr;
    }

    .run-list__actions {
      flex-direction: column;
    }

    .run-list__action {
      width: 100%;
    }

    .confirm-dialog__actions {
      flex-direction: column-reverse;
    }

    .confirm-dialog__cancel,
    .confirm-dialog__confirm {
      width: 100%;
    }
  }
</style>

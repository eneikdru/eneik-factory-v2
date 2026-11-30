<script>
  import { onMount, tick } from 'svelte';
  import {
    fetchRuns,
    retryRun,
    resumeRun,
    formatElapsed
  } from '../lib/runsApi.js';

  /** @type {Array<import('../lib/runsApi.js').RunSummary>} */
  let runs = [];
  let loading = true;
  let loadError = '';
  let now = Date.now();

  /** @type {{ runId: string, action: 'retry' | 'resume' } | null} */
  let pendingConfirm = null;
  /** @type {string | null} */
  let inFlightRunId = null;
  /** @type {{ runId: string, kind: 'success' | 'error', message: string } | null} */
  let outcome = null;

  let confirmDialog;
  let confirmPrimaryButton;
  let liveRegion;

  let clockTimer;

  onMount(async () => {
    clockTimer = setInterval(() => {
      now = Date.now();
    }, 1000);
    await load();
    return () => clearInterval(clockTimer);
  });

  async function load() {
    loading = true;
    loadError = '';
    try {
      runs = await fetchRuns();
    } catch (error) {
      loadError = error instanceof Error ? error.message : String(error);
    } finally {
      loading = false;
    }
  }

  /**
   * @param {import('../lib/runsApi.js').RunSummary} run
   */
  function isFailed(run) {
    return run.status === 'failed';
  }

  /**
   * @param {import('../lib/runsApi.js').RunSummary} run
   */
  function isResumable(run) {
    return run.status === 'paused' || run.status === 'interrupted';
  }

  /**
   * @param {string} runId
   * @param {'retry' | 'resume'} action
   */
  async function openConfirm(runId, action) {
    pendingConfirm = { runId, action };
    await tick();
    if (confirmDialog) {
      confirmDialog.showModal();
      confirmPrimaryButton?.focus();
    }
  }

  function closeConfirm() {
    if (confirmDialog && confirmDialog.open) {
      confirmDialog.close();
    }
    pendingConfirm = null;
  }

  async function confirmAction() {
    if (!pendingConfirm) {
      return;
    }
    const { runId, action } = pendingConfirm;
    closeConfirm();
    inFlightRunId = runId;
    outcome = null;
    try {
      const updated =
        action === 'retry' ? await retryRun(runId) : await resumeRun(runId);
      runs = runs.map((run) => (run.id === runId ? updated : run));
      outcome = {
        runId,
        kind: 'success',
        message:
          action === 'retry'
            ? `Retry accepted for run ${runId}.`
            : `Resume accepted for run ${runId}.`
      };
    } catch (error) {
      outcome = {
        runId,
        kind: 'error',
        message: `${action === 'retry' ? 'Retry' : 'Resume'} failed for run ${runId}: ${
          error instanceof Error ? error.message : String(error)
        }`
      };
    } finally {
      inFlightRunId = null;
      await tick();
      liveRegion?.focus();
    }
  }
</script>

<section class="run-surface" aria-labelledby="run-surface-title">
  <header class="run-surface__header">
    <h2 id="run-surface-title">Pipeline runs</h2>
    <button
      type="button"
      class="btn btn--ghost"
      on:click={load}
      disabled={loading}
    >
      {loading ? 'Refreshing…' : 'Refresh'}
    </button>
  </header>

  {#if loadError}
    <p class="notice notice--error" role="alert">
      Could not load runs: {loadError}
    </p>
  {/if}

  <div
    class="visually-hidden"
    role="status"
    aria-live="polite"
    tabindex="-1"
    bind:this={liveRegion}
  >
    {outcome ? outcome.message : ''}
  </div>

  {#if loading && runs.length === 0}
    <ul class="run-list" aria-busy="true">
      {#each [1, 2, 3] as skeleton}
        <li class="run-card run-card--skeleton" aria-hidden="true">
          <span class="skeleton-line skeleton-line--wide"></span>
          <span class="skeleton-line"></span>
        </li>
      {/each}
    </ul>
  {:else if runs.length === 0}
    <p class="empty">No running or failed pipelines right now.</p>
  {:else}
    <ul class="run-list">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={isFailed(run)}
          data-status={run.status}
        >
          <div class="run-card__identity">
            <span class="run-card__id">{run.id}</span>
            <span class="badge" class:badge--failed={isFailed(run)}>
              {run.status}
            </span>
          </div>

          <dl class="run-card__facts">
            <div>
              <dt>Current stage</dt>
              <dd>{run.currentStage}</dd>
            </div>
            <div>
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage ?? '—'}</dd>
            </div>
            <div>
              <dt>Elapsed</dt>
              <dd>{formatElapsed(run.startedAt, run.finishedAt, now)}</dd>
            </div>
          </dl>

          <div class="run-card__actions">
            {#if isFailed(run)}
              <button
                type="button"
                class="btn btn--danger"
                on:click={() => openConfirm(run.id, 'retry')}
                disabled={inFlightRunId === run.id}
                aria-describedby={`retry-hint-${run.id}`}
              >
                {inFlightRunId === run.id ? 'Retrying…' : 'Retry'}
              </button>
              <span id={`retry-hint-${run.id}`} class="visually-hidden">
                Retry requires confirmation.
              </span>
            {:else if isResumable(run)}
              <button
                type="button"
                class="btn"
                on:click={() => openConfirm(run.id, 'resume')}
                disabled={inFlightRunId === run.id}
              >
                {inFlightRunId === run.id ? 'Resuming…' : 'Resume'}
              </button>
            {/if}
          </div>

          {#if outcome && outcome.runId === run.id}
            <p
              class="notice"
              class:notice--error={outcome.kind === 'error'}
              class:notice--success={outcome.kind === 'success'}
              role={outcome.kind === 'error' ? 'alert' : 'status'}
            >
              {outcome.message}
            </p>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

<dialog
  class="confirm-dialog"
  bind:this={confirmDialog}
  aria-labelledby="confirm-title"
  on:close={() => (pendingConfirm = null)}
>
  <h2 id="confirm-title">Confirm action</h2>
  <p>
    {#if pendingConfirm}
      {pendingConfirm.action === 'retry'
        ? `Retry run ${pendingConfirm.runId}? This re-runs the failed stage.`
        : `Resume run ${pendingConfirm.runId}?`}
    {/if}
  </p>
  <div class="confirm-dialog__actions">
    <button type="button" class="btn btn--ghost" on:click={closeConfirm}>
      Cancel
    </button>
    <button
      type="button"
      class="btn btn--danger"
      bind:this={confirmPrimaryButton}
      on:click={confirmAction}
    >
      Confirm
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
    flex-wrap: wrap;
  }

  .run-surface__header h2 {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
    line-height: 1.3;
  }

  .run-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    gap: var(--space-3, 0.75rem);
    grid-template-columns: repeat(auto-fill, minmax(18rem, 1fr));
  }

  .run-card {
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
    padding: var(--space-3, 0.75rem);
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
    min-width: 0;
  }

  .run-card--failed {
    border-color: var(--color-danger, #b3261e);
    border-left-width: 4px;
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
    overflow-wrap: anywhere;
  }

  .badge {
    padding: 0.125rem 0.5rem;
    border-radius: var(--radius-pill, 999px);
    font-size: var(--font-size-xs, 0.75rem);
    text-transform: uppercase;
    letter-spacing: 0.04em;
    background: var(--color-neutral-100, #eeeeee);
    color: var(--color-text, #1a1a1a);
  }

  .badge--failed {
    background: var(--color-danger-surface, #fdecea);
    color: var(--color-danger, #b3261e);
  }

  .run-card__facts {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(7rem, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__facts dt {
    font-size: var(--font-size-xs, 0.75rem);
    color: var(--color-text-muted, #555555);
    margin: 0;
  }

  .run-card__facts dd {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
    overflow-wrap: anywhere;
  }

  .run-card__actions {
    display: flex;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .btn {
    font: inherit;
    padding: 0.5rem 0.875rem;
    border-radius: var(--radius-md, 6px);
    border: 1px solid var(--color-border, #d0d0d0);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    cursor: pointer;
    min-height: 2.75rem;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #0b57d0);
    outline-offset: 2px;
  }

  .btn:disabled {
    cursor: progress;
    opacity: 0.7;
  }

  .btn--danger {
    border-color: var(--color-danger, #b3261e);
    color: var(--color-danger, #b3261e);
  }

  .btn--ghost {
    background: transparent;
  }

  .notice {
    margin: 0;
    padding: var(--space-2, 0.5rem);
    border-radius: var(--radius-md, 6px);
    font-size: var(--font-size-sm, 0.875rem);
  }

  .notice--error {
    background: var(--color-danger-surface, #fdecea);
    color: var(--color-danger, #b3261e);
  }

  .notice--success {
    background: var(--color-success-surface, #e6f4ea);
    color: var(--color-success, #1e6b34);
  }

  .empty {
    margin: 0;
    color: var(--color-text-muted, #555555);
  }

  .run-card--skeleton {
    min-height: 6rem;
  }

  .skeleton-line {
    display: block;
    height: 0.75rem;
    width: 60%;
    border-radius: var(--radius-sm, 4px);
    background: var(--color-neutral-100, #eeeeee);
  }

  .skeleton-line--wide {
    width: 90%;
  }

  .confirm-dialog {
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 6px);
    padding: var(--space-4, 1rem);
    max-width: min(28rem, calc(100vw - 2rem));
    color: var(--color-text, #1a1a1a);
    background: var(--color-surface, #ffffff);
  }

  .confirm-dialog::backdrop {
    background: rgba(0, 0, 0, 0.4);
  }

  .confirm-dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .visually-hidden {
    position: absolute;
    width: 1px;
    height: 1px;
    padding: 0;
    margin: -1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
    border: 0;
  }

  @media (max-width: 480px) {
    .run-list {
      grid-template-columns: 1fr;
    }

    .run-card__actions .btn {
      flex: 1 1 auto;
    }
  }
</style>

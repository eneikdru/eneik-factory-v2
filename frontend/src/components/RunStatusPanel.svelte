<script>
  import { onMount } from 'svelte';
  import { createRunStatusApi, elapsedMs, formatDuration } from '../lib/runStatusApi.js';

  /**
   * Operator run-status and control surface.
   *
   * Props are injectable so the component is testable without network or clock
   * access:
   *  - api: an object shaped like createRunStatusApi(...)
   *  - now: () => epoch ms, defaults to Date.now
   */
  export let api = createRunStatusApi();
  export let now = () => Date.now();
  export let pollIntervalMs = 5000;

  /** @type {import('../lib/runStatusApi.js').RunView[]} */
  let runs = [];
  let loading = true;
  let loadError = '';
  let clock = now();

  /** @type {{ runId: string, action: 'retry'|'resume' } | null} */
  let pendingConfirm = null;
  /** @type {string | null} */
  let inFlightRunId = null;
  /** @type {{ runId: string, kind: 'success'|'error', message: string } | null} */
  let outcome = null;

  let confirmDialog;
  let confirmButton;
  let triggerElement = null;

  const ACTION_LABEL = { retry: 'Retry', resume: 'Resume' };

  async function loadRuns() {
    try {
      runs = await api.listRuns();
      loadError = '';
    } catch (error) {
      loadError = error?.message || 'Could not load runs.';
    } finally {
      loading = false;
    }
  }

  onMount(() => {
    loadRuns();
    const tick = setInterval(() => {
      clock = now();
    }, 1000);
    const poll = pollIntervalMs > 0
      ? setInterval(() => {
          loadRuns();
        }, pollIntervalMs)
      : null;
    return () => {
      clearInterval(tick);
      if (poll) clearInterval(poll);
    };
  });

  /**
   * @param {string} runId
   * @param {'retry'|'resume'} action
   * @param {Event} event
   */
  function askConfirmation(runId, action, event) {
    triggerElement = event?.currentTarget ?? null;
    pendingConfirm = { runId, action };
    outcome = null;
    queueMicrotask(() => {
      if (confirmDialog) confirmDialog.showModal();
      if (confirmButton) confirmButton.focus();
    });
  }

  function cancelConfirmation() {
    if (confirmDialog) confirmDialog.close();
    pendingConfirm = null;
    if (triggerElement && typeof triggerElement.focus === 'function') {
      triggerElement.focus();
    }
  }

  async function confirmAction() {
    if (!pendingConfirm) return;
    const { runId, action } = pendingConfirm;
    if (confirmDialog) confirmDialog.close();
    pendingConfirm = null;
    inFlightRunId = runId;
    outcome = null;

    try {
      const updated = action === 'retry' ? await api.retryRun(runId) : await api.resumeRun(runId);
      if (updated && updated.id) {
        runs = runs.map((run) => (run.id === updated.id ? updated : run));
      } else {
        await loadRuns();
      }
      outcome = {
        runId,
        kind: 'success',
        message: `${ACTION_LABEL[action]} accepted for run ${runId}.`
      };
    } catch (error) {
      outcome = {
        runId,
        kind: 'error',
        message: `${ACTION_LABEL[action]} failed for run ${runId}: ${error?.message || 'unknown error'}`
      };
    } finally {
      inFlightRunId = null;
    }
  }

  /**
   * @param {import('../lib/runStatusApi.js').RunView} run
   * @returns {string}
   */
  function runDuration(run) {
    return formatDuration(elapsedMs(run.startedAt, run.finishedAt, clock));
  }

  /**
   * @param {import('../lib/runStatusApi.js').RunView} run
   * @returns {string}
   */
  function stageDuration(run) {
    const stage = (run.stages || []).find((candidate) => candidate.name === run.currentStage);
    if (!stage || !stage.startedAt) return '—';
    return formatDuration(elapsedMs(stage.startedAt, stage.finishedAt, clock));
  }

  /**
   * @param {import('../lib/runStatusApi.js').RunView} run
   * @returns {boolean}
   */
  function canRetry(run) {
    return run.status === 'failed';
  }

  /**
   * @param {import('../lib/runStatusApi.js').RunView} run
   * @returns {boolean}
   */
  function canResume(run) {
    return run.status === 'running' && run.failureReason != null;
  }
</script>

<section class="run-panel" aria-labelledby="run-panel-heading">
  <header class="run-panel__header">
    <h2 id="run-panel-heading">Pipeline runs</h2>
    <button
      type="button"
      class="btn btn--ghost"
      on:click={loadRuns}
      aria-label="Refresh run list"
    >Refresh</button>
  </header>

  {#if loading}
    <p class="run-panel__status" role="status">Loading runs…</p>
  {:else if loadError}
    <p class="run-panel__status run-panel__status--error" role="alert">{loadError}</p>
  {:else if runs.length === 0}
    <p class="run-panel__status" role="status">No pipeline runs yet.</p>
  {:else}
    <ul class="run-list" aria-label="Pipeline runs">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={run.status === 'failed'}
          class:run-card--running={run.status === 'running'}
          data-run-id={run.id}
        >
          <div class="run-card__head">
            <span class="run-card__id">{run.id}</span>
            <span class="badge badge--{run.status}">{run.status}</span>
          </div>

          <dl class="run-card__facts">
            <div class="fact">
              <dt>Current stage</dt>
              <dd>{run.currentStage || '—'}</dd>
            </div>
            <div class="fact">
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage || '—'}</dd>
            </div>
            <div class="fact">
              <dt>Elapsed</dt>
              <dd>{runDuration(run)}</dd>
            </div>
            <div class="fact">
              <dt>Stage time</dt>
              <dd>{stageDuration(run)}</dd>
            </div>
          </dl>

          {#if run.status === 'failed' && run.failureReason}
            <p class="run-card__failure" role="note">
              <span class="run-card__failure-label">Failure:</span>
              {run.failureReason}
            </p>
          {/if}

          <div class="run-card__actions">
            {#if canRetry(run)}
              <button
                type="button"
                class="btn btn--danger"
                disabled={inFlightRunId === run.id}
                aria-busy={inFlightRunId === run.id}
                on:click={(event) => askConfirmation(run.id, 'retry', event)}
              >
                {inFlightRunId === run.id ? 'Retrying…' : 'Retry'}
              </button>
            {/if}
            {#if canResume(run)}
              <button
                type="button"
                class="btn btn--primary"
                disabled={inFlightRunId === run.id}
                aria-busy={inFlightRunId === run.id}
                on:click={(event) => askConfirmation(run.id, 'resume', event)}
              >
                {inFlightRunId === run.id ? 'Resuming…' : 'Resume'}
              </button>
            {/if}
          </div>

          {#if outcome && outcome.runId === run.id}
            <p
              class="run-card__outcome run-card__outcome--{outcome.kind}"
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

<dialog bind:this={confirmDialog} class="confirm" aria-labelledby="confirm-title" on:cancel={cancelConfirmation}>
  {#if pendingConfirm}
    <h2 id="confirm-title">{ACTION_LABEL[pendingConfirm.action]} run {pendingConfirm.runId}?</h2>
    <p>
      {pendingConfirm.action === 'retry'
        ? 'The failed stage will be re-executed from its last checkpoint.'
        : 'The run will continue from its paused stage.'}
    </p>
    <div class="confirm__actions">
      <button type="button" class="btn btn--ghost" on:click={cancelConfirmation}>Cancel</button>
      <button
        type="button"
        class="btn btn--danger"
        bind:this={confirmButton}
        on:click={confirmAction}
      >
        Confirm {ACTION_LABEL[pendingConfirm.action].toLowerCase()}
      </button>
    </div>
  {/if}
</dialog>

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
    font-size: 1.25rem;
    line-height: 1.3;
  }

  .run-panel__status {
    margin: 0;
    font-size: 0.95rem;
  }

  .run-panel__status--error {
    color: var(--color-danger-text, #8a1c1c);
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
    border-left: 4px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
  }

  .run-card--running {
    border-left-color: var(--color-info, #1f5fa8);
  }

  .run-card--failed {
    border-left-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf3f2);
  }

  .run-card__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: 0.9rem;
    overflow-wrap: anywhere;
  }

  .badge {
    display: inline-block;
    padding: 0.125rem 0.5rem;
    border-radius: 999px;
    font-size: 0.8rem;
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.02em;
    border: 1px solid transparent;
  }

  .badge--running {
    color: var(--color-info-text, #0f3f73);
    background: var(--color-info-surface, #e6f0fa);
    border-color: var(--color-info, #1f5fa8);
  }

  .badge--failed {
    color: var(--color-danger-text, #8a1c1c);
    background: var(--color-danger-surface, #fdf3f2);
    border-color: var(--color-danger, #b3261e);
  }

  .badge--succeeded {
    color: var(--color-success-text, #14532d);
    background: var(--color-success-surface, #eaf6ee);
    border-color: var(--color-success, #1f7a3d);
  }

  .badge--cancelled {
    color: var(--color-text-muted, #4a4a4a);
    background: var(--color-surface-muted, #f2f2f2);
    border-color: var(--color-border, #d0d0d0);
  }

  .run-card__facts {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(9rem, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .fact dt {
    font-size: 0.75rem;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--color-text-muted, #4a4a4a);
  }

  .fact dd {
    margin: 0.125rem 0 0;
    font-size: 0.95rem;
    overflow-wrap: anywhere;
  }

  .run-card__failure {
    margin: 0;
    padding: var(--space-2, 0.5rem);
    border-radius: var(--radius-sm, 4px);
    background: var(--color-danger-surface, #fdf3f2);
    color: var(--color-danger-text, #8a1c1c);
    font-size: 0.9rem;
  }

  .run-card__failure-label {
    font-weight: 700;
  }

  .run-card__actions {
    display: flex;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__outcome {
    margin: 0;
    font-size: 0.9rem;
  }

  .run-card__outcome--success {
    color: var(--color-success-text, #14532d);
  }

  .run-card__outcome--error {
    color: var(--color-danger-text, #8a1c1c);
  }

  .btn {
    font: inherit;
    font-size: 0.95rem;
    padding: 0.5rem 0.9rem;
    border-radius: var(--radius-sm, 4px);
    border: 1px solid var(--color-border-strong, #8a8a8a);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    cursor: pointer;
    min-height: 2.75rem;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #0b5fff);
    outline-offset: 2px;
  }

  .btn:disabled {
    cursor: progress;
    opacity: 0.7;
  }

  .btn--primary {
    background: var(--color-info, #1f5fa8);
    border-color: var(--color-info, #1f5fa8);
    color: #ffffff;
  }

  .btn--danger {
    background: var(--color-danger, #b3261e);
    border-color: var(--color-danger, #b3261e);
    color: #ffffff;
  }

  .btn--ghost {
    background: transparent;
  }

  .confirm {
    max-width: min(28rem, calc(100vw - 2rem));
    padding: var(--space-4, 1rem);
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 6px);
    color: var(--color-text, #1a1a1a);
    background: var(--color-surface, #ffffff);
  }

  .confirm::backdrop {
    background: rgba(0, 0, 0, 0.45);
  }

  .confirm h2 {
    margin: 0 0 var(--space-2, 0.5rem);
    font-size: 1.1rem;
  }

  .confirm p {
    margin: 0 0 var(--space-3, 0.75rem);
    font-size: 0.95rem;
  }

  .confirm__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  @media (max-width: 480px) {
    .run-panel {
      padding: var(--space-3, 0.75rem);
    }

    .run-card__facts {
      grid-template-columns: 1fr;
    }

    .run-card__actions .btn {
      flex: 1 1 100%;
    }

    .confirm__actions .btn {
      flex: 1 1 100%;
    }
  }
</style>

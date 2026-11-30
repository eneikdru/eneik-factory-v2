<script>
  import { createRunStatusApi, formatElapsed } from './runStatusApi.js';

  /**
   * Operator run status and control surface.
   *
   * Renders running and failed pipelines with retry/resume actions. All
   * colours and spacing come from the design-system custom properties so the
   * surface stays visually compatible with the rest of the app.
   */
  export let api = createRunStatusApi();

  /** @type {import('./runStatusApi.js').RunView[]} */
  let runs = [];
  let loading = true;
  let loadError = '';

  /** @type {{ runId: string, action: 'retry' | 'resume' } | null} */
  let pendingAction = null;
  let actionInFlight = false;
  /** @type {{ runId: string, ok: boolean, message: string } | null} */
  let actionOutcome = null;

  let confirmButton;

  async function loadRuns() {
    loading = true;
    loadError = '';
    try {
      runs = await api.listRuns();
    } catch (error) {
      loadError = 'Could not load runs. Please try again.';
    } finally {
      loading = false;
    }
  }

  /**
   * @param {string} runId
   * @param {'retry' | 'resume'} action
   */
  function requestAction(runId, action) {
    actionOutcome = null;
    pendingAction = { runId, action };
    queueMicrotask(() => confirmButton?.focus());
  }

  function cancelAction() {
    pendingAction = null;
  }

  async function confirmAction() {
    if (!pendingAction) return;
    const { runId, action } = pendingAction;
    actionInFlight = true;
    try {
      const updated =
        action === 'retry'
          ? await api.retryRun(runId)
          : await api.resumeRun(runId);
      runs = runs.map((run) => (run.id === runId ? updated : run));
      actionOutcome = {
        runId,
        ok: true,
        message: action === 'retry' ? 'Retry started.' : 'Run resumed.'
      };
    } catch (error) {
      actionOutcome = {
        runId,
        ok: false,
        message: 'Action failed. The run was not changed.'
      };
    } finally {
      actionInFlight = false;
      pendingAction = null;
    }
  }

  /** @param {KeyboardEvent} event */
  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelAction();
    }
  }

  loadRuns();
</script>

<section class="run-panel" aria-labelledby="run-panel-title">
  <header class="run-panel__header">
    <h2 id="run-panel-title">Pipeline runs</h2>
    <button type="button" class="btn btn--ghost" on:click={loadRuns} disabled={loading}>
      Refresh
    </button>
  </header>

  {#if loading}
    <p class="run-panel__status" role="status">Loading runs…</p>
  {:else if loadError}
    <p class="run-panel__status run-panel__status--error" role="alert">{loadError}</p>
  {:else if runs.length === 0}
    <p class="run-panel__status" role="status">No runs yet.</p>
  {:else}
    <ul class="run-list" aria-label="Pipeline runs">
      {#each runs as run (run.id)}
        <li class="run-card" class:run-card--failed={run.failed}>
          <div class="run-card__identity">
            <span class="run-card__id">{run.id}</span>
            <span class="run-card__badge" class:run-card__badge--failed={run.failed}>
              {run.status}
            </span>
          </div>
          <dl class="run-card__meta">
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
              <dd>{formatElapsed(run.elapsedMs)}</dd>
            </div>
          </dl>
          <div class="run-card__actions">
            {#if run.failed}
              <button
                type="button"
                class="btn btn--danger"
                on:click={() => requestAction(run.id, 'retry')}
              >
                Retry
              </button>
            {:else}
              <button
                type="button"
                class="btn"
                on:click={() => requestAction(run.id, 'resume')}
              >
                Resume
              </button>
            {/if}
          </div>
          {#if actionOutcome && actionOutcome.runId === run.id}
            <p
              class="run-card__outcome"
              class:run-card__outcome--error={!actionOutcome.ok}
              role="status"
            >
              {actionOutcome.message}
            </p>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}

  {#if pendingAction}
    <div
      class="dialog-backdrop"
      role="presentation"
      on:click|self={cancelAction}
      on:keydown={onDialogKeydown}
    >
      <div
        class="dialog"
        role="alertdialog"
        aria-modal="true"
        aria-labelledby="dialog-title"
        aria-describedby="dialog-body"
      >
        <h3 id="dialog-title">
          {pendingAction.action === 'retry' ? 'Retry this run?' : 'Resume this run?'}
        </h3>
        <p id="dialog-body">
          {pendingAction.action === 'retry'
            ? 'Retrying will start a new attempt for this run.'
            : 'Resuming will continue this run from its last completed stage.'}
        </p>
        <div class="dialog__actions">
          <button type="button" class="btn btn--ghost" on:click={cancelAction} disabled={actionInFlight}>
            Cancel
          </button>
          <button
            type="button"
            class="btn btn--danger"
            bind:this={confirmButton}
            on:click={confirmAction}
            disabled={actionInFlight}
          >
            {actionInFlight ? 'Working…' : 'Confirm'}
          </button>
        </div>
      </div>
    </div>
  {/if}
</section>

<style>
  .run-panel {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    color: var(--color-text, #1a1a1a);
  }

  .run-panel__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-3, 0.75rem);
  }

  .run-panel__status {
    margin: 0;
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-panel__status--error {
    color: var(--color-danger, #b3261e);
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
    border-left: 4px solid var(--color-danger, #b3261e);
  }

  .run-card__identity {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
  }

  .run-card__id {
    font-family: var(--font-mono, monospace);
    font-size: 0.95rem;
    overflow-wrap: anywhere;
  }

  .run-card__badge {
    padding: 0.125rem 0.5rem;
    border-radius: var(--radius-sm, 4px);
    background: var(--color-surface-muted, #f0f0f0);
    font-size: 0.8rem;
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .run-card__badge--failed {
    background: var(--color-danger-surface, #fbe9e7);
    color: var(--color-danger, #b3261e);
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__meta dt {
    font-size: 0.75rem;
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-card__meta dd {
    margin: 0;
    font-size: 0.95rem;
    overflow-wrap: anywhere;
  }

  .run-card__actions {
    display: flex;
    justify-content: flex-end;
  }

  .run-card__outcome {
    margin: 0;
    font-size: 0.9rem;
    color: var(--color-success, #1b5e20);
  }

  .run-card__outcome--error {
    color: var(--color-danger, #b3261e);
  }

  .btn {
    min-height: 44px;
    padding: 0 var(--space-3, 0.75rem);
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-sm, 4px);
    background: var(--color-surface, #ffffff);
    color: inherit;
    font: inherit;
    cursor: pointer;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #1a73e8);
    outline-offset: 2px;
  }

  .btn:disabled {
    cursor: progress;
    opacity: 0.7;
  }

  .btn--ghost {
    background: transparent;
  }

  .btn--danger {
    border-color: var(--color-danger, #b3261e);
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
  }

  .dialog {
    width: min(28rem, 100%);
    padding: var(--space-4, 1rem);
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
  }

  .dialog__actions {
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
      justify-content: stretch;
    }

    .run-card__actions .btn {
      width: 100%;
    }
  }
</style>

<script>
  import { onMount } from 'svelte';
  import { fetchRuns, retryRun, resumeRun, formatElapsed, elapsedMs } from './runStatusApi.js';

  /** @type {string} */
  export let apiBase = '/api';

  /** @type {Array<import('./runStatusApi.js').RunSummary>} */
  let runs = [];
  let loading = true;
  let loadError = '';

  /** @type {{ runId: string, action: 'retry' | 'resume' } | null} */
  let pendingConfirm = null;
  /** @type {string} */
  let actionInFlight = '';
  /** @type {{ runId: string, kind: 'success' | 'error', message: string } | null} */
  let actionOutcome = null;

  /** @type {HTMLElement | null} */
  let confirmDialog = null;
  /** @type {HTMLElement | null} */
  let confirmPrimary = null;
  /** @type {HTMLElement | null} */
  let lastTrigger = null;

  let tick = 0;
  let ticker;

  onMount(async () => {
    await load();
    ticker = setInterval(() => {
      tick += 1;
    }, 1000);
    return () => clearInterval(ticker);
  });

  async function load() {
    loading = true;
    loadError = '';
    try {
      runs = await fetchRuns({ base: apiBase });
    } catch (err) {
      loadError = err instanceof Error ? err.message : 'Failed to load runs';
    } finally {
      loading = false;
    }
  }

  /**
   * @param {import('./runStatusApi.js').RunSummary} run
   * @returns {boolean}
   */
  function isFailed(run) {
    return String(run.status).toUpperCase() === 'FAILED';
  }

  /**
   * @param {import('./runStatusApi.js').RunSummary} run
   * @returns {string}
   */
  function runElapsed(run) {
    // Reference `tick` so Svelte re-evaluates this on each interval.
    void tick;
    return formatElapsed(elapsedMs(run.startedAt, run.finishedAt));
  }

  /**
   * @param {string} runId
   * @param {'retry' | 'resume'} action
   * @param {Event} event
   */
  function requestAction(runId, action, event) {
    lastTrigger = /** @type {HTMLElement} */ (event.currentTarget);
    pendingConfirm = { runId, action };
    actionOutcome = null;
    queueMicrotask(() => {
      if (confirmPrimary) confirmPrimary.focus();
    });
  }

  function cancelConfirm() {
    pendingConfirm = null;
    if (lastTrigger) lastTrigger.focus();
  }

  async function confirmAction() {
    if (!pendingConfirm) return;
    const { runId, action } = pendingConfirm;
    pendingConfirm = null;
    actionInFlight = runId;
    actionOutcome = null;
    try {
      if (action === 'retry') {
        await retryRun(runId, { base: apiBase });
      } else {
        await resumeRun(runId, { base: apiBase });
      }
      actionOutcome = {
        runId,
        kind: 'success',
        message: action === 'retry' ? 'Retry requested.' : 'Resume requested.'
      };
      await load();
    } catch (err) {
      actionOutcome = {
        runId,
        kind: 'error',
        message: err instanceof Error ? err.message : 'Action failed'
      };
    } finally {
      actionInFlight = '';
    }
  }

  /**
   * Trap focus inside the confirmation dialog.
   * @param {KeyboardEvent} event
   */
  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelConfirm();
      return;
    }
    if (event.key !== 'Tab' || !confirmDialog) return;
    const focusables = confirmDialog.querySelectorAll(
      'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
    );
    if (focusables.length === 0) return;
    const first = /** @type {HTMLElement} */ (focusables[0]);
    const last = /** @type {HTMLElement} */ (focusables[focusables.length - 1]);
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }
</script>

<section class="run-status" aria-labelledby="run-status-heading">
  <header class="run-status__header">
    <h2 id="run-status-heading">Pipeline runs</h2>
    <button
      type="button"
      class="btn btn--ghost"
      on:click={load}
      disabled={loading}
      aria-busy={loading}
    >
      {loading ? 'Refreshing…' : 'Refresh'}
    </button>
  </header>

  {#if loadError}
    <p class="alert alert--error" role="alert">{loadError}</p>
  {/if}

  {#if loading && runs.length === 0}
    <ul class="run-list" aria-hidden="true">
      {#each [0, 1, 2] as skeleton}
        <li class="run-card run-card--skeleton" data-skeleton={skeleton}></li>
      {/each}
    </ul>
    <p class="visually-hidden" role="status">Loading runs…</p>
  {:else if runs.length === 0}
    <p class="empty">No runs yet.</p>
  {:else}
    <ul class="run-list">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={isFailed(run)}
          aria-label={`Run ${run.id}, status ${run.status}`}
        >
          <div class="run-card__row">
            <span class="run-card__id">{run.id}</span>
            <span
              class="badge"
              class:badge--failed={isFailed(run)}
              class:badge--running={String(run.status).toUpperCase() === 'RUNNING'}
            >{run.status}</span>
          </div>
          <dl class="run-card__meta">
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
              <dd>{runElapsed(run)}</dd>
            </div>
          </dl>

          {#if isFailed(run)}
            <div class="run-card__actions">
              <button
                type="button"
                class="btn btn--primary"
                on:click={(event) => requestAction(run.id, 'retry', event)}
                disabled={actionInFlight === run.id}
                aria-busy={actionInFlight === run.id}
              >
                {actionInFlight === run.id ? 'Retrying…' : 'Retry'}
              </button>
              <button
                type="button"
                class="btn btn--ghost"
                on:click={(event) => requestAction(run.id, 'resume', event)}
                disabled={actionInFlight === run.id}
              >
                Resume
              </button>
            </div>
          {/if}

          {#if actionOutcome && actionOutcome.runId === run.id}
            <p
              class="alert"
              class:alert--error={actionOutcome.kind === 'error'}
              class:alert--success={actionOutcome.kind === 'success'}
              role="status"
            >{actionOutcome.message}</p>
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
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-desc"
      bind:this={confirmDialog}
      on:keydown={onDialogKeydown}
      tabindex="-1"
    >
      <h3 id="confirm-title">Confirm {pendingConfirm.action}</h3>
      <p id="confirm-desc">
        {pendingConfirm.action === 'retry'
          ? 'Retrying will re-run the failed stage for this pipeline run.'
          : 'Resuming will continue this pipeline run from its last completed stage.'}
        This action cannot be undone.
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn btn--ghost" on:click={cancelConfirm}>Cancel</button>
        <button
          type="button"
          class="btn btn--primary"
          bind:this={confirmPrimary}
          on:click={confirmAction}
        >
          Confirm {pendingConfirm.action}
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  .run-status {
    --surface: var(--color-surface, #ffffff);
    --surface-muted: var(--color-surface-muted, #f5f6f8);
    --border: var(--color-border, #d6d9e0);
    --text: var(--color-text, #1b1d22);
    --text-muted: var(--color-text-muted, #4a4f5a);
    --accent: var(--color-accent, #1f4fd8);
    --danger: var(--color-danger, #b3261e);
    --danger-surface: var(--color-danger-surface, #fdecea);
    --success: var(--color-success, #1e6b3a);
    --success-surface: var(--color-success-surface, #e8f5ec);
    --focus: var(--color-focus, #1f4fd8);
    --radius: var(--radius-md, 0.5rem);
    --space: var(--space-md, 1rem);

    color: var(--text);
    font-size: 1rem;
    line-height: 1.5;
  }

  .run-status__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space);
    margin-bottom: var(--space);
  }

  .run-status__header h2 {
    font-size: 1.25rem;
    margin: 0;
  }

  .run-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    gap: var(--space);
  }

  .run-card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius);
    padding: var(--space);
    display: grid;
    gap: 0.75rem;
    min-height: 8rem;
  }

  .run-card--failed {
    border-color: var(--danger);
    background: var(--danger-surface);
  }

  .run-card--skeleton {
    background: var(--surface-muted);
    border-style: dashed;
  }

  .run-card__row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 0.5rem;
    flex-wrap: wrap;
  }

  .run-card__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: 0.95rem;
    word-break: break-all;
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 0.5rem;
    margin: 0;
  }

  .run-card__meta dt {
    font-size: 0.8rem;
    color: var(--text-muted);
    text-transform: uppercase;
    letter-spacing: 0.02em;
  }

  .run-card__meta dd {
    margin: 0;
    font-size: 0.95rem;
  }

  .run-card__actions {
    display: flex;
    gap: 0.5rem;
    flex-wrap: wrap;
  }

  .badge {
    display: inline-block;
    padding: 0.15rem 0.5rem;
    border-radius: 999px;
    font-size: 0.8rem;
    font-weight: 600;
    background: var(--surface-muted);
    color: var(--text);
    border: 1px solid var(--border);
  }

  .badge--failed {
    background: var(--danger);
    color: #ffffff;
    border-color: var(--danger);
  }

  .badge--running {
    background: var(--accent);
    color: #ffffff;
    border-color: var(--accent);
  }

  .btn {
    font: inherit;
    font-size: 0.95rem;
    padding: 0.5rem 0.9rem;
    border-radius: var(--radius);
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    cursor: pointer;
    min-height: 2.5rem;
  }

  .btn--primary {
    background: var(--accent);
    border-color: var(--accent);
    color: #ffffff;
  }

  .btn--ghost {
    background: transparent;
  }

  .btn:disabled {
    opacity: 0.6;
    cursor: progress;
  }

  .btn:focus-visible,
  .dialog:focus-visible {
    outline: 3px solid var(--focus);
    outline-offset: 2px;
  }

  .alert {
    margin: 0;
    padding: 0.5rem 0.75rem;
    border-radius: var(--radius);
    font-size: 0.95rem;
  }

  .alert--error {
    background: var(--danger-surface);
    color: var(--danger);
    border: 1px solid var(--danger);
  }

  .alert--success {
    background: var(--success-surface);
    color: var(--success);
    border: 1px solid var(--success);
  }

  .empty {
    color: var(--text-muted);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.45);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space);
    z-index: 1000;
  }

  .dialog {
    background: var(--surface);
    color: var(--text);
    border-radius: var(--radius);
    padding: var(--space);
    max-width: 28rem;
    width: 100%;
    box-shadow: 0 10px 30px rgba(0, 0, 0, 0.25);
  }

  .dialog h3 {
    margin-top: 0;
    font-size: 1.1rem;
  }

  .dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: 0.5rem;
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

  @media (max-width: 40rem) {
    .run-card__meta {
      grid-template-columns: 1fr;
    }

    .run-card__actions {
      flex-direction: column;
    }

    .run-card__actions .btn {
      width: 100%;
    }

    .run-status__header {
      flex-wrap: wrap;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    * {
      transition: none !important;
      animation: none !important;
    }
  }
</style>

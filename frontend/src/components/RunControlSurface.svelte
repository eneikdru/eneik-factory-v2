<script>
  import { onMount } from 'svelte';

  /**
   * Operator run status and control surface.
   *
   * Renders running and failed pipelines with current stage, last completed
   * stage, elapsed time, and retry/resume actions. Failures are visually
   * distinct; destructive actions require confirmation; progress and outcome
   * are reported back visibly.
   *
   * Accessibility: semantic list, ARIA live region for outcomes, visible
   * keyboard focus, WCAG 2.1 AA contrast via design-system tokens.
   */

  /** @typedef {{ id: string, name: string, status: 'running'|'failed'|'succeeded', currentStage: string|null, lastCompletedStage: string|null, startedAt: number, endedAt: number|null }} Run */

  /** @type {Run[]} */
  export let runs = [];

  /** Injectable clock so elapsed time is deterministic in tests. */
  export let now = () => Date.now();

  /** Injectable action handler; returns a promise resolving to an outcome message. */
  export let onRetry = async (/** @type {Run} */ run) => `Retry requested for ${run.name}`;
  export let onResume = async (/** @type {Run} */ run) => `Resume requested for ${run.name}`;

  /** @type {Run|null} */
  let pendingRun = null;
  /** @type {'retry'|'resume'|null} */
  let pendingAction = null;
  /** @type {Record<string, boolean>} */
  let inFlight = {};
  /** @type {string} */
  let announcement = '';

  let tick = now();
  onMount(() => {
    const id = setInterval(() => {
      tick = now();
    }, 1000);
    return () => clearInterval(id);
  });

  /** @param {number} ms */
  function formatElapsed(ms) {
    if (ms < 0) ms = 0;
    const totalSeconds = Math.floor(ms / 1000);
    const h = Math.floor(totalSeconds / 3600);
    const m = Math.floor((totalSeconds % 3600) / 60);
    const s = totalSeconds % 60;
    const pad = (/** @type {number} */ n) => String(n).padStart(2, '0');
    return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`;
  }

  /** @param {Run} run */
  function elapsed(run) {
    const end = run.endedAt ?? tick;
    return formatElapsed(end - run.startedAt);
  }

  /** @param {Run} run @param {'retry'|'resume'} action */
  function requestAction(run, action) {
    pendingRun = run;
    pendingAction = action;
  }

  function cancelAction() {
    pendingRun = null;
    pendingAction = null;
  }

  async function confirmAction() {
    if (!pendingRun || !pendingAction) return;
    const run = pendingRun;
    const action = pendingAction;
    pendingRun = null;
    pendingAction = null;
    inFlight = { ...inFlight, [run.id]: true };
    try {
      const message = action === 'retry' ? await onRetry(run) : await onResume(run);
      announcement = message;
    } catch (err) {
      announcement = `Action failed for ${run.name}: ${err instanceof Error ? err.message : String(err)}`;
    } finally {
      inFlight = { ...inFlight, [run.id]: false };
    }
  }

  /** @param {KeyboardEvent} event */
  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelAction();
    }
  }
</script>

<section class="run-surface" aria-labelledby="run-surface-title">
  <h2 id="run-surface-title" class="run-surface__title">Pipeline runs</h2>

  <p class="run-surface__announcement" role="status" aria-live="polite">
    {announcement}
  </p>

  {#if runs.length === 0}
    <p class="run-surface__empty">No runs to display.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={run.status === 'failed'}
          class:run-card--running={run.status === 'running'}
          class:run-card--succeeded={run.status === 'succeeded'}
        >
          <div class="run-card__header">
            <span class="run-card__name">{run.name}</span>
            <span class="run-card__status" data-status={run.status}>
              {run.status === 'failed' ? 'Failed' : run.status === 'running' ? 'Running' : 'Succeeded'}
            </span>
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
              <dd>{elapsed(run)}</dd>
            </div>
          </dl>

          {#if run.status === 'failed' || run.status === 'running'}
            <div class="run-card__actions">
              {#if run.status === 'failed'}
                <button
                  type="button"
                  class="btn btn--primary"
                  disabled={inFlight[run.id]}
                  aria-busy={inFlight[run.id] ? 'true' : 'false'}
                  on:click={() => requestAction(run, 'retry')}
                >
                  {inFlight[run.id] ? 'Retrying…' : 'Retry'}
                </button>
              {/if}
              {#if run.status === 'running'}
                <button
                  type="button"
                  class="btn btn--secondary"
                  disabled={inFlight[run.id]}
                  aria-busy={inFlight[run.id] ? 'true' : 'false'}
                  on:click={() => requestAction(run, 'resume')}
                >
                  {inFlight[run.id] ? 'Resuming…' : 'Resume'}
                </button>
              {/if}
            </div>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}

  {#if pendingRun && pendingAction}
    <div
      class="dialog-backdrop"
      role="presentation"
      on:keydown={onDialogKeydown}
    >
      <div
        class="dialog"
        role="alertdialog"
        aria-modal="true"
        aria-labelledby="confirm-title"
        aria-describedby="confirm-body"
      >
        <h3 id="confirm-title" class="dialog__title">
          {pendingAction === 'retry' ? 'Retry run?' : 'Resume run?'}
        </h3>
        <p id="confirm-body" class="dialog__body">
          {pendingAction === 'retry'
            ? `Retry the failed run "${pendingRun.name}"? This will re-execute its current stage.`
            : `Resume the running run "${pendingRun.name}"? This will continue from its last completed stage.`}
        </p>
        <div class="dialog__actions">
          <button type="button" class="btn btn--secondary" on:click={cancelAction}>
            Cancel
          </button>
          <button type="button" class="btn btn--primary" on:click={confirmAction}>
            {pendingAction === 'retry' ? 'Retry' : 'Resume'}
          </button>
        </div>
      </div>
    </div>
  {/if}
</section>

<style>
  .run-surface {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    padding: var(--space-4, 1rem);
    color: var(--color-text, #1a1a1a);
    background: var(--color-surface, #ffffff);
    font-family: var(--font-body, system-ui, sans-serif);
  }

  .run-surface__title {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
    font-weight: 600;
  }

  .run-surface__announcement {
    margin: 0;
    min-height: 1.25rem;
    font-size: var(--font-size-sm, 0.875rem);
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-surface__empty {
    margin: 0;
    color: var(--color-text-muted, #4a4a4a);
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

  .run-card--running {
    border-left-color: var(--color-info, #1f6feb);
  }

  .run-card--failed {
    border-left-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf2f2);
  }

  .run-card--succeeded {
    border-left-color: var(--color-success, #1a7f37);
  }

  .run-card__header {
    display: flex;
    justify-content: space-between;
    align-items: baseline;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__name {
    font-weight: 600;
    word-break: break-word;
  }

  .run-card__status {
    font-size: var(--font-size-sm, 0.875rem);
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .run-card__status[data-status='failed'] {
    color: var(--color-danger, #b3261e);
  }

  .run-card__status[data-status='running'] {
    color: var(--color-info, #1f6feb);
  }

  .run-card__status[data-status='succeeded'] {
    color: var(--color-success, #1a7f37);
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
    color: var(--color-text-muted, #4a4a4a);
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .run-card__meta-item dd {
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
    padding: 0.5rem 0.875rem;
    border-radius: var(--radius-sm, 4px);
    border: 1px solid transparent;
    cursor: pointer;
    min-height: 2.5rem;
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
    background: var(--color-primary, #0b5fff);
    color: var(--color-on-primary, #ffffff);
  }

  .btn--secondary {
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    border-color: var(--color-border, #d0d0d0);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    background: rgba(0, 0, 0, 0.45);
    z-index: 1000;
  }

  .dialog {
    width: 100%;
    max-width: 28rem;
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    border-radius: var(--radius-md, 6px);
    padding: var(--space-4, 1rem);
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
    box-shadow: 0 8px 24px rgba(0, 0, 0, 0.2);
  }

  .dialog__title {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
  }

  .dialog__body {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
    color: var(--color-text-muted, #4a4a4a);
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

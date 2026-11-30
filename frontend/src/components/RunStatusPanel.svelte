<script>
  import { describeRun, isUnblockable } from '../lib/runStatus.js';

  /**
   * Operator run-status and control surface.
   *
   * Props are injected so the component stays testable and free of hidden
   * nondeterminism: `now` is supplied by the caller (or defaults to a single
   * read at mount), and `onAction` performs the actual retry/resume call.
   */
  export let runs = [];
  export let now = Date.now();
  export let onAction = async () => ({ ok: true });

  let pending = null; // { runId, action }
  let confirming = null; // { runId, action, label }
  let outcome = '';
  let outcomeTone = 'info';
  let dialogEl = null;
  let returnFocusEl = null;

  $: models = (runs || []).map((run) => describeRun(run, now));

  function requestAction(run, action) {
    if (!isUnblockable(run.status)) return;
    returnFocusEl = document.activeElement;
    confirming = {
      runId: run.id,
      action,
      label: action === 'retry' ? 'Retry' : 'Resume',
    };
    outcome = '';
    // Move focus into the dialog once it is in the DOM.
    queueMicrotask(() => {
      if (dialogEl) dialogEl.focus();
    });
  }

  function cancel() {
    confirming = null;
    if (returnFocusEl && typeof returnFocusEl.focus === 'function') {
      returnFocusEl.focus();
    }
    returnFocusEl = null;
  }

  async function confirm() {
    if (!confirming) return;
    const { runId, action, label } = confirming;
    confirming = null;
    pending = { runId, action };
    outcome = '';
    try {
      const result = await onAction(runId, action);
      if (result && result.ok === false) {
        outcomeTone = 'error';
        outcome = `${label} failed for run ${runId}: ${result.message || 'unknown error'}`;
      } else {
        outcomeTone = 'success';
        outcome = `${label} accepted for run ${runId}.`;
      }
    } catch (err) {
      outcomeTone = 'error';
      outcome = `${label} failed for run ${runId}: ${err && err.message ? err.message : 'unknown error'}`;
    } finally {
      pending = null;
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancel();
    }
  }
</script>

<section class="run-panel" aria-labelledby="run-panel-title">
  <h2 id="run-panel-title" class="run-panel__title">Pipelines</h2>

  {#if models.length === 0}
    <p class="run-panel__empty">No runs yet.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each models as run (run.id)}
        <li class="run-row" class:run-row--failed={run.failed}>
          <div class="run-row__head">
            <span class="run-row__id">{run.id}</span>
            <span class="run-row__status" data-status={run.status}>{run.statusLabel}</span>
          </div>
          <dl class="run-row__meta">
            <div class="run-row__meta-item">
              <dt>Current stage</dt>
              <dd>{run.currentStage}</dd>
            </div>
            <div class="run-row__meta-item">
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage}</dd>
            </div>
            <div class="run-row__meta-item">
              <dt>Elapsed</dt>
              <dd>{run.elapsed}</dd>
            </div>
          </dl>
          {#if run.unblockable}
            <div class="run-row__actions">
              <button
                type="button"
                class="btn btn--primary"
                disabled={pending !== null && pending.runId === run.id}
                on:click={() => requestAction(run, 'retry')}
              >
                {pending && pending.runId === run.id && pending.action === 'retry' ? 'Retrying\u2026' : 'Retry'}
              </button>
              <button
                type="button"
                class="btn"
                disabled={pending !== null && pending.runId === run.id}
                on:click={() => requestAction(run, 'resume')}
              >
                {pending && pending.runId === run.id && pending.action === 'resume' ? 'Resuming\u2026' : 'Resume'}
              </button>
            </div>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}

  <p
    class="run-panel__outcome"
    class:run-panel__outcome--error={outcomeTone === 'error'}
    class:run-panel__outcome--success={outcomeTone === 'success'}
    role="status"
    aria-live="polite"
  >
    {outcome}
  </p>
</section>

{#if confirming}
  <div class="dialog-backdrop">
    <div
      class="dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-body"
      tabindex="-1"
      bind:this={dialogEl}
      on:keydown={onDialogKeydown}
    >
      <h3 id="confirm-title" class="dialog__title">Confirm {confirming.label.toLowerCase()}</h3>
      <p id="confirm-body" class="dialog__body">
        {confirming.label} run <strong>{confirming.runId}</strong>? This changes the run state.
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn" on:click={cancel}>Cancel</button>
        <button type="button" class="btn btn--primary" on:click={confirm}>
          Confirm {confirming.label.toLowerCase()}
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  .run-panel {
    display: flex;
    flex-direction: column;
    gap: 1rem;
    font-size: 1rem;
    line-height: 1.5;
    color: var(--color-text, #1a1a1a);
  }

  .run-panel__title {
    margin: 0;
    font-size: 1.25rem;
    font-weight: 600;
  }

  .run-panel__empty {
    margin: 0;
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: 0.75rem;
  }

  .run-row {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
    padding: 0.75rem 1rem;
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: 0.5rem;
    background: var(--color-surface, #ffffff);
    /* Fixed minimum height keeps the list from shifting as statuses change. */
    min-height: 7rem;
    box-sizing: border-box;
  }

  .run-row--failed {
    border-left: 0.25rem solid var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf2f1);
  }

  .run-row__head {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    justify-content: space-between;
    gap: 0.5rem;
  }

  .run-row__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: 0.9375rem;
    word-break: break-all;
  }

  .run-row__status {
    font-size: 0.875rem;
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .run-row__status[data-status='failed'] {
    color: var(--color-danger, #b3261e);
  }

  .run-row__status[data-status='running'] {
    color: var(--color-accent, #0b5cad);
  }

  .run-row__meta {
    display: flex;
    flex-wrap: wrap;
    gap: 0.5rem 1.5rem;
    margin: 0;
  }

  .run-row__meta-item {
    display: flex;
    flex-direction: column;
    gap: 0.125rem;
    min-width: 0;
  }

  .run-row__meta-item dt {
    font-size: 0.75rem;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-row__meta-item dd {
    margin: 0;
    font-size: 0.9375rem;
    word-break: break-word;
  }

  .run-row__actions {
    display: flex;
    flex-wrap: wrap;
    gap: 0.5rem;
  }

  .btn {
    min-height: 2.75rem;
    padding: 0 1rem;
    font-size: 1rem;
    border: 1px solid var(--color-border-strong, #6b6b6b);
    border-radius: 0.375rem;
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    cursor: pointer;
  }

  .btn--primary {
    background: var(--color-accent, #0b5cad);
    border-color: var(--color-accent, #0b5cad);
    color: #ffffff;
  }

  .btn:disabled {
    opacity: 0.6;
    cursor: progress;
  }

  .btn:focus-visible {
    outline: 0.1875rem solid var(--color-focus, #0b5cad);
    outline-offset: 0.125rem;
  }

  .run-panel__outcome {
    margin: 0;
    min-height: 1.5rem;
    font-size: 0.9375rem;
  }

  .run-panel__outcome--error {
    color: var(--color-danger, #b3261e);
  }

  .run-panel__outcome--success {
    color: var(--color-success, #1b5e20);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 1rem;
    background: rgba(0, 0, 0, 0.45);
    z-index: 100;
  }

  .dialog {
    width: 100%;
    max-width: 26rem;
    padding: 1.25rem;
    border-radius: 0.5rem;
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    box-shadow: 0 0.5rem 1.5rem rgba(0, 0, 0, 0.25);
  }

  .dialog:focus-visible {
    outline: 0.1875rem solid var(--color-focus, #0b5cad);
    outline-offset: 0.125rem;
  }

  .dialog__title {
    margin: 0 0 0.5rem;
    font-size: 1.125rem;
  }

  .dialog__body {
    margin: 0 0 1rem;
  }

  .dialog__actions {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 0.5rem;
  }

  /* 375px viewport: rows stack, nothing scrolls horizontally. */
  @media (max-width: 30rem) {
    .run-row {
      padding: 0.75rem;
    }

    .run-row__meta {
      flex-direction: column;
      gap: 0.5rem;
    }

    .run-row__actions {
      flex-direction: column;
    }

    .run-row__actions .btn {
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

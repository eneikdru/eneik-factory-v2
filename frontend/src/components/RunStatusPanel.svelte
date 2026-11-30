<script>
  import { onMount } from 'svelte';
  import {
    RUN_STATES,
    formatElapsed,
    elapsedMs,
    actionFor,
    sortRuns
  } from '../lib/runStatus.js';

  /**
   * Operator run-status and control surface.
   *
   * Props:
   *  - runs: array of { id, name, state, stage, lastCompletedStage, startedAt, finishedAt }
   *  - onAction: async (id, action) => void  — performs retry/resume against the API
   *  - now: optional injected clock (ms) for deterministic rendering/tests
   */
  export let runs = [];
  export let onAction = async () => {};
  export let now = null;

  let clock = now ?? Date.now();
  let pendingId = null;
  let confirmRun = null;
  let outcome = '';
  let confirmButton;

  onMount(() => {
    if (now !== null) return;
    const timer = setInterval(() => {
      clock = Date.now();
    }, 1000);
    return () => clearInterval(timer);
  });

  $: ordered = sortRuns(runs);

  function requestAction(run) {
    const action = actionFor(run.state);
    if (!action) return;
    confirmRun = { run, action };
    outcome = '';
    queueMicrotask(() => confirmButton?.focus());
  }

  function cancelConfirm() {
    confirmRun = null;
  }

  async function confirmAction() {
    if (!confirmRun) return;
    const { run, action } = confirmRun;
    confirmRun = null;
    pendingId = run.id;
    outcome = '';
    try {
      await onAction(run.id, action);
      outcome = `${action === 'retry' ? 'Retry' : 'Resume'} requested for ${run.name}.`;
    } catch (err) {
      outcome = `${action === 'retry' ? 'Retry' : 'Resume'} failed for ${run.name}: ${
        err?.message ?? 'unknown error'
      }`;
    } finally {
      pendingId = null;
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelConfirm();
    }
  }
</script>

<section class="run-panel" aria-labelledby="run-panel-title">
  <h2 id="run-panel-title" class="run-panel__title">Pipeline runs</h2>

  {#if ordered.length === 0}
    <p class="run-panel__empty">No runs yet.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each ordered as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={run.state === RUN_STATES.FAILED}
          class:run-card--running={run.state === RUN_STATES.RUNNING}
          role="listitem"
        >
          <div class="run-card__head">
            <span class="run-card__name">{run.name}</span>
            <span class="run-card__state" data-state={run.state}>{run.state}</span>
          </div>

          <dl class="run-card__meta">
            <div class="run-card__meta-row">
              <dt>Stage</dt>
              <dd>{run.stage ?? '—'}</dd>
            </div>
            <div class="run-card__meta-row">
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage ?? '—'}</dd>
            </div>
            <div class="run-card__meta-row">
              <dt>Elapsed</dt>
              <dd>{formatElapsed(elapsedMs(run, clock))}</dd>
            </div>
          </dl>

          {#if actionFor(run.state)}
            <button
              type="button"
              class="run-card__action"
              aria-busy={pendingId === run.id}
              disabled={pendingId === run.id}
              on:click={() => requestAction(run)}
            >
              {pendingId === run.id
                ? 'Working…'
                : actionFor(run.state) === 'retry'
                  ? 'Retry'
                  : 'Resume'}
            </button>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}

  <p class="run-panel__outcome" role="status" aria-live="polite">{outcome}</p>
</section>

{#if confirmRun}
  <div class="dialog-backdrop" role="presentation">
    <div
      class="dialog"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-body"
      on:keydown={onDialogKeydown}
    >
      <h3 id="confirm-title" class="dialog__title">
        {confirmRun.action === 'retry' ? 'Retry' : 'Resume'} this run?
      </h3>
      <p id="confirm-body" class="dialog__body">
        {confirmRun.run.name} will be {confirmRun.action === 'retry' ? 'retried' : 'resumed'}.
        This action changes pipeline state.
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn btn--ghost" on:click={cancelConfirm}>Cancel</button>
        <button
          type="button"
          class="btn btn--primary"
          bind:this={confirmButton}
          on:click={confirmAction}
        >
          Confirm {confirmRun.action}
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  /* Tokens trace to docs/DESIGN_SYSTEM.md; fallbacks keep the panel legible
     even if the host app has not loaded the token sheet. */
  .run-panel {
    --surface: var(--color-surface, #ffffff);
    --surface-muted: var(--color-surface-muted, #f4f5f7);
    --text: var(--color-text, #1b1d21);
    --text-muted: var(--color-text-muted, #4a4f57);
    --border: var(--color-border, #d5d8dd);
    --danger: var(--color-danger, #b3261e);
    --danger-bg: var(--color-danger-bg, #fdecea);
    --accent: var(--color-accent, #1a56db);
    --focus: var(--color-focus, #1a56db);
    --radius: var(--radius-md, 8px);
    --space: var(--space-3, 12px);

    background: var(--surface);
    color: var(--text);
    border: 1px solid var(--border);
    border-radius: var(--radius);
    padding: var(--space);
    font-family: var(--font-sans, system-ui, sans-serif);
  }

  .run-panel__title {
    margin: 0 0 var(--space);
    font-size: 1.125rem;
    line-height: 1.3;
  }

  .run-panel__empty {
    margin: 0;
    color: var(--text-muted);
  }

  .run-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    gap: var(--space);
    grid-template-columns: 1fr;
  }

  .run-card {
    border: 1px solid var(--border);
    border-radius: var(--radius);
    padding: var(--space);
    background: var(--surface);
    display: grid;
    gap: 8px;
    min-width: 0;
  }

  .run-card--failed {
    border-color: var(--danger);
    background: var(--danger-bg);
  }

  .run-card__head {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: baseline;
    justify-content: space-between;
  }

  .run-card__name {
    font-weight: 600;
    overflow-wrap: anywhere;
  }

  .run-card__state {
    font-size: 0.8125rem;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--text-muted);
  }

  .run-card__state[data-state='failed'] {
    color: var(--danger);
    font-weight: 700;
  }

  .run-card__meta {
    margin: 0;
    display: grid;
    gap: 4px;
  }

  .run-card__meta-row {
    display: flex;
    gap: 8px;
    justify-content: space-between;
    flex-wrap: wrap;
  }

  .run-card__meta-row dt {
    color: var(--text-muted);
    font-size: 0.875rem;
  }

  .run-card__meta-row dd {
    margin: 0;
    font-variant-numeric: tabular-nums;
    overflow-wrap: anywhere;
  }

  .run-card__action,
  .btn {
    font: inherit;
    border-radius: var(--radius);
    padding: 8px 14px;
    cursor: pointer;
    border: 1px solid var(--border);
    background: var(--surface-muted);
    color: var(--text);
    min-height: 44px;
  }

  .run-card__action {
    justify-self: start;
  }

  .btn--primary {
    background: var(--accent);
    border-color: var(--accent);
    color: #ffffff;
  }

  .run-card__action:focus-visible,
  .btn:focus-visible {
    outline: 3px solid var(--focus);
    outline-offset: 2px;
  }

  .run-card__action[disabled] {
    cursor: progress;
    opacity: 0.7;
  }

  .run-panel__outcome {
    margin: var(--space) 0 0;
    min-height: 1.25em;
    color: var(--text-muted);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.45);
    display: grid;
    place-items: center;
    padding: var(--space);
    z-index: 1000;
  }

  .dialog {
    background: var(--surface);
    color: var(--text);
    border-radius: var(--radius);
    padding: calc(var(--space) * 1.5);
    max-width: 28rem;
    width: 100%;
    display: grid;
    gap: var(--space);
  }

  .dialog__title {
    margin: 0;
    font-size: 1.0625rem;
  }

  .dialog__body {
    margin: 0;
    color: var(--text-muted);
  }

  .dialog__actions {
    display: flex;
    gap: 8px;
    justify-content: flex-end;
    flex-wrap: wrap;
  }

  @media (max-width: 640px) {
    .run-panel {
      padding: 8px;
    }

    .run-card__meta-row {
      flex-direction: column;
      gap: 2px;
    }

    .run-card__action {
      justify-self: stretch;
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

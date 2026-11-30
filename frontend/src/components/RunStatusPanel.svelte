<script>
  import { onMount, onDestroy } from 'svelte';
  import {
    formatElapsed,
    elapsedMs,
    lastCompletedStage,
    currentStage,
    canRetry,
    canResume,
    statusLabel,
  } from '../lib/runStatus.js';

  /**
   * Operator run status and control surface.
   *
   * Props:
   *  - runs: array of run objects { id, pipeline, status, startedAt, finishedAt, stages }
   *  - api: object with retryRun(id) and resumeRun(id) returning Promises
   *  - now: optional injected clock (ms) for deterministic rendering in tests
   */
  export let runs = [];
  export let api = null;
  export let now = null;

  let clock = now ?? Date.now();
  let ticker = null;

  onMount(() => {
    if (now === null) {
      ticker = setInterval(() => {
        clock = Date.now();
      }, 1000);
    }
    return () => {
      if (ticker) clearInterval(ticker);
    };
  });

  onDestroy(() => {
    if (ticker) clearInterval(ticker);
  });

  // Pending confirmation dialog state.
  let pending = null; // { run, action: 'retry' | 'resume' }
  let inFlight = null; // run id currently being acted on
  let feedback = null; // { runId, kind: 'ok' | 'error', message }

  function requestAction(run, action) {
    pending = { run, action };
  }

  function cancelPending() {
    pending = null;
  }

  async function confirmPending() {
    if (!pending || !api) return;
    const { run, action } = pending;
    pending = null;
    inFlight = run.id;
    feedback = null;
    try {
      if (action === 'retry') {
        await api.retryRun(run.id);
      } else {
        await api.resumeRun(run.id);
      }
      feedback = {
        runId: run.id,
        kind: 'ok',
        message: action === 'retry' ? 'Retry requested.' : 'Resume requested.',
      };
    } catch (err) {
      feedback = {
        runId: run.id,
        kind: 'error',
        message: (err && err.message) || 'Action failed.',
      };
    } finally {
      inFlight = null;
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelPending();
    }
  }
</script>

<section class="run-panel" aria-labelledby="run-panel-heading">
  <h2 id="run-panel-heading" class="run-panel__heading">Pipeline runs</h2>

  {#if runs.length === 0}
    <p class="run-panel__empty" role="status">No runs yet.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={run.status === 'FAILED'}
          class:run-card--running={run.status === 'RUNNING'}
        >
          <div class="run-card__header">
            <span class="run-card__pipeline">{run.pipeline}</span>
            <span
              class="status-pill status-pill--{run.status.toLowerCase()}"
              aria-label="Status: {statusLabel(run.status)}"
            >
              {statusLabel(run.status)}
            </span>
          </div>

          <dl class="run-card__meta">
            <div class="run-card__meta-row">
              <dt>Current stage</dt>
              <dd>{currentStage(run.stages) ?? '—'}</dd>
            </div>
            <div class="run-card__meta-row">
              <dt>Last completed</dt>
              <dd>{lastCompletedStage(run.stages) ?? '—'}</dd>
            </div>
            <div class="run-card__meta-row">
              <dt>Elapsed</dt>
              <dd>{formatElapsed(elapsedMs(run, clock))}</dd>
            </div>
          </dl>

          <div class="run-card__actions">
            {#if canRetry(run)}
              <button
                type="button"
                class="btn btn--danger"
                disabled={inFlight === run.id}
                on:click={() => requestAction(run, 'retry')}
              >
                {inFlight === run.id ? 'Retrying…' : 'Retry'}
              </button>
            {/if}
            {#if canResume(run)}
              <button
                type="button"
                class="btn"
                disabled={inFlight === run.id}
                on:click={() => requestAction(run, 'resume')}
              >
                {inFlight === run.id ? 'Resuming…' : 'Resume'}
              </button>
            {/if}
          </div>

          {#if feedback && feedback.runId === run.id}
            <p
              class="run-card__feedback run-card__feedback--{feedback.kind}"
              role="status"
              aria-live="polite"
            >
              {feedback.message}
            </p>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if pending}
  <div
    class="dialog-backdrop"
    role="presentation"
    on:click|self={cancelPending}
    on:keydown={onDialogKeydown}
  >
    <div
      class="dialog"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="dialog-title"
      aria-describedby="dialog-body"
    >
      <h3 id="dialog-title" class="dialog__title">
        {pending.action === 'retry' ? 'Retry failed run?' : 'Resume run?'}
      </h3>
      <p id="dialog-body" class="dialog__body">
        {pending.action === 'retry'
          ? `This will re-run the failed stage of ${pending.run.pipeline}.`
          : `This will resume ${pending.run.pipeline} from its last checkpoint.`}
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn" on:click={cancelPending}>Cancel</button>
        <button
          type="button"
          class="btn btn--danger"
          on:click={confirmPending}
        >
          {pending.action === 'retry' ? 'Retry' : 'Resume'}
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  .run-panel {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
  }

  .run-panel__heading {
    font-size: var(--font-size-lg, 1.25rem);
    margin: 0;
  }

  .run-panel__empty {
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
    border: 1px solid var(--color-border, #d0d0d0);
    border-radius: var(--radius-md, 6px);
    padding: var(--space-3, 0.75rem);
    background: var(--color-surface, #ffffff);
    display: flex;
    flex-direction: column;
    gap: var(--space-2, 0.5rem);
  }

  .run-card--failed {
    border-left: 4px solid var(--color-danger, #b3261e);
  }

  .run-card--running {
    border-left: 4px solid var(--color-accent, #1a5fb4);
  }

  .run-card__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__pipeline {
    font-weight: 600;
    word-break: break-word;
  }

  .status-pill {
    font-size: var(--font-size-sm, 0.875rem);
    padding: 0.125rem 0.5rem;
    border-radius: 999px;
    border: 1px solid currentColor;
  }

  .status-pill--failed {
    color: var(--color-danger, #b3261e);
  }

  .status-pill--running {
    color: var(--color-accent, #1a5fb4);
  }

  .status-pill--succeeded {
    color: var(--color-success, #1e6b34);
  }

  .run-card__meta {
    margin: 0;
    display: grid;
    grid-template-columns: max-content 1fr;
    gap: 0.25rem var(--space-2, 0.5rem);
    font-size: var(--font-size-sm, 0.875rem);
  }

  .run-card__meta-row {
    display: contents;
  }

  .run-card__meta dt {
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-card__meta dd {
    margin: 0;
  }

  .run-card__actions {
    display: flex;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__feedback {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
  }

  .run-card__feedback--ok {
    color: var(--color-success, #1e6b34);
  }

  .run-card__feedback--error {
    color: var(--color-danger, #b3261e);
  }

  .btn {
    font: inherit;
    padding: 0.5rem 0.875rem;
    border-radius: var(--radius-sm, 4px);
    border: 1px solid var(--color-border, #d0d0d0);
    background: var(--color-surface, #ffffff);
    color: inherit;
    cursor: pointer;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #1a5fb4);
    outline-offset: 2px;
  }

  .btn:disabled {
    opacity: 0.6;
    cursor: progress;
  }

  .btn--danger {
    border-color: var(--color-danger, #b3261e);
    color: var(--color-danger, #b3261e);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.4);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    z-index: 100;
  }

  .dialog {
    background: var(--color-surface, #ffffff);
    border-radius: var(--radius-md, 6px);
    padding: var(--space-4, 1rem);
    max-width: 28rem;
    width: 100%;
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
  }

  .dialog__title {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
  }

  .dialog__body {
    margin: 0;
  }

  .dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  @media (max-width: 375px) {
    .run-card__meta {
      grid-template-columns: 1fr;
    }

    .run-card__meta dt {
      font-size: var(--font-size-xs, 0.75rem);
    }

    .run-card__actions .btn {
      flex: 1 1 auto;
    }
  }
</style>

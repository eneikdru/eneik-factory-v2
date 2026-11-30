<script>
  import {
    currentStage,
    lastCompletedStage,
    elapsedMs,
    formatElapsed,
    isRetryable,
    sortRunsForOperator
  } from '../lib/runStatus.js';

  /**
   * Props are injected so the surface stays a pure view over data supplied by
   * the caller (API adapter lives outside this slice).
   *
   * @type {{
   *   runs: import('../lib/runStatus.js').Run[],
   *   now?: number,
   *   onRetry?: (runId: string) => Promise<{ ok: boolean, message?: string }>
   * }}
   */
  export let runs = [];
  export let now = Date.now();
  export let onRetry = async () => ({ ok: false, message: 'Retry is not wired up.' });

  let pendingRetry = null;
  let retryingId = null;
  let outcome = null;
  let dialogEl = null;
  let confirmButtonEl = null;

  $: orderedRuns = sortRunsForOperator(runs);

  function requestRetry(run) {
    pendingRetry = run;
    outcome = null;
    // Move focus into the dialog once it is in the DOM.
    queueMicrotask(() => {
      if (confirmButtonEl) {
        confirmButtonEl.focus();
      }
    });
  }

  function cancelRetry() {
    pendingRetry = null;
  }

  async function confirmRetry() {
    if (!pendingRetry) {
      return;
    }
    const run = pendingRetry;
    pendingRetry = null;
    retryingId = run.id;
    outcome = null;
    try {
      const result = await onRetry(run.id);
      outcome = {
        kind: result && result.ok ? 'success' : 'error',
        message:
          (result && result.message) ||
          (result && result.ok ? `Retry started for run ${run.id}.` : `Retry failed for run ${run.id}.`)
      };
    } catch (error) {
      outcome = {
        kind: 'error',
        message: `Retry failed for run ${run.id}: ${error && error.message ? error.message : 'unknown error'}`
      };
    } finally {
      retryingId = null;
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelRetry();
    }
  }
</script>

<section class="run-surface" aria-labelledby="run-surface-heading">
  <header class="run-surface__header">
    <h2 id="run-surface-heading" class="run-surface__title">Pipeline runs</h2>
    <p class="run-surface__hint">Failed runs are listed first. Retry requires confirmation.</p>
  </header>

  {#if outcome}
    <p
      class="run-surface__outcome run-surface__outcome--{outcome.kind}"
      role="status"
      aria-live="polite"
    >
      {outcome.message}
    </p>
  {/if}

  {#if orderedRuns.length === 0}
    <p class="run-surface__empty">No pipeline runs yet.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each orderedRuns as run (run.id)}
        {@const stage = currentStage(run)}
        {@const completed = lastCompletedStage(run)}
        {@const elapsed = formatElapsed(elapsedMs(run, now))}
        <li
          class="run-card run-card--{run.status}"
          data-run-id={run.id}
          aria-label={`Run ${run.id}, status ${run.status}`}
        >
          <div class="run-card__identity">
            <span class="run-card__id">{run.id}</span>
            <span class="run-card__badge run-card__badge--{run.status}">{run.status}</span>
          </div>

          <dl class="run-card__facts">
            <div class="run-card__fact">
              <dt>Current stage</dt>
              <dd>{stage ? stage.name : '\u2014'}</dd>
            </div>
            <div class="run-card__fact">
              <dt>Last completed</dt>
              <dd>{completed ? completed.name : '\u2014'}</dd>
            </div>
            <div class="run-card__fact">
              <dt>Elapsed</dt>
              <dd>{elapsed}</dd>
            </div>
          </dl>

          {#if isRetryable(run)}
            <div class="run-card__actions">
              <button
                type="button"
                class="btn btn--primary"
                disabled={retryingId === run.id}
                aria-busy={retryingId === run.id}
                on:click={() => requestRetry(run)}
              >
                {retryingId === run.id ? 'Retrying\u2026' : 'Retry run'}
              </button>
            </div>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if pendingRetry}
  <div class="dialog-backdrop" role="presentation">
    <div
      class="dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="retry-dialog-title"
      aria-describedby="retry-dialog-desc"
      bind:this={dialogEl}
      on:keydown={onDialogKeydown}
    >
      <h3 id="retry-dialog-title" class="dialog__title">Retry run {pendingRetry.id}?</h3>
      <p id="retry-dialog-desc" class="dialog__desc">
        This will start a new attempt for the failed run. The previous attempt is kept for audit.
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn btn--ghost" on:click={cancelRetry}>Cancel</button>
        <button
          type="button"
          class="btn btn--primary"
          bind:this={confirmButtonEl}
          on:click={confirmRetry}
        >
          Confirm retry
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  .run-surface {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    color: var(--color-text, #1a1a1a);
    font-size: 1rem;
  }

  .run-surface__header {
    display: flex;
    flex-direction: column;
    gap: var(--space-1, 0.25rem);
  }

  .run-surface__title {
    margin: 0;
    font-size: 1.25rem;
    line-height: 1.3;
  }

  .run-surface__hint {
    margin: 0;
    font-size: 0.875rem;
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-surface__outcome {
    margin: 0;
    padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
    border-radius: var(--radius-sm, 4px);
    font-size: 0.9375rem;
  }

  .run-surface__outcome--success {
    background: var(--color-success-bg, #e6f4ea);
    color: var(--color-success-text, #0f5132);
  }

  .run-surface__outcome--error {
    background: var(--color-danger-bg, #fdecea);
    color: var(--color-danger-text, #7a1c14);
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
    gap: var(--space-3, 0.75rem);
    padding: var(--space-3, 0.75rem);
    border: 1px solid var(--color-border, #d0d0d0);
    border-left-width: 4px;
    border-radius: var(--radius-md, 6px);
    background: var(--color-surface, #ffffff);
    min-width: 0;
  }

  .run-card--failed {
    border-left-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fff7f6);
  }

  .run-card--running {
    border-left-color: var(--color-accent, #1f5fbf);
  }

  .run-card--succeeded {
    border-left-color: var(--color-success, #1e7a3c);
  }

  .run-card__identity {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--space-2, 0.5rem);
    min-width: 0;
  }

  .run-card__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: 0.9375rem;
    overflow-wrap: anywhere;
  }

  .run-card__badge {
    padding: 0.125rem 0.5rem;
    border-radius: 999px;
    font-size: 0.75rem;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    background: var(--color-neutral-bg, #ececec);
    color: var(--color-text, #1a1a1a);
  }

  .run-card__badge--failed {
    background: var(--color-danger, #b3261e);
    color: #ffffff;
  }

  .run-card__badge--running {
    background: var(--color-accent, #1f5fbf);
    color: #ffffff;
  }

  .run-card__badge--succeeded {
    background: var(--color-success, #1e7a3c);
    color: #ffffff;
  }

  .run-card__facts {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__fact {
    min-width: 0;
  }

  .run-card__fact dt {
    font-size: 0.75rem;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-card__fact dd {
    margin: 0;
    font-size: 0.9375rem;
    overflow-wrap: anywhere;
  }

  .run-card__actions {
    display: flex;
    justify-content: flex-end;
  }

  .btn {
    font: inherit;
    font-size: 0.9375rem;
    padding: 0.5rem 1rem;
    border-radius: var(--radius-sm, 4px);
    border: 1px solid transparent;
    cursor: pointer;
    min-height: 2.75rem;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #0b57d0);
    outline-offset: 2px;
  }

  .btn--primary {
    background: var(--color-accent, #1f5fbf);
    color: #ffffff;
  }

  .btn--primary:disabled {
    opacity: 0.7;
    cursor: progress;
  }

  .btn--ghost {
    background: transparent;
    border-color: var(--color-border, #d0d0d0);
    color: var(--color-text, #1a1a1a);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.45);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-3, 0.75rem);
    z-index: 1000;
  }

  .dialog {
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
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
    font-size: 1.125rem;
  }

  .dialog__desc {
    margin: 0;
    font-size: 0.9375rem;
    color: var(--color-text-muted, #4a4a4a);
  }

  .dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  @media (max-width: 640px) {
    .run-card__facts {
      grid-template-columns: minmax(0, 1fr);
    }

    .run-card__actions {
      justify-content: stretch;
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

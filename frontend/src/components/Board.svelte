<script>
  import { onMount } from 'svelte';

  /**
   * Operator run status and control surface.
   *
   * Renders running and failed pipelines so the operator can see and unblock
   * work without reading logs. Each run exposes its current stage, last
   * completed stage and elapsed time; failures are visually distinct. Retry is
   * a destructive-ish action gated behind a confirmation dialog, shows progress
   * while in flight, and reports the outcome back visibly.
   *
   * Data source: GET /api/runs (see docs/contracts/RunStatus.openapi.yaml).
   * Retry: POST /api/runs/{id}/retry.
   */

  const RUNS_ENDPOINT = '/api/runs';

  /** @typedef {{ id: string, status: string, currentStage: string|null, lastCompletedStage: string|null, startedAt: string|null, finishedAt: string|null, failureReason?: string|null }} Run */

  /** @type {Run[]} */
  let runs = [];
  let loading = true;
  let loadError = '';

  /** @type {Run|null} */
  let pendingRetry = null;
  let retrying = false;
  /** @type {{ kind: 'success'|'error', message: string }|null} */
  let retryOutcome = null;

  /** @type {HTMLElement|null} */
  let confirmDialog = null;
  /** @type {HTMLElement|null} */
  let retryTrigger = null;

  onMount(loadRuns);

  async function loadRuns() {
    loading = true;
    loadError = '';
    try {
      const response = await fetch(RUNS_ENDPOINT, { headers: { Accept: 'application/json' } });
      if (!response.ok) {
        throw new Error(`Request failed with status ${response.status}`);
      }
      const payload = await response.json();
      runs = Array.isArray(payload) ? payload : Array.isArray(payload?.runs) ? payload.runs : [];
    } catch (error) {
      loadError = error instanceof Error ? error.message : 'Unable to load runs.';
      runs = [];
    } finally {
      loading = false;
    }
  }

  /** @param {Run} run */
  function isFailed(run) {
    return run.status === 'FAILED' || run.status === 'failed';
  }

  /** @param {Run} run */
  function isRunning(run) {
    return run.status === 'RUNNING' || run.status === 'running';
  }

  /**
   * Elapsed time in whole seconds. Uses finishedAt when the run is terminal,
   * otherwise the current time. Returns null when no start time is known.
   * @param {Run} run
   */
  function elapsedSeconds(run) {
    if (!run.startedAt) return null;
    const start = Date.parse(run.startedAt);
    if (Number.isNaN(start)) return null;
    const end = run.finishedAt ? Date.parse(run.finishedAt) : Date.now();
    if (Number.isNaN(end)) return null;
    return Math.max(0, Math.floor((end - start) / 1000));
  }

  /** @param {number|null} seconds */
  function formatElapsed(seconds) {
    if (seconds === null) return '—';
    const h = Math.floor(seconds / 3600);
    const m = Math.floor((seconds % 3600) / 60);
    const s = seconds % 60;
    if (h > 0) return `${h}h ${m}m ${s}s`;
    if (m > 0) return `${m}m ${s}s`;
    return `${s}s`;
  }

  /** @param {Run} run */
  function stageLabel(run) {
    return run.currentStage || '—';
  }

  /** @param {Run} run */
  function lastCompletedLabel(run) {
    return run.lastCompletedStage || '—';
  }

  /**
   * Open the confirmation dialog for a run. Focus moves into the dialog so
   * keyboard-only operators are not stranded behind it.
   * @param {Run} run
   * @param {Event} event
   */
  function requestRetry(run, event) {
    retryTrigger = /** @type {HTMLElement|null} */ (event?.currentTarget ?? null);
    pendingRetry = run;
    retryOutcome = null;
    queueMicrotask(() => {
      confirmDialog?.focus();
    });
  }

  function cancelRetry() {
    pendingRetry = null;
    retrying = false;
    queueMicrotask(() => {
      retryTrigger?.focus();
    });
  }

  async function confirmRetry() {
    if (!pendingRetry || retrying) return;
    const run = pendingRetry;
    retrying = true;
    retryOutcome = null;
    try {
      const response = await fetch(`${RUNS_ENDPOINT}/${encodeURIComponent(run.id)}/retry`, {
        method: 'POST',
        headers: { Accept: 'application/json' }
      });
      if (!response.ok) {
        throw new Error(`Retry failed with status ${response.status}`);
      }
      retryOutcome = { kind: 'success', message: `Retry accepted for run ${run.id}.` };
      pendingRetry = null;
      await loadRuns();
    } catch (error) {
      retryOutcome = {
        kind: 'error',
        message: error instanceof Error ? error.message : 'Retry could not be started.'
      };
    } finally {
      retrying = false;
      queueMicrotask(() => {
        retryTrigger?.focus();
      });
    }
  }

  /**
   * Keep focus inside the dialog while it is open (simple focus trap for the
   * two actionable controls).
   * @param {KeyboardEvent} event
   */
  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelRetry();
      return;
    }
    if (event.key !== 'Tab' || !confirmDialog) return;
    const focusable = confirmDialog.querySelectorAll('button:not([disabled])');
    if (focusable.length === 0) return;
    const first = /** @type {HTMLElement} */ (focusable[0]);
    const last = /** @type {HTMLElement} */ (focusable[focusable.length - 1]);
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }
</script>

<section class="board" aria-labelledby="board-heading">
  <header class="board__header">
    <h1 id="board-heading" class="board__title">Pipeline runs</h1>
    <button
      type="button"
      class="board__refresh"
      on:click={loadRuns}
      disabled={loading}
      aria-busy={loading}
    >
      {loading ? 'Refreshing…' : 'Refresh'}
    </button>
  </header>

  {#if retryOutcome}
    <p
      class="board__outcome board__outcome--{retryOutcome.kind}"
      role={retryOutcome.kind === 'error' ? 'alert' : 'status'}
      aria-live={retryOutcome.kind === 'error' ? 'assertive' : 'polite'}
    >
      {retryOutcome.message}
    </p>
  {/if}

  {#if loading}
    <p class="board__state" role="status" aria-live="polite">Loading runs…</p>
  {:else if loadError}
    <p class="board__state board__state--error" role="alert">{loadError}</p>
  {:else if runs.length === 0}
    <p class="board__state" role="status">No runs to show.</p>
  {:else}
    <ul class="run-list" aria-label="Pipeline runs">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={isFailed(run)}
          class:run-card--running={isRunning(run)}
        >
          <div class="run-card__identity">
            <span class="run-card__id">{run.id}</span>
            <span
              class="run-card__status"
              class:run-card__status--failed={isFailed(run)}
              class:run-card__status--running={isRunning(run)}
            >
              {run.status}
            </span>
          </div>

          <dl class="run-card__meta">
            <div class="run-card__meta-item">
              <dt>Current stage</dt>
              <dd>{stageLabel(run)}</dd>
            </div>
            <div class="run-card__meta-item">
              <dt>Last completed</dt>
              <dd>{lastCompletedLabel(run)}</dd>
            </div>
            <div class="run-card__meta-item">
              <dt>Elapsed</dt>
              <dd>{formatElapsed(elapsedSeconds(run))}</dd>
            </div>
          </dl>

          {#if isFailed(run) && run.failureReason}
            <p class="run-card__failure">{run.failureReason}</p>
          {/if}

          {#if isFailed(run)}
            <div class="run-card__actions">
              <button
                type="button"
                class="run-card__retry"
                on:click={(event) => requestRetry(run, event)}
                aria-label={`Retry run ${run.id}`}
              >
                Retry
              </button>
            </div>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if pendingRetry}
  <div class="dialog-backdrop">
    <div
      class="dialog"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="retry-dialog-title"
      aria-describedby="retry-dialog-desc"
      tabindex="-1"
      bind:this={confirmDialog}
      on:keydown={onDialogKeydown}
    >
      <h2 id="retry-dialog-title" class="dialog__title">Retry run {pendingRetry.id}?</h2>
      <p id="retry-dialog-desc" class="dialog__desc">
        This will re-queue the failed run. The current attempt will be replaced.
      </p>
      <div class="dialog__actions">
        <button type="button" class="dialog__cancel" on:click={cancelRetry} disabled={retrying}>
          Cancel
        </button>
        <button
          type="button"
          class="dialog__confirm"
          on:click={confirmRetry}
          disabled={retrying}
          aria-busy={retrying}
        >
          {retrying ? 'Retrying…' : 'Confirm retry'}
        </button>
      </div>
    </div>
  </div>
{/if}

<style>
  /* All values trace to docs/DESIGN_SYSTEM.md tokens. */
  .board {
    display: flex;
    flex-direction: column;
    gap: var(--space-4, 1rem);
    padding: var(--space-4, 1rem);
    color: var(--color-text, #1a1a1a);
    background: var(--color-surface, #ffffff);
    font-family: var(--font-body, system-ui, sans-serif);
  }

  .board__header {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
  }

  .board__title {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
    font-weight: var(--font-weight-bold, 700);
  }

  .board__refresh,
  .run-card__retry,
  .dialog__cancel,
  .dialog__confirm {
    min-height: var(--control-height, 2.75rem);
    padding: 0 var(--space-3, 0.75rem);
    border-radius: var(--radius-md, 0.375rem);
    border: 1px solid var(--color-border, #c9c9c9);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    font: inherit;
    cursor: pointer;
  }

  .board__refresh:focus-visible,
  .run-card__retry:focus-visible,
  .dialog__cancel:focus-visible,
  .dialog__confirm:focus-visible {
    outline: 3px solid var(--color-focus, #1a5fb4);
    outline-offset: 2px;
  }

  .board__refresh:disabled,
  .run-card__retry:disabled,
  .dialog__cancel:disabled,
  .dialog__confirm:disabled {
    cursor: not-allowed;
    opacity: 0.6;
  }

  .board__state {
    margin: 0;
    color: var(--color-text-muted, #4a4a4a);
  }

  .board__state--error,
  .board__outcome--error {
    color: var(--color-danger-text, #8a1c1c);
  }

  .board__outcome {
    margin: 0;
    padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
    border-radius: var(--radius-md, 0.375rem);
    border: 1px solid var(--color-border, #c9c9c9);
  }

  .board__outcome--success {
    border-color: var(--color-success-border, #2f6f3e);
    color: var(--color-success-text, #1f4d2a);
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
    border: 1px solid var(--color-border, #c9c9c9);
    border-left: 4px solid var(--color-border, #c9c9c9);
    border-radius: var(--radius-md, 0.375rem);
    background: var(--color-surface, #ffffff);
  }

  .run-card--running {
    border-left-color: var(--color-info, #1a5fb4);
  }

  .run-card--failed {
    border-left-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf2f2);
  }

  .run-card__identity {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
  }

  .run-card__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: var(--font-size-sm, 0.875rem);
    word-break: break-all;
  }

  .run-card__status {
    font-size: var(--font-size-sm, 0.875rem);
    font-weight: var(--font-weight-bold, 700);
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-card__status--running {
    color: var(--color-info, #1a5fb4);
  }

  .run-card__status--failed {
    color: var(--color-danger-text, #8a1c1c);
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: 1fr;
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__meta-item {
    display: flex;
    flex-direction: column;
    gap: 0.125rem;
  }

  .run-card__meta-item dt {
    font-size: var(--font-size-xs, 0.75rem);
    color: var(--color-text-muted, #4a4a4a);
  }

  .run-card__meta-item dd {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
    word-break: break-word;
  }

  .run-card__failure {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
    color: var(--color-danger-text, #8a1c1c);
  }

  .run-card__actions {
    display: flex;
    justify-content: flex-end;
  }

  .run-card__retry {
    border-color: var(--color-danger, #b3261e);
    color: var(--color-danger-text, #8a1c1c);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    background: var(--color-overlay, rgba(0, 0, 0, 0.5));
    z-index: var(--z-dialog, 1000);
  }

  .dialog {
    width: 100%;
    max-width: 28rem;
    display: flex;
    flex-direction: column;
    gap: var(--space-3, 0.75rem);
    padding: var(--space-4, 1rem);
    border-radius: var(--radius-lg, 0.5rem);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
  }

  .dialog:focus-visible {
    outline: 3px solid var(--color-focus, #1a5fb4);
    outline-offset: 2px;
  }

  .dialog__title {
    margin: 0;
    font-size: var(--font-size-lg, 1.25rem);
  }

  .dialog__desc {
    margin: 0;
    font-size: var(--font-size-sm, 0.875rem);
    color: var(--color-text-muted, #4a4a4a);
  }

  .dialog__actions {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
  }

  .dialog__confirm {
    border-color: var(--color-danger, #b3261e);
    background: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  /* Mobile-first: at 375px the list already stacks; widen meta at >= 40rem. */
  @media (min-width: 40rem) {
    .run-card__meta {
      grid-template-columns: repeat(3, minmax(0, 1fr));
    }
  }
</style>

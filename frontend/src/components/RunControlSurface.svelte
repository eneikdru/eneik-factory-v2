<script>
  import { onMount, onDestroy } from 'svelte';
  import { createRunApi, formatElapsed, isFailed } from '../lib/runApi.js';

  export let api = createRunApi();
  export let pollIntervalMs = 5000;

  let runs = [];
  let loading = true;
  let loadError = '';
  let nowMs = Date.now();
  let timer = null;
  let clock = null;

  // Pending confirmation state for a destructive action.
  let pending = null; // { runId, action: 'retry' | 'resume', label }
  let actionInFlight = null; // runId currently being acted on
  let actionOutcome = null; // { runId, ok, message }
  let confirmButton = null;

  async function load() {
    try {
      const data = await api.listRuns();
      runs = Array.isArray(data) ? data : (data && data.runs) || [];
      loadError = '';
    } catch (err) {
      loadError = err && err.message ? err.message : 'Unable to load runs';
    } finally {
      loading = false;
    }
  }

  function askConfirm(run, action) {
    actionOutcome = null;
    pending = {
      runId: run.id,
      action,
      label: action === 'retry' ? 'Retry' : 'Resume',
      runLabel: run.name || run.id
    };
  }

  function cancelConfirm() {
    pending = null;
  }

  async function confirmAction() {
    if (!pending) return;
    const { runId, action, label } = pending;
    pending = null;
    actionInFlight = runId;
    actionOutcome = null;
    try {
      if (action === 'retry') {
        await api.retryRun(runId);
      } else {
        await api.resumeRun(runId);
      }
      actionOutcome = { runId, ok: true, message: `${label} requested for ${runId}.` };
      await load();
    } catch (err) {
      const msg = err && err.message ? err.message : 'Request failed';
      actionOutcome = { runId, ok: false, message: `${label} failed: ${msg}` };
    } finally {
      actionInFlight = null;
    }
  }

  function onKeydown(event) {
    if (event.key === 'Escape' && pending) {
      cancelConfirm();
    }
  }

  onMount(() => {
    load();
    timer = setInterval(load, pollIntervalMs);
    clock = setInterval(() => {
      nowMs = Date.now();
    }, 1000);
    return () => {
      if (timer) clearInterval(timer);
      if (clock) clearInterval(clock);
    };
  });

  onDestroy(() => {
    if (timer) clearInterval(timer);
    if (clock) clearInterval(clock);
  });

  $: if (pending && confirmButton) {
    confirmButton.focus();
  }
</script>

<svelte:window on:keydown={onKeydown} />

<section class="run-surface" aria-labelledby="run-surface-title">
  <header class="run-surface__header">
    <h2 id="run-surface-title">Pipeline runs</h2>
    <button
      type="button"
      class="btn btn--ghost"
      on:click={load}
      aria-label="Refresh run list"
    >Refresh</button>
  </header>

  {#if loadError}
    <p class="alert alert--error" role="alert">{loadError}</p>
  {/if}

  {#if actionOutcome}
    <p
      class:alert--error={!actionOutcome.ok}
      class:alert--success={actionOutcome.ok}
      class="alert"
      role="status"
      aria-live="polite"
    >{actionOutcome.message}</p>
  {/if}

  {#if loading}
    <p class="muted" role="status">Loading runs…</p>
  {:else if runs.length === 0}
    <p class="muted">No runs yet.</p>
  {:else}
    <ul class="run-list" role="list">
      {#each runs as run (run.id)}
        <li
          class="run-card"
          class:run-card--failed={isFailed(run)}
          aria-label={`Run ${run.name || run.id}, status ${run.status}`}
        >
          <div class="run-card__main">
            <div class="run-card__title">
              <span class="run-card__name">{run.name || run.id}</span>
              <span
                class="badge"
                class:badge--failed={isFailed(run)}
                class:badge--running={run.status === 'RUNNING' || run.status === 'running'}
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
                <dd>{formatElapsed(run.startedAt, nowMs)}</dd>
              </div>
            </dl>
          </div>
          <div class="run-card__actions">
            {#if isFailed(run)}
              <button
                type="button"
                class="btn btn--danger"
                disabled={actionInFlight === run.id}
                on:click={() => askConfirm(run, 'retry')}
              >
                {actionInFlight === run.id ? 'Retrying…' : 'Retry'}
              </button>
            {:else if run.status === 'PAUSED' || run.status === 'paused'}
              <button
                type="button"
                class="btn"
                disabled={actionInFlight === run.id}
                on:click={() => askConfirm(run, 'resume')}
              >
                {actionInFlight === run.id ? 'Resuming…' : 'Resume'}
              </button>
            {/if}
          </div>
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if pending}
  <div class="dialog-backdrop" role="presentation">
    <div
      class="dialog"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-desc"
    >
      <h3 id="confirm-title">Confirm {pending.label.toLowerCase()}</h3>
      <p id="confirm-desc">
        {pending.label} run <strong>{pending.runLabel}</strong>? This will start a new attempt.
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn btn--ghost" on:click={cancelConfirm}>Cancel</button>
        <button
          type="button"
          class="btn btn--danger"
          bind:this={confirmButton}
          on:click={confirmAction}
        >Confirm {pending.label.toLowerCase()}</button>
      </div>
    </div>
  </div>
{/if}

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
  }

  .run-surface__header h2 {
    margin: 0;
    font-size: 1.25rem;
    line-height: 1.3;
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

  .run-card--failed {
    border-left-color: var(--color-danger, #b3261e);
    background: var(--color-danger-surface, #fdf2f1);
  }

  .run-card__title {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
    flex-wrap: wrap;
  }

  .run-card__name {
    font-weight: 600;
    word-break: break-word;
  }

  .run-card__meta {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: var(--space-2, 0.5rem);
    margin: 0;
  }

  .run-card__meta dt {
    font-size: 0.75rem;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--color-text-muted, #555555);
  }

  .run-card__meta dd {
    margin: 0;
    font-size: 0.95rem;
  }

  .run-card__actions {
    display: flex;
    gap: var(--space-2, 0.5rem);
    justify-content: flex-end;
  }

  .badge {
    display: inline-block;
    padding: 0.125rem 0.5rem;
    border-radius: 999px;
    font-size: 0.75rem;
    font-weight: 600;
    background: var(--color-neutral-surface, #eeeeee);
    color: var(--color-text, #1a1a1a);
  }

  .badge--running {
    background: var(--color-info-surface, #e6f0fb);
    color: var(--color-info-text, #0b3d75);
  }

  .badge--failed {
    background: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .btn {
    font: inherit;
    padding: 0.5rem 0.875rem;
    border-radius: var(--radius-sm, 4px);
    border: 1px solid var(--color-border, #d0d0d0);
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    cursor: pointer;
    min-height: 2.25rem;
  }

  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #0b5fff);
    outline-offset: 2px;
  }

  .btn:disabled {
    opacity: 0.6;
    cursor: progress;
  }

  .btn--ghost {
    background: transparent;
  }

  .btn--danger {
    background: var(--color-danger, #b3261e);
    border-color: var(--color-danger, #b3261e);
    color: var(--color-on-danger, #ffffff);
  }

  .alert {
    margin: 0;
    padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
    border-radius: var(--radius-sm, 4px);
    border: 1px solid var(--color-border, #d0d0d0);
  }

  .alert--error {
    background: var(--color-danger-surface, #fdf2f1);
    border-color: var(--color-danger, #b3261e);
    color: var(--color-danger-text, #7a1a14);
  }

  .alert--success {
    background: var(--color-success-surface, #eef7ee);
    border-color: var(--color-success, #2e7d32);
    color: var(--color-success-text, #1b4d1e);
  }

  .muted {
    color: var(--color-text-muted, #555555);
  }

  .dialog-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.45);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: var(--space-4, 1rem);
    z-index: 1000;
  }

  .dialog {
    background: var(--color-surface, #ffffff);
    color: var(--color-text, #1a1a1a);
    border-radius: var(--radius-md, 6px);
    padding: var(--space-4, 1rem);
    max-width: 28rem;
    width: 100%;
    box-shadow: 0 8px 24px rgba(0, 0, 0, 0.2);
  }

  .dialog h3 {
    margin-top: 0;
    font-size: 1.1rem;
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
      flex: 1 1 auto;
    }

    .dialog__actions {
      flex-direction: column-reverse;
    }

    .dialog__actions .btn {
      width: 100%;
    }
  }
</style>

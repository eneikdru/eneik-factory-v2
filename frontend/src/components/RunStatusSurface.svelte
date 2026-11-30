<script>
  import { onMount } from 'svelte';
  import { listRuns, retryRun, resumeRun } from '../lib/runStatusApi.js';
  import {
    isFailed,
    elapsedMs,
    formatDuration,
    lastCompletedStage,
    currentStage,
  } from '../lib/runStatus.js';

  export let baseUrl = undefined;
  export let pollIntervalMs = 5000;

  let runs = [];
  let loading = true;
  let loadError = '';
  let pendingAction = null; // { runId, kind: 'retry' | 'resume' }
  let actionOutcome = null; // { runId, kind, ok, message }
  let confirmTarget = null; // { runId, kind }
  let confirmButton = null;
  let timer = null;

  async function refresh() {
    try {
      runs = await listRuns({ baseUrl });
      loadError = '';
    } catch (err) {
      loadError = err?.message ?? 'Failed to load runs';
    } finally {
      loading = false;
    }
  }

  function openConfirm(runId, kind) {
    confirmTarget = { runId, kind };
    actionOutcome = null;
  }

  function closeConfirm() {
    confirmTarget = null;
  }

  async function confirmAction() {
    if (!confirmTarget) return;
    const { runId, kind } = confirmTarget;
    confirmTarget = null;
    pendingAction = { runId, kind };
    actionOutcome = null;
    try {
      if (kind === 'retry') await retryRun(runId, { baseUrl });
      else await resumeRun(runId, { baseUrl });
      actionOutcome = { runId, kind, ok: true, message: `${kind === 'retry' ? 'Retry' : 'Resume'} accepted.` };
      await refresh();
    } catch (err) {
      actionOutcome = { runId, kind, ok: false, message: err?.message ?? 'Action failed' };
    } finally {
      pendingAction = null;
    }
  }

  function onKeydown(event) {
    if (event.key === 'Escape' && confirmTarget) {
      event.preventDefault();
      closeConfirm();
    }
  }

  onMount(() => {
    refresh();
    if (pollIntervalMs > 0) {
      timer = setInterval(refresh, pollIntervalMs);
    }
    return () => {
      if (timer) clearInterval(timer);
    };
  });

  $: if (confirmTarget && confirmButton) confirmButton.focus();
</script>

<svelte:window on:keydown={onKeydown} />

<section class="run-surface" aria-labelledby="run-surface-title">
  <header class="run-surface__header">
    <h2 id="run-surface-title">Pipeline runs</h2>
    <button type="button" class="btn btn--ghost" on:click={refresh} disabled={loading}>
      Refresh
    </button>
  </header>

  {#if loading}
    <p class="run-surface__status" role="status">Loading runs…</p>
  {:else if loadError}
    <p class="run-surface__status run-surface__status--error" role="alert">{loadError}</p>
  {:else if runs.length === 0}
    <p class="run-surface__status" role="status">No runs yet.</p>
  {:else}
    <ul class="run-list" aria-label="Pipeline runs">
      {#each runs as run (run.id)}
        {@const failed = isFailed(run)}
        {@const current = currentStage(run)}
        {@const lastDone = lastCompletedStage(run)}
        {@const busy = pendingAction && pendingAction.runId === run.id}
        <li class="run-card" class:run-card--failed={failed}>
          <div class="run-card__head">
            <span class="run-card__id">{run.id}</span>
            <span class="run-card__badge" class:run-card__badge--failed={failed}>
              {run.status ?? 'UNKNOWN'}
            </span>
          </div>
          <dl class="run-card__meta">
            <div>
              <dt>Current stage</dt>
              <dd>{current?.name ?? '—'}</dd>
            </div>
            <div>
              <dt>Last completed</dt>
              <dd>{lastDone?.name ?? '—'}</dd>
            </div>
            <div>
              <dt>Elapsed</dt>
              <dd>{formatDuration(elapsedMs(run))}</dd>
            </div>
          </dl>
          <div class="run-card__actions">
            {#if failed}
              <button
                type="button"
                class="btn btn--danger"
                disabled={busy}
                on:click={() => openConfirm(run.id, 'retry')}
              >
                {busy ? 'Retrying…' : 'Retry'}
              </button>
              <button
                type="button"
                class="btn btn--secondary"
                disabled={busy}
                on:click={() => openConfirm(run.id, 'resume')}
              >
                {busy ? 'Resuming…' : 'Resume'}
              </button>
            {/if}
          </div>
          {#if actionOutcome && actionOutcome.runId === run.id}
            <p
              class="run-card__outcome"
              class:run-card__outcome--error={!actionOutcome.ok}
              role={actionOutcome.ok ? 'status' : 'alert'}
            >
              {actionOutcome.message}
            </p>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if confirmTarget}
  <div class="dialog-backdrop" role="presentation" on:click|self={closeConfirm}>
    <div
      class="dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-desc"
    >
      <h3 id="confirm-title">Confirm {confirmTarget.kind}</h3>
      <p id="confirm-desc">
        {confirmTarget.kind === 'retry'
          ? 'Retrying will re-run the failed stage. Continue?'
          : 'Resuming will continue the run from its last completed stage. Continue?'}
      </p>
      <div class="dialog__actions">
        <button type="button" class="btn btn--ghost" on:click={closeConfirm}>Cancel</button>
        <button
          type="button"
          class="btn btn--danger"
          bind:this={confirmButton}
          on:click={confirmAction}
        >
          Confirm {confirmTarget.kind}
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
  }
  .run-surface__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-3, 0.75rem);
  }
  .run-surface__status {
    margin: 0;
    color: var(--color-text-muted, #4a4a4a);
  }
  .run-surface__status--error {
    color: var(--color-danger, #b00020);
  }
  .run-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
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
    border-left: 4px solid var(--color-danger, #b00020);
  }
  .run-card__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-2, 0.5rem);
  }
  .run-card__id {
    font-family: var(--font-mono, ui-monospace, monospace);
    font-size: 0.9rem;
    word-break: break-all;
  }
  .run-card__badge {
    font-size: 0.75rem;
    padding: 0.125rem 0.5rem;
    border-radius: var(--radius-sm, 4px);
    background: var(--color-surface-muted, #f0f0f0);
    color: var(--color-text, #1a1a1a);
  }
  .run-card__badge--failed {
    background: var(--color-danger, #b00020);
    color: var(--color-on-danger, #ffffff);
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
    font-size: 0.9rem;
  }
  .run-card__actions {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-2, 0.5rem);
  }
  .run-card__outcome {
    margin: 0;
    font-size: 0.85rem;
    color: var(--color-success, #0a6b2d);
  }
  .run-card__outcome--error {
    color: var(--color-danger, #b00020);
  }
  .btn {
    font: inherit;
    padding: 0.5rem 0.9rem;
    border-radius: var(--radius-sm, 4px);
    border: 1px solid transparent;
    cursor: pointer;
    min-height: 2.25rem;
  }
  .btn:focus-visible {
    outline: 3px solid var(--color-focus, #005fcc);
    outline-offset: 2px;
  }
  .btn:disabled {
    opacity: 0.6;
    cursor: progress;
  }
  .btn--ghost {
    background: transparent;
    border-color: var(--color-border, #d0d0d0);
    color: var(--color-text, #1a1a1a);
  }
  .btn--secondary {
    background: var(--color-surface-muted, #f0f0f0);
    color: var(--color-text, #1a1a1a);
  }
  .btn--danger {
    background: var(--color-danger, #b00020);
    color: var(--color-on-danger, #ffffff);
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
  .dialog__actions {
    display: flex;
    justify-content: flex-end;
    gap: var(--space-2, 0.5rem);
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

<script>
  import { onMount } from 'svelte';
  import {
    fetchRuns,
    retryRun,
    resumeRun,
    normalizeRun,
    formatElapsed
  } from './runStatusApi.js';
  import './run-status.css';

  let runs = [];
  let loading = true;
  let loadError = null;
  let pendingAction = null;
  let actionMessage = null;
  let confirmTarget = null;
  let confirmDialog = null;
  let confirmButton = null;

  async function load() {
    loading = true;
    loadError = null;
    const result = await fetchRuns();
    if (result.ok) {
      runs = (result.data || []).map(normalizeRun);
    } else {
      loadError = result.error;
      runs = [];
    }
    loading = false;
  }

  onMount(load);

  function requestRetry(run) {
    confirmTarget = { run, action: 'retry' };
    actionMessage = null;
    queueMicrotask(() => {
      if (confirmButton) confirmButton.focus();
    });
  }

  function requestResume(run) {
    confirmTarget = { run, action: 'resume' };
    actionMessage = null;
    queueMicrotask(() => {
      if (confirmButton) confirmButton.focus();
    });
  }

  function cancelConfirm() {
    confirmTarget = null;
  }

  async function confirmAction() {
    if (!confirmTarget) return;
    const { run, action } = confirmTarget;
    confirmTarget = null;
    pendingAction = { runId: run.id, action };
    actionMessage = null;

    const result = action === 'retry' ? await retryRun(run.id) : await resumeRun(run.id);
    pendingAction = null;

    if (result.ok) {
      actionMessage = {
        kind: 'success',
        text: `${action === 'retry' ? 'Retry' : 'Resume'} accepted for run ${run.id}.`
      };
      await load();
    } else {
      actionMessage = {
        kind: 'error',
        text: `${action === 'retry' ? 'Retry' : 'Resume'} failed for run ${run.id}: ${result.error}`
      };
    }
  }

  function onDialogKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      cancelConfirm();
    }
  }

  function statusLabel(run) {
    if (run.failed) return 'Failed';
    if (run.status === 'RUNNING') return 'Running';
    if (run.status === 'COMPLETED') return 'Completed';
    return run.status;
  }
</script>

<section class="run-status" aria-labelledby="run-status-heading">
  <header class="run-status__header">
    <h2 id="run-status-heading">Pipeline runs</h2>
    <button
      type="button"
      class="run-status__refresh"
      on:click={load}
      disabled={loading}
      aria-busy={loading}
    >
      {loading ? 'Refreshing\u2026' : 'Refresh'}
    </button>
  </header>

  {#if actionMessage}
    <p
      class="run-status__message run-status__message--{actionMessage.kind}"
      role="status"
      aria-live="polite"
    >
      {actionMessage.text}
    </p>
  {/if}

  {#if loadError}
    <p class="run-status__message run-status__message--error" role="alert">
      Could not load runs: {loadError}
    </p>
  {/if}

  {#if loading && runs.length === 0}
    <ul class="run-status__list" aria-hidden="true">
      {#each [0, 1, 2] as skeleton}
        <li class="run-status__item run-status__item--skeleton">
          <span class="skeleton-line"></span>
          <span class="skeleton-line skeleton-line--short"></span>
        </li>
      {/each}
    </ul>
  {:else if runs.length === 0 && !loadError}
    <p class="run-status__empty">No pipeline runs yet.</p>
  {:else}
    <ul class="run-status__list">
      {#each runs as run (run.id)}
        <li
          class="run-status__item"
          class:run-status__item--failed={run.failed}
          aria-label="Run {run.id}, {statusLabel(run)}"
        >
          <div class="run-status__row">
            <span class="run-status__id">Run {run.id}</span>
            <span
              class="run-status__badge run-status__badge--{run.failed ? 'failed' : run.status.toLowerCase()}"
            >
              {statusLabel(run)}
            </span>
          </div>
          <dl class="run-status__meta">
            <div class="run-status__meta-item">
              <dt>Current stage</dt>
              <dd>{run.currentStage || '\u2014'}</dd>
            </div>
            <div class="run-status__meta-item">
              <dt>Last completed</dt>
              <dd>{run.lastCompletedStage || '\u2014'}</dd>
            </div>
            <div class="run-status__meta-item">
              <dt>Elapsed</dt>
              <dd>{formatElapsed(run.elapsedMs)}</dd>
            </div>
          </dl>
          <div class="run-status__actions">
            {#if run.failed}
              <button
                type="button"
                class="run-status__action run-status__action--primary"
                on:click={() => requestRetry(run)}
                disabled={pendingAction !== null}
                aria-busy={pendingAction && pendingAction.runId === run.id}
              >
                {pendingAction && pendingAction.runId === run.id && pendingAction.action === 'retry'
                  ? 'Retrying\u2026'
                  : 'Retry'}
              </button>
            {/if}
            {#if run.status === 'PAUSED' || run.status === 'INTERRUPTED'}
              <button
                type="button"
                class="run-status__action"
                on:click={() => requestResume(run)}
                disabled={pendingAction !== null}
                aria-busy={pendingAction && pendingAction.runId === run.id}
              >
                {pendingAction && pendingAction.runId === run.id && pendingAction.action === 'resume'
                  ? 'Resuming\u2026'
                  : 'Resume'}
              </button>
            {/if}
          </div>
        </li>
      {/each}
    </ul>
  {/if}
</section>

{#if confirmTarget}
  <div
    class="run-status__dialog-backdrop"
    role="presentation"
    on:click|capture|self={cancelConfirm}
  >
    <div
      class="run-status__dialog"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="run-status-dialog-title"
      aria-describedby="run-status-dialog-body"
      bind:this={confirmDialog}
      on:keydown={onDialogKeydown}
      tabindex="-1"
    >
      <h3 id="run-status-dialog-title">
        Confirm {confirmTarget.action === 'retry' ? 'retry' : 'resume'}
      </h3>
      <p id="run-status-dialog-body">
        {confirmTarget.action === 'retry'
          ? `Retry run ${confirmTarget.run.id}? This will re-dispatch its failed stage.`
          : `Resume run ${confirmTarget.run.id}? This will continue from its last completed stage.`}
      </p>
      <div class="run-status__dialog-actions">
        <button
          type="button"
          class="run-status__action"
          on:click={cancelConfirm}
        >
          Cancel
        </button>
        <button
          type="button"
          class="run-status__action run-status__action--primary"
          bind:this={confirmButton}
          on:click={confirmAction}
        >
          {confirmTarget.action === 'retry' ? 'Retry run' : 'Resume run'}
        </button>
      </div>
    </div>
  </div>
{/if}

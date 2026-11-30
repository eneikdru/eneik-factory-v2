<script>
  export let message = 'Could not load weights.';
  export let onRetry = () => {};
</script>

<div class="error" role="alert">
  <p class="error-message">{message}</p>
  <button type="button" class="retry" on:click={onRetry}>Retry</button>
</div>

<style>
  .error {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--space-3);
    padding: var(--space-4);
    background: var(--color-error-bg);
    color: var(--color-error-text);
    border: var(--border-width) solid var(--color-error-text);
    border-radius: var(--radius-md);
  }

  .error-message {
    margin: 0;
    flex: 1 1 12rem;
  }

  .retry {
    font: inherit;
    padding: var(--space-2) var(--space-4);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    border: none;
    border-radius: var(--radius-sm);
    cursor: pointer;
  }

  .retry:hover {
    filter: brightness(1.1);
  }
</style>

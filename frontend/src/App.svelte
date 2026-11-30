<script lang="ts">
  import WeightInspector from './routes/WeightInspector.svelte';
</script>

<main class="app-shell">
  <WeightInspector />
</main>

<style>
  .app-shell {
    min-height: 100vh;
    background: var(--color-bg);
    color: var(--color-text);
    font-family: var(--font-body);
    padding: var(--space-4);
    box-sizing: border-box;
  }

  @media (min-width: 768px) {
    .app-shell {
      padding: var(--space-6);
    }
  }
</style>

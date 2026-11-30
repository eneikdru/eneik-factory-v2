<script>
  import EntityRow from './EntityRow.svelte';

  export let tier;

  $: tierColor = `var(--color-tier-${tier.id.toLowerCase()})`;
</script>

<section class="tier" aria-labelledby={`tier-${tier.id}`}>
  <header class="tier-header" style={`border-left-color: ${tierColor}`}>
    <h2 id={`tier-${tier.id}`} class="tier-title">{tier.label}</h2>
    <p class="tier-ceiling">
      Ceiling: <span class="numeric">{tier.ceiling.toFixed(1)}</span>
    </p>
  </header>

  <div class="table-wrap">
    <table>
      <caption class="visually-hidden">
        Entities in {tier.label} with base and effective weights
      </caption>
      <thead>
        <tr>
          <th scope="col">Entity</th>
          <th scope="col" class="numeric">Base</th>
          <th scope="col" class="numeric">Effective</th>
        </tr>
      </thead>
      <tbody>
        {#each tier.entities as entity (entity.id)}
          <EntityRow {entity} />
        {/each}
      </tbody>
    </table>
  </div>
</section>

<style>
  .tier {
    background: var(--color-surface);
    border: var(--border-width) solid var(--color-border);
    border-radius: var(--radius-md);
    padding: var(--space-4);
  }

  .tier-header {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    justify-content: space-between;
    gap: var(--space-2);
    border-left: 4px solid var(--color-accent);
    padding-left: var(--space-3);
    margin-bottom: var(--space-3);
  }

  .tier-title {
    margin: 0;
    font-size: var(--font-size-lg);
  }

  .tier-ceiling {
    margin: 0;
    color: var(--color-text-muted);
    font-size: var(--font-size-sm);
  }

  .numeric {
    font-variant-numeric: tabular-nums;
  }

  .table-wrap {
    overflow-x: auto;
  }

  table {
    width: 100%;
    border-collapse: collapse;
    background: var(--color-bg);
  }

  thead th {
    text-align: left;
    font-size: var(--font-size-sm);
    color: var(--color-text-muted);
    padding: var(--space-2) var(--space-3);
    border-bottom: 2px solid var(--color-border);
  }

  thead th.numeric {
    text-align: right;
  }

  .visually-hidden {
    position: absolute;
    width: 1px;
    height: 1px;
    padding: 0;
    margin: -1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
    border: 0;
  }
</style>

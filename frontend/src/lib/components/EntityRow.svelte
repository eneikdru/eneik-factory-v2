<script>
  export let entity;
</script>

<tr>
  <th scope="row" class="entity-label">{entity.label}</th>
  <td class="numeric">{entity.baseWeight.toFixed(1)}</td>
  <td class="numeric effective">{entity.effectiveWeight.toFixed(2)}</td>
</tr>

<style>
  th,
  td {
    padding: var(--space-2) var(--space-3);
    border-bottom: var(--border-width) solid var(--color-border);
    text-align: left;
    font-size: var(--font-size-sm);
  }

  .entity-label {
    font-weight: 600;
    color: var(--color-text);
  }

  .numeric {
    font-variant-numeric: tabular-nums;
    text-align: right;
  }

  .effective {
    font-weight: 700;
    color: var(--color-text);
  }
</style>
